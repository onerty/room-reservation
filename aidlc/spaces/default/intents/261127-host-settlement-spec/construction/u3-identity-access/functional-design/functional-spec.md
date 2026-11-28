# U3 기능 명세: 인증과 계정 (u3-identity-access)

> 근거 문서: `inception/units-generation/unit-of-work.md`(U3), `inception/contract-design/contract-summary.md`(C4, C5, 5절), `inception/domain-design/decisions.md`(ADR-005, ADR-009, ADR-015), `inception/domain-design/components.md`(IdentityAccess), `inception/requirements-analysis/requirements.md`(FR7.1, FR11.1, FR11.2, NFR6), `inception/delivery-planning/bolt-plan.md`(B3)
>
> 엔티티는 `entities.md`, 규칙은 `rules.md`의 YAML이 기준입니다. 4절과 6절은 거기서 파생한 보기입니다. 사용자 스토리 단계는 실행하지 않았으므로 요구사항(FR)과 업무 규칙(BR)으로 추적합니다.

## 1. 범위

- **하는 것**
  - 호스트·관리자 계정 표 두 개를 추가합니다(`host_credential`, `admin_user`, Flyway 마이그레이션).
  - 호스트 로그인(yeogi-host)과 관리자 로그인(yeogi-admin)을 만듭니다(C5).
  - RS256 공통 토큰 발급기와 검증기를 yeogi-common에 둡니다(C4).
  - 고객(yeogi-customer)의 기존 HS512 토큰을 공통 발급기로 옮깁니다. 응답 형식과 경로는 바꾸지 않습니다.
  - 시드 계정을 환경 변수로 만듭니다.
  - 정산 서비스(Python)가 이 단위가 발급한 호스트 토큰을 검증하는지 확인합니다(이슈 #4 완료 조건).
- **하지 않는 것**
  - 결제·취소 API의 본인 확인 적용(U5)
  - 로그아웃 토큰 블랙리스트 확인(bugfix #18)
  - 인증 없는 `/me` 500(bugfix #19)
  - host·admin의 기존 API 보호(정산 API는 정산 서비스가 보호함)
  - 계정 등록·비밀번호 변경 API(C5 범위 밖)
  - 로그인 시도 횟수 제한

## 2. 흐름

### WF1. 호스트 로그인 (C5, BR1.1, BR1.3, BR1.4)

1. 클라이언트가 `POST /api/v1/host/auth/login`에 `{loginId, password}`를 보냅니다.
2. 값이 없거나, loginId 형식이 틀리거나(BR4.2), 비밀번호가 72바이트를 넘으면(BR1.4), 더미 해시를 한 번 비교한 뒤 401을 돌려줍니다(BR1.3).
3. loginId로 HostCredential을 찾습니다. 없으면 더미 해시를 비교하고 401입니다.
4. 비밀번호를 BCrypt 해시와 비교합니다. 틀리면 401입니다.
5. 공통 발급기로 HOST 토큰을 만듭니다(sub=자격 증명 id, hostId=host_id, BR2.1).
6. 200 `{accessToken, expiresIn: 1800}`을 돌려줍니다.

### WF2. 관리자 로그인 (C5, BR1.2)

WF1과 같습니다. 경로는 `POST /api/v1/admin/auth/login`(yeogi-admin)이고, AdminUser를 찾아 ADMIN 토큰(hostId 없음)을 발급합니다.

### WF3. 고객 로그인·갱신·검증 (기존 경로 유지, BR2.2~BR2.4)

1. 로그인 `POST /api/users/v1/auth/token`: 이메일·비밀번호 확인 방식은 기존과 같습니다. 바뀌는 점은 다음과 같습니다.
   - 접근 토큰: CUSTOMER 토큰(sub=user_id, 30분)
   - 갱신 토큰: REFRESH 토큰(7일)
   - 응답 형식(#17)은 그대로입니다.
2. 갱신 `PATCH /api/users/v1/auth/token`:
   - REFRESH 토큰만 받습니다. 검증 후 블랙리스트를 확인하는 순서는 기존과 같습니다.
   - sub의 user_id로 고객을 다시 읽어 새 CUSTOMER 토큰을 발급합니다. 응답 필드는 기존과 같습니다.
3. 보호 경로(`/api/users/**`): 필터가 Bearer 토큰을 공개 키로 검증하고, typ=CUSTOMER일 때 user_id로 고객을 읽어 인증 주체로 둡니다(BR2.3).
4. 로그아웃 `DELETE /api/users/v1/auth/token`: 접근 토큰을 검증하고 남은 시간만큼 블랙리스트에 넣는 동작은 기존과 같습니다. 블랙리스트를 확인하지 않는 문제는 #18 범위입니다.

### WF4. 앱 시작 (BR3.1, BR3.2, BR5.1, BR5.2)

1. 발급하는 앱(customer, host, admin)은 개인 키 파일과 kid를 읽습니다. 없거나 틀리면 시작하지 않습니다.
2. customer는 공개 키 디렉터리도 읽고, 발급 kid의 공개 키가 개인 키와 짝인지 확인합니다.
3. host는 호스트 시드 변수를, admin은 관리자 시드 변수를 확인합니다.
   - 변수가 모두 있으면, 계정이 없을 때만 만듭니다.
   - 변수가 하나도 없으면 시드를 하지 않습니다.
   - 일부만 있거나 형식이 틀리면 시작하지 않습니다.
4. batch 앱은 토큰을 발급하지 않으므로 키가 없어도 시작합니다.

```mermaid
sequenceDiagram
  participant C as 호스트 클라이언트
  participant H as yeogi-host
  participant DB as MySQL
  participant P as 정산 서비스(Python)
  C->>H: POST /api/v1/host/auth/login {loginId, password}
  H->>DB: host_credential 조회(loginId)
  H->>H: BCrypt 비교, RS256 서명(kid, 개인 키)
  H-->>C: 200 {accessToken, expiresIn:1800}
  C->>P: Authorization: Bearer accessToken
  P->>P: 공개 키(kid)로 검증, typ=HOST, hostId 확인
```

텍스트 요약: 호스트가 로그인하면 yeogi-host가 계정을 확인하고 개인 키로 서명한 토큰을 돌려줍니다. 정산 서비스는 런타임 호출 없이 같은 kid의 공개 키로 그 토큰을 검증합니다.

## 3. 상태 전이

계정은 이 단위에서 상태를 갖지 않습니다(생성만 있음, 비활성화·삭제 없음). 토큰은 저장하지 않으며, 발급 후 exp가 지나면 무효입니다. 고객 접근 토큰의 로그아웃 블랙리스트는 기존 동작 그대로입니다.

## 4. 엔티티 관계 (entities.md에서 파생)

```mermaid
erDiagram
  HOST ||--o| HOST_CREDENTIAL : "host_id (FK, unique)"
  HOST_CREDENTIAL {
    bigint id PK
    bigint host_id FK
    string login_id UK
    string password_hash
    datetime created_at
  }
  ADMIN_USER {
    bigint id PK
    string login_id UK
    string password_hash
    datetime created_at
  }
```

텍스트 요약: 호스트는 자격 증명을 0개 또는 1개 가집니다. 관리자 계정은 다른 표와 관계가 없습니다.

## 5. 경계 사례와 알려진 한계

| 경우 | 동작 | 근거 |
|---|---|---|
| 없는 loginId, 틀린 비밀번호, 빈 값, 형식 오류, 73바이트 비밀번호 | 모두 같은 401 | BR1.3, BR1.4 |
| loginId 대소문자만 다름 | 다른 계정으로 보고 401 | BR4.2 |
| 호스트 토큰으로 관리자 정산 API | 정산 서비스가 403 | C4 검증 규칙(U8 구현) |
| 고객 갱신 토큰을 접근 토큰으로 사용 | 고객 필터는 인증하지 않음, 정산 서비스는 401 | BR2.4 |
| 고객 접근 토큰으로 갱신 요청 | 기존 갱신 토큰 오류 | BR2.4 |
| 이전 HS512 고객 토큰 | 검증 실패(배포 시점에 고객은 다시 로그인) | BR2.2 |
| 키 교체 | 새 kid로 발급. 이전 kid 공개 키는 customer 쪽에 7일(갱신 토큰 수명), 정산 서비스 쪽에 30분 이상 함께 둠. 그보다 일찍 빼면 남은 갱신 토큰이 검증에 실패함(재로그인 필요) | BR3.2, BR3.3, C4 |
| loginId 유일성 | `utf8mb4_bin` 콜레이션이라 "Admin"과 "admin"은 다른 값 | entities.md 물리 타입, BR4.2 |
| 시드 변수 일부만 설정 | 시작 실패 | BR5.1 |
| 시드 계정이 이미 있음 | 아무것도 바꾸지 않음(비밀번호 포함) | BR5.1 |
| 로그아웃한 토큰 | 기존처럼 계속 통과(알려진 결함) | #18 범위 |
| 인증 없는 `/me` | 기존처럼 500(알려진 결함) | #19 범위 |
| 반복 로그인 시도 | 제한 없음(알려진 한계) | 범위 밖 |

## 6. 규칙 요약 (rules.md에서 파생)

| ID | 요약 |
|---|---|
| BR1.1 | 호스트 로그인 → HOST 토큰 |
| BR1.2 | 관리자 로그인 → ADMIN 토큰 |
| BR1.3 | 실패는 모두 같은 401 |
| BR1.4 | 비밀번호 72바이트 이하 |
| BR2.1 | RS256, C4 클레임, 30분 |
| BR2.2 | 고객 sub=user_id |
| BR2.3 | 고객 앱 공개 키 검증, user_id 주체 |
| BR2.4 | 갱신 토큰 typ=REFRESH |
| BR3.1 | 개인 키 파일 + kid |
| BR3.2 | 공개 키 디렉터리, 짝 확인, 이전 키 7일 |
| BR3.3 | 세 앱 같은 키 쌍·kid |
| BR4.1 | BCrypt 해시 |
| BR4.2 | loginId 형식·유일 |
| BR4.3 | 호스트당 자격 증명 1개 |
| BR5.1 | 시드는 환경 변수, 없을 때만 |
| BR5.2 | 시드 비밀번호 8~72바이트 |

## 7. 후속 단계로 넘기는 사항

| 항목 | 단계 |
|---|---|
| 서명 라이브러리, 모듈 배치(yeogi-common), host·admin의 `spring-security-crypto` 의존성 | NFR Requirements(기술 스택) |
| 로그인 응답 시간, 키·비밀번호 로그 금지, 실패 로그 형식 | NFR Requirements(보안·관측성) |
| 구성 요소(발급기, 검증기, 키 적재, 로그인 서비스, 시드)와 빈 등록 조건 | NFR Design |
| 검증·기준선 실행 때 시험용 키를 만드는 방법, 정산 서비스 교차 검증 테스트의 위치 | Infrastructure Design |
