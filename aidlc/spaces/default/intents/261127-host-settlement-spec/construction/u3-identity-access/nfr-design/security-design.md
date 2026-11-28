# U3 보안 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/security-requirements.md`(NFR6.1~NFR6.8, NFR6.18, NFR6.19, NFR8.1, NFR8.2), `tech-stack-decisions.md`, `construction/u3-identity-access/functional-design/`, `inception/contract-design/contract-summary.md`(C4, C5)
>
> 구성 요소 이름은 `logical-components.md`를 따릅니다.

## 1. 토큰 발급 (NFR6.1)

```text
issueAccess(typ, sub, hostId?):
  now = clock.instant() (초 단위로 버림)
  header  = { alg: RS256, kid: <설정 kid>, typ: JWT }
  claims  = { iss: yeogi-identity, sub, typ, iat: now, exp: now+1800, jti: UUID v4 }
            + hostId (typ == HOST일 때만, 정수)
  return Nimbus RSASSASigner(privateKey).sign(header, claims)
issueRefresh(sub): 위와 같고 typ=REFRESH, exp=now+7일, hostId 없음
```

- sub는 10진 문자열입니다(CUSTOMER=users.user_id, HOST=host_credential.id, ADMIN=admin_user.id). 길이는 항상 64자 이하입니다.
- hostId는 JSON 정수입니다. U8 검증기는 bool·문자열을 거부합니다.

## 2. 토큰 검증 (NFR6.5, NFR6.18, NFR6.19)

검증 단계는 U8 검증기(`settlement-service/src/settlement/auth.py`)와 같게 맞춥니다.

1. 토큰을 JWS로 해석합니다. 실패하면 거부합니다.
2. 헤더 alg가 RS256이 아니거나 kid가 없으면 거부합니다. `none`, HS 계열은 모두 거부합니다.
3. kid로 공개 키를 찾습니다. 없으면 거부합니다. 공개 키 표는 시작할 때 읽은 메모리 값이며, 요청마다 파일을 읽지 않습니다.
4. 서명을 검증합니다.
5. 클레임을 확인합니다.
   - iss = yeogi-identity
   - exp > 현재(여유 0초)
   - iat ≤ 현재 + 30초
   - sub(1~64자), typ, jti, iat, exp가 모두 있어야 합니다.
6. 호출한 쪽이 요구한 typ인지 확인합니다. customer 필터는 CUSTOMER, 갱신은 REFRESH입니다.

- **키 교체**: 공개 키 디렉터리에 이전 kid 파일이 남아 있으면, 이전 kid 토큰도 3단계를 통과합니다. 파일을 빼면 거부합니다.
- **이전 HS512 고객 토큰**: 2단계에서 거부됩니다.

## 3. 키 적재 (NFR6.2, NFR6.6)

- 개인 키는 `IDENTITY_JWT_PRIVATE_KEY_FILE` 경로의 PKCS#8 PEM(`BEGIN PRIVATE KEY`)입니다. RSA이고 2048비트 이상이어야 합니다.
- 공개 키는 `IDENTITY_JWT_PUBLIC_KEYS_DIR`의 `*.pem`(SPKI, `BEGIN PUBLIC KEY`)입니다. 파일 이름이 kid이고 형식은 `^[A-Za-z0-9_.-]{1,64}$`입니다. U8과 같은 규칙입니다.
- 발급 kid의 공개 키가 개인 키에서 계산한 공개 키(modulus, exponent)와 같아야 합니다. 다르면 시작하지 않습니다.
- 오류 메시지에는 변수 이름, 파일 경로, 이유만 넣습니다. 키 바이트나 PEM 내용은 넣지 않습니다.
- 저장소에는 어떤 PEM 파일도 두지 않습니다. 테스트는 실행 중 `KeyPairGenerator`로 만들어 임시 디렉터리에 씁니다. `.gitignore`에 `identity-keys/`와 `*.pem`을 추가하지는 않습니다(사람의 파일 보호). 생성 위치는 `build/` 아래로 한정합니다(Infrastructure Design).

## 4. 로그인 (NFR6.4, NFR6.7, NFR6.8)

```text
login(type, loginId, password):
  if loginId 형식 오류 or password null/빈 값 or utf8(password) > 72바이트:
      encoder.matches("x", DUMMY_HASH); fail(reason)
  account = repo.findByLoginId(loginId)          // utf8mb4_bin, 대소문자 구분
  if account 없음: encoder.matches(password, DUMMY_HASH); fail(unknown_or_mismatch)
  if !encoder.matches(password, account.hash): fail(unknown_or_mismatch)
  token = issuer.issueAccess(type, account.id, hostId?)
  log success; return {accessToken: token, expiresIn: 1800}
fail(reason): log failure(reason); throw YeogiException(INVALID_CREDENTIALS)  // 401, 단일 메시지
```

- `DUMMY_HASH`는 시작할 때 공통 인코더로 무작위 값을 한 번 해시해 만듭니다. 그래서 고정 문자열 해시를 저장소에 두지 않습니다.
- 새 오류 유형 `INVALID_CREDENTIALS`(401, "아이디 또는 비밀번호가 올바르지 않습니다")를 `ErrorType`에 추가합니다. 기존 `GlobalExceptionHandler`가 공통 오류 형식으로 바꿉니다.
- **로그 중복 방지**: 기존 처리기는 `YeogiException`의 매개변수와 스택 트레이스를 그 예외의 로그 함수로 남깁니다(기본 `log::warn`). 그래서 다음 두 가지를 지킵니다.
  - 로그인 실패 예외는 로그 함수를 아무것도 하지 않는 함수로 두고 만듭니다(`new YeogiException(INVALID_CREDENTIALS, message -> {})`). 실패 기록은 `identity.login` INFO 한 줄뿐입니다.
  - 이 예외에는 loginId·비밀번호를 매개변수로 넣지 않습니다.
- **본문 오류도 같은 401**: 빈 본문, 형식이 틀린 JSON, 필드 타입 오류도 같은 401로 돌려줍니다(NFR6.4).
  - 컨트롤러는 본문을 `@RequestBody(required = false)`로 받습니다.
  - 두 로그인 컨트롤러에만 적용되는 `@ExceptionHandler(HttpMessageNotReadableException.class)`를 둡니다. 이 처리기는 실패 로그(`reason=invalid_format`)를 남기고, `INVALID_CREDENTIALS`의 401 공통 오류 응답(`ResponseEntity<BaseResponse.error>`)을 직접 반환합니다. 예외 처리기가 던진 예외는 `GlobalExceptionHandler`로 넘어가지 않아 500이 되기 때문입니다. 응답 본문은 `GlobalExceptionHandler`가 만드는 것과 같은 형식입니다.
- 비밀번호 해시는 #16의 `PasswordEncoder` 빈만 씁니다.

## 5. 고객 토큰 전환 (NFR8.1, NFR8.2)

| 경로 | 바뀐 점 |
|---|---|
| 로그인 | `issueAccess(CUSTOMER, userId)`, `issueRefresh(userId)`. 응답 DTO(#17) 그대로 |
| 갱신 | `verifier.verify(token, REFRESH)` → 블랙리스트 확인(기존) → sub로 `findById` → `issueAccess` |
| 필터 | `verifier.verify(token, CUSTOMER)` → sub로 `CustomerUserDetailsService.loadUserById` |
| 로그아웃 | `verifier.verify(token, CUSTOMER)`의 `expiresAt` − 현재 시각(`Clock`)만큼 블랙리스트(기존 `getExpiration` 대체). 결과가 0 이하이면 검증에서 이미 거부되므로 생기지 않음 |
| 제거 | `JwtTokenProvider`의 HS512·고정 키, jjwt·jaxb 의존성 |

갱신 요청에 잘못된 토큰이 오면, 기존과 같은 `INVALID_REFRESH_TOKEN`을 돌려줍니다. 로그아웃에 잘못된 토큰이 오면 `INVALID_ACCESS_TOKEN`입니다.

## 6. 시드 (NFR6.3, NFR6.14)

- 앱이 정한 계정 종류(`yeogi.identity.seed.account-type`)의 변수만 읽습니다.
  - HOST: `IDENTITY_SEED_HOST_ID`, `IDENTITY_SEED_HOST_LOGIN_ID`, `IDENTITY_SEED_HOST_PASSWORD`
  - ADMIN: `IDENTITY_SEED_ADMIN_LOGIN_ID`, `IDENTITY_SEED_ADMIN_PASSWORD`
- 변수가 하나도 없으면 아무것도 하지 않고 `identity.seed type=<종류> skipped=true` 한 줄만 남깁니다. 일부만 있으면 시작 실패입니다(BR5.1).
- 처리 순서(호스트 기준, 관리자는 Host 확인이 없음)
  1. 형식 검사(loginId, 비밀번호 8~72바이트, host_id 양의 정수). 틀리면 시작 실패.
  2. 이미 있는지 확인(읽기 트랜잭션).
     - 그 loginId의 자격 증명이 있으면 `created=false`로 끝냅니다. 비밀번호를 포함해 갱신하지 않습니다.
     - 그 host_id에 다른 loginId의 자격 증명이 있으면 시작 실패입니다(호스트당 1개, BR4.3). 조용히 넘기지 않습니다.
  3. Host 행이 있는지 명시적으로 조회합니다. 없으면 시작 실패입니다(BR4.3). 외래 키 위반에 기대지 않습니다.
  4. 해시해서 저장합니다. 이 저장은 별도 트랜잭션(`TransactionTemplate`, `PROPAGATION_REQUIRES_NEW`)이고, 예외는 그 트랜잭션 밖에서 받습니다. 그래서 바깥 트랜잭션이 rollback-only가 되는 문제가 없습니다.
  5. 저장이 `DuplicateKeyException`(MySQL 1062 유일 위반만 해당)으로 실패하면, 동시에 시작한 다른 인스턴스가 먼저 만든 경우입니다. 2단계 확인을 한 번 더 해서 같은 loginId가 있으면 `created=false`로 정상 종료합니다. 결과가 다르거나 다른 `DataIntegrityViolationException`(외래 키 등)이면 시작 실패입니다.
  6. 로그 한 줄.
- 비밀번호는 로그·예외 메시지에 넣지 않습니다.

## 7. 키 교체 절차 (NFR6.19)

공개 키는 시작할 때 한 번만 읽습니다. 그래서 교체는 재시작으로 반영하고, 아래 순서를 지킵니다.

1. 새 키 쌍을 만들고, 새 kid의 공개 키를 모든 공개 키 디렉터리(customer·host·admin·정산 서비스)에 추가합니다. 그다음 customer와 정산 서비스를 재시작합니다(이전·새 kid를 모두 받음). host·admin도 2단계에서 새 kid의 공개 키가 있어야 짝 검사를 통과합니다.
2. 세 발급 앱의 `IDENTITY_JWT_PRIVATE_KEY_FILE`·`IDENTITY_JWT_KID`를 새 키로 바꾸고 재시작합니다.
3. 이전 kid의 공개 키를 지웁니다. customer 쪽은 7일 뒤, 정산 서비스 쪽은 30분 뒤에 지우고, 각 서비스를 재시작합니다(BR3.2).

1단계를 건너뛰면, 새 kid 토큰이 공개 키를 아직 모르는 검증 쪽에서 거부됩니다. 운영 국면이 범위 밖이므로 이 절차는 문서로만 둡니다.
