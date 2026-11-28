# 보안 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/security-requirements.md`(NFR2.1, NFR5.1, NFR6.1~NFR6.7), `construction/u8-commission-policy/nfr-requirements/observability-requirements.md`(NFR6.8), `construction/u8-commission-policy/nfr-requirements/tech-stack-decisions.md`(TS-U8-7, TS-U8-11), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1, WF2, WF4), `inception/contract-design/contract-summary.md`(C4, C7, 5절)
>
> 질문 없이 기본값으로 정했습니다(project.md Corrections). 요구사항 단계 검토에서 나온 보완점(필수 클레임·kid 누락 시 응답, kid로 파일을 찾지 않음, 요청 ID 생성 주체, 시작 시 실패가 U8의 보강 결정이라는 점)을 이 설계에 반영했습니다.

## 1. 토큰 검증 흐름 (공통 인증 의존성)

모든 `/api/v1` 경로에 공통 의존성을 걸고, 관리자 전용 경로는 그 위에 관리자 확인을 덧붙입니다.

| 순서 | 검사 | 실패 시 | 근거 |
|---|---|---|---|
| 1 | `Authorization: Bearer <토큰>` 형식 | 401 | NFR6.1 |
| 2 | 서명 검증 전에 헤더만 읽어 `alg == RS256`, `kid`가 있고 `^[A-Za-z0-9_.-]{1,64}$` 형식인지 확인 | 401 | NFR6.2 |
| 3 | `kid`로 시작 시 읽어 둔 공개 키 표(메모리)에서 키를 찾음. 파일 경로를 kid로 만들지 않음 | 401 (모르는 kid) | NFR6.2, NFR6.3 |
| 4 | 허용 알고리즘을 RS256 하나로 고정해 서명·`exp`·`iat`·`iss == yeogi-identity` 검증. 여유 시간 0초 | 401 | C4, NFR6.2 |
| 5 | 필수 클레임 `sub`(비어 있지 않은 문자열), `typ`, `iat`, `exp`, `jti` 존재 | 401 | C4, BR4.2 |
| 6 | `typ`가 CUSTOMER·HOST·ADMIN 중 하나 | 401 (형식이 틀린 토큰으로 봄) | C4 |
| 7 | `typ == HOST`이면 `hostId`가 양의 정수 | 401 | C4 required_when |
| 8 | 관리자 전용 경로는 `typ == ADMIN` | 403 | NFR6.1, BR4.1 |

- 2~7단계 실패는 모두 401이고, 응답 message는 "인증이 필요합니다" 하나로 같습니다. 어느 검사가 실패했는지는 로그의 사유 분류에만 남깁니다(NFR6.7, NFR6.8).
- 통과한 요청에는 요청자 값(주체 ID, 주체 유형, 호스트 ID)을 넘깁니다. U10은 이 값의 호스트 ID로 정산서 귀속을 확인합니다(FR11.3).

## 2. 공개 키 적재

- `SETTLEMENT_JWT_PUBLIC_KEYS_DIR` 디렉터리의 `*.pem` 파일을 서비스 시작 시 한 번 읽습니다. 파일 이름(확장자 제외)이 kid이고, 1절 2단계와 같은 형식이어야 합니다.
- RSA 공개 키이고 2,048비트 이상인 것만 받습니다. 형식이 틀린 파일이 하나라도 있거나, 읽은 키가 0개면 시작을 멈추고 원인(파일 이름)을 출력합니다.
- 계약 5절은 요청 시점에 공개 키가 없으면 401이라고 정했습니다. 키가 하나도 없이 시작하면 모든 요청이 401이 되므로, 이를 빨리 드러내기 위해 시작 실패를 U8이 보강해 정했습니다(NFR6.3). 시작 후 모르는 kid는 계약대로 401입니다.
- 키 교체: 새 kid 파일을 추가하고 재시작합니다. 이전 kid 파일은 토큰 만료 시간(30분) 이상 둔 뒤 지웁니다(C4).

## 3. 입력 검증

| 대상 | 방법 | 실패 |
|---|---|---|
| 요청 본문 | 요청 모델에 모르는 필드 금지(엄격 모드). 필수 필드 누락·null 거부 | 400 `VALIDATION_ERROR` |
| `rate` | 문자열만 허용(숫자 자동 변환 금지), 패턴 `^\d{1,2}(\.\d{1,2})?$`, 정수부·소수부를 문자열로 나눠 0.01% 단위 정수로 변환 | 400 |
| `effectiveFrom` | 문자열을 ISO 8601로 직접 해석. 시간대 없음, 소수 초 0 아님, 연도 2000 미만 또는 2100 이상이면 거부. UTC로 변환 | 400 |
| DB 질의 | ORM 식과 매개변수 바인딩만 사용. 문자열로 SQL을 만들지 않음 | Ruff `S608` 검사 |

- 연도 범위(2000~2099)는 FD 검토에서 나온 "비현실적 범위" 보완입니다. DB 날짜 타입 범위를 넘는 값이 500이 되지 않게 입력에서 막습니다.
- 프레임워크 기본 검증 오류(422)는 공통 오류 처리기가 400 `VALIDATION_ERROR`로 바꿉니다(BR4.3).

## 4. 오류 응답과 요청 ID

| 상황 | 상태 | code |
|---|---|---|
| 입력 검증 실패 | 400 | `VALIDATION_ERROR` |
| 인증 실패 | 401 | `UNAUTHORIZED` |
| 권한 없음 | 403 | `FORBIDDEN` |
| 없는 경로 | 404 | `NOT_FOUND` |
| 정의되지 않은 메서드(PUT, PATCH, DELETE) | 405 | `METHOD_NOT_ALLOWED` |
| 이미 적용 시작된 시각 | 409 | `COMMISSION_RATE_ALREADY_EFFECTIVE` |
| 같은 적용 시작 시각 | 409 | `COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM` |
| 처리되지 않은 오류 | 500 | `INTERNAL_ERROR` |

- 한 요청이 BR2.2와 BR2.4에 함께 걸리면(과거 시각이면서 같은 시각의 버전이 있음) `COMMISSION_RATE_ALREADY_EFFECTIVE`를 돌려줍니다. 시각 검사(WF1 7단계)를 중복 검사(8단계)보다 먼저 하기 때문입니다. 같은 미래 시각 요청을 시각이 지난 뒤 다시 보내도 같은 이유로 `ALREADY_EFFECTIVE`가 됩니다. 어느 경우든 저장은 일어나지 않습니다(FD 검토 보완).
- 요청 ID는 서비스가 요청마다 새로 만듭니다(무작위 128비트, 16진수 32자). 들어온 `X-Request-ID` 헤더 값은 쓰지 않습니다. 외부 값이 로그에 그대로 들어가 로그 줄을 위조하는 것을 막기 위해서입니다. 응답 헤더 `X-Request-ID`로 돌려줍니다(NFR3.7).

## 5. 비밀값과 권한

- 설정은 환경 변수에서만 읽습니다(NFR6.4). 접속 URL을 로그·오류로 출력할 때는 비밀번호를 가린 형태만 씁니다.
- `Authorization` 헤더, 토큰 원문, 서명은 어떤 로그에도 남기지 않습니다(NFR6.8).
- 앱 계정과 마이그레이션 계정을 분리할 수 있게 URL을 둘로 받습니다(`SETTLEMENT_DB_URL`, `SETTLEMENT_MIGRATION_DB_URL`). 앱 계정의 권한 범위는 Infrastructure Design에서 정합니다(NFR6.5).
- 수수료율 버전의 수정·삭제 경로가 없습니다(NFR5.1). 저장소 계층에도 수정·삭제 함수를 두지 않습니다.

## 6. 확인 방법 (테스트 목록)

| 요구사항 | 테스트 |
|---|---|
| NFR6.1 | ADMIN 201·200, CUSTOMER·HOST 403, 토큰 없음 401 |
| NFR6.2 | alg none, HS256(공개 키를 비밀 키로 서명), kid 없음, 형식이 틀린 kid, 모르는 kid, 만료 1초 경과, iss 다름 → 모두 401 |
| BR4.2 보완 | sub·typ·iat·exp·jti 각각 누락, typ가 목록 밖, HOST인데 hostId 없음 → 401 |
| NFR6.3 | 두 kid 키 모두 성공. 빈 디렉터리·형식이 틀린 키 파일·1,024비트 키로 시작 실패 |
| NFR6.6 | 모르는 필드, null, 숫자 rate, 시간대 없음, 소수 초, 1999년·2100년 → 400 |
| NFR6.7 | 401·403·500 응답 본문이 `{code, message}`이고 사유 세부·스택이 없음 |
| NFR5.1 | PUT·PATCH·DELETE 405 |
| NFR2.1 | "0", "0.01", "10.5", "99.99" → 0, 1, 1050, 9999 |
| 요청 ID | 들어온 `X-Request-ID`가 응답·로그에 쓰이지 않음 |
