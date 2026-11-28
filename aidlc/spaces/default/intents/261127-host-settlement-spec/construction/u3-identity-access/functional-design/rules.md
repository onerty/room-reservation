# U3 비즈니스 규칙: 인증과 계정 (u3-identity-access)

> 근거 문서: `inception/contract-design/contract-summary.md`(C4, C5, 5절), `inception/domain-design/decisions.md`(ADR-005), `inception/units-generation/unit-of-work.md`(U3), `inception/requirements-analysis/requirements.md`(FR7.1, FR11.1, FR11.2, NFR6), `inception/delivery-planning/bolt-plan.md`(B3)
>
> 프로젝트 원칙(project.md Corrections)에 따라 바꾸기 쉬운 세부 사항은 질문 없이 기본값으로 정하고, 근거를 `rationale`에 남겼습니다.

```yaml
rules:
  # ---------- BR1: 호스트·관리자 로그인 (C5) ----------
  - id: BR1.1
    statement: 호스트는 loginId와 비밀번호로 로그인하고, 성공하면 HOST 접근 토큰을 받습니다.
    category: authorization
    applies_to: POST /api/v1/host/auth/login (yeogi-host)
    trigger: 로그인 요청
    logic: IF loginId의 HostCredential이 있고 비밀번호가 해시와 맞으면 THEN typ=HOST, sub=HostCredential.id, hostId=Host.hostId로 토큰을 발급해 {accessToken, expiresIn:1800}을 돌려줍니다.
    violation: "401, 본문은 공통 오류 형식"
    source: FR11.1
    rationale: 계약 C5와 C4입니다. hostId는 정산 서비스의 귀속 호스트 비교에 쓰입니다(FR11.3).
  - id: BR1.2
    statement: 관리자는 loginId와 비밀번호로 로그인하고, 성공하면 ADMIN 접근 토큰을 받습니다.
    category: authorization
    applies_to: POST /api/v1/admin/auth/login (yeogi-admin)
    trigger: 로그인 요청
    logic: IF loginId의 AdminUser가 있고 비밀번호가 맞으면 THEN typ=ADMIN, sub=AdminUser.id로 토큰을 발급합니다. hostId는 넣지 않습니다.
    violation: "401"
    source: FR11.2
    rationale: 계약 C5입니다. 관리자의 sub는 정산 서비스가 수행자 기록(createdBy 등)에 남기는 값입니다(FR19.3).
  - id: BR1.3
    statement: 로그인 실패는 이유와 관계없이 같은 401 응답입니다.
    category: policy
    applies_to: 호스트·관리자 로그인
    trigger: 로그인 실패
    logic: >
      없는 loginId, 틀린 비밀번호, 빈 값, 형식이 틀린 loginId, 72바이트를 넘는 비밀번호는 모두 같은 코드와 메시지의 401입니다.
      없는 loginId일 때도 고정된 더미 해시와 비교를 한 번 해서 응답 시간 차이를 줄입니다.
    violation: 해당 없음
    source: FR11.1, FR11.2
    rationale: 계정 존재 여부를 알려 주지 않습니다(사용자 열거 방지). 400과 401을 나누지 않는 이유도 같습니다.
  - id: BR1.4
    statement: 비밀번호는 UTF-8 기준 72바이트 이하만 검사합니다.
    category: validation
    applies_to: 로그인과 시드의 비밀번호
    trigger: 로그인 요청, 시드 실행
    logic: IF 비밀번호가 72바이트를 넘으면 THEN 로그인은 401(BR1.3), 시드는 시작 실패(BR5.2)입니다. 해시 비교를 시도하지 않습니다.
    violation: "401 또는 시작 실패"
    source: FR11.1
    rationale: BCrypt는 72바이트 뒤를 무시하거나 예외를 냅니다(#16 이슈 댓글). 앞 72바이트만 같은 다른 비밀번호가 통과하는 일을 막습니다.

  # ---------- BR2: 토큰 발급 (C4) ----------
  - id: BR2.1
    statement: 모든 접근 토큰은 공통 발급기가 RS256으로 서명하며, 계약 C4의 클레임을 모두 담습니다.
    category: policy
    applies_to: AccessToken
    trigger: 로그인 성공, 고객 토큰 갱신
    logic: 헤더 alg=RS256, kid=설정한 kid. 클레임 iss=yeogi-identity, sub, typ, iat=현재 초, exp=iat+1800, jti=무작위 UUID. HOST일 때만 hostId를 넣습니다. 현재 시각은 주입한 Clock에서 얻습니다.
    violation: 해당 없음(구현 불변식)
    source: FR11.1, FR11.2
    rationale: 계약 C4 그대로입니다. 정산 서비스(U8 검증기)가 같은 공개 키로 검증합니다. 발급 후 30분은 C4의 exp 값입니다. Clock 주입은 ADR-015와 테스트를 위한 것입니다.
  - id: BR2.2
    statement: 고객 접근 토큰의 sub는 users.user_id이고, typ은 CUSTOMER입니다.
    category: policy
    applies_to: 고객 로그인·갱신 (yeogi-customer)
    trigger: 고객 로그인 성공, 토큰 갱신
    logic: 기존 고객 토큰(sub=이메일, HS512, 1시간)을 공통 발급기의 CUSTOMER 토큰(sub=user_id, RS256, 30분)으로 바꿉니다. 로그인 응답의 형식(#17 회원 요약)은 그대로입니다.
    violation: 해당 없음
    source: FR7.1
    rationale: >
      C4의 sub는 "주체 ID"입니다. 이메일은 바뀔 수 있고 개인 정보이므로, 바뀌지 않는 user_id를 씁니다.
      U5는 결제·취소에서 이 값으로 본인을 확인합니다(FR7.1, ADR-005 "토큰의 주체 ID로 본인 확인").
  - id: BR2.3
    statement: 고객 앱은 접근 토큰을 공개 키로 검증하고, 인증된 고객의 user_id를 요청 처리에 제공합니다.
    category: authorization
    applies_to: yeogi-customer 인증 필터
    trigger: 보호 경로(/api/users/**) 요청
    logic: >
      Bearer 토큰의 서명(RS256, kid로 공개 키 선택), iss, exp(여유 0초), typ=CUSTOMER를 확인합니다.
      통과하면 sub(user_id)로 고객을 읽어 인증 주체로 둡니다. 실패하면 인증 주체를 두지 않습니다(기존 동작과 같음).
    violation: "인증 주체 없음(이후 처리는 기존과 같음)"
    source: FR7.1
    rationale: 기존 필터의 흐름은 유지하고 검증 방식만 바꿉니다. 인증 없는 요청의 처리(예: /me 500)는 bugfix #19 범위입니다.
  - id: BR2.4
    statement: 고객 갱신 토큰은 typ=REFRESH로 발급하고, 갱신 요청에서만 받습니다.
    category: validation
    applies_to: 고객 토큰 갱신 (PATCH /api/users/v1/auth/token)
    trigger: 로그인 성공(발급), 갱신 요청(검증)
    logic: >
      로그인하면 접근 토큰과 함께 typ=REFRESH 갱신 토큰(7일)을 발급합니다. 갱신 요청은 typ=REFRESH인 토큰만 받습니다.
      접근 토큰 검증(BR2.3)과 정산 서비스는 REFRESH 토큰을 거부합니다.
    violation: "갱신 요청에 접근 토큰을 보내면 기존과 같은 갱신 토큰 오류"
    source: FR7.1
    rationale: >
      같은 키로 서명하므로 typ으로 용도를 나눕니다. 그래야 갱신 토큰(7일)을 접근 토큰처럼 쓸 수 없습니다.
      REFRESH는 C4 접근 토큰의 typ 목록에 없어 정산 서비스 검증기가 401로 거부합니다.

  # ---------- BR3: 키 (이 단계에서 정한 주입 방식) ----------
  - id: BR3.1
    statement: 서명 개인 키는 파일로만 주입하고 저장소에 두지 않습니다.
    category: constraint
    applies_to: SigningKeySet
    trigger: 발급하는 앱(customer, host, admin) 시작
    logic: >
      환경 변수 IDENTITY_JWT_PRIVATE_KEY_FILE(PKCS#8 PEM 파일 경로)과 IDENTITY_JWT_KID를 읽습니다.
      값이 없거나, 파일을 읽을 수 없거나, RSA 2048비트 미만이거나, kid 형식이 틀리면 앱이 시작하지 않습니다.
    violation: "시작 실패(원인 메시지, 키 내용은 출력하지 않음)"
    source: FR11.1
    rationale: >
      ADR-005 보안 항목("환경 변수나 비밀 저장소에서만 주입")과 계약 C4 key_distribution을 따릅니다.
      파일 경로를 쓰면 PEM의 줄바꿈 문제가 없고, 키가 프로세스 환경 변수 목록에 직접 드러나지 않습니다.
      실패를 미루지 않는 것은 구현 단계 Error Handling 규칙입니다.
  - id: BR3.2
    statement: 검증용 공개 키는 `<kid>.pem` 파일 디렉터리로 주입하고, 발급 kid의 공개 키가 개인 키와 짝이어야 합니다.
    category: constraint
    applies_to: SigningKeySet
    trigger: 검증하는 앱(customer) 시작
    logic: >
      IDENTITY_JWT_PUBLIC_KEYS_DIR의 `*.pem`(SPKI)을 kid=파일 이름으로 읽습니다.
      발급 kid의 파일이 없거나 개인 키와 짝이 아니면 시작 실패입니다. 다른 kid 파일은 키 교체 중의 이전 키로 함께 받습니다.
    violation: "시작 실패"
    source: FR11.1
    rationale: >
      정산 서비스의 SETTLEMENT_JWT_PUBLIC_KEYS_DIR와 같은 형식이라 같은 디렉터리를 공유할 수 있습니다.
      계약 C4는 키를 교체할 때 이전 공개 키를 만료 시간 동안 함께 유지한다고 정합니다.
      이전 키를 유지할 기간은 그 키로 서명한 토큰 중 가장 오래 사는 것이 기준입니다.
      customer 앱은 7일짜리 갱신 토큰도 검증하므로, customer의 공개 키 디렉터리에는 이전 kid를 교체 후 7일 동안 둡니다.
      정산 서비스는 접근 토큰(30분)만 받으므로 30분 뒤에 빼도 됩니다. 같은 디렉터리를 공유하면 7일 기준을 따릅니다.
  - id: BR3.3
    statement: customer·host·admin 세 앱은 같은 키 쌍과 kid로 서명합니다.
    category: policy
    applies_to: SigningKeySet
    trigger: 배포 설정
    logic: >
      세 앱의 IDENTITY_JWT_PRIVATE_KEY_FILE과 IDENTITY_JWT_KID는 같은 값입니다.
      정산 서비스의 공개 키 디렉터리(SETTLEMENT_JWT_PUBLIC_KEYS_DIR)에는 그 kid의 공개 키를 둡니다. 교체 중에는 이전 kid의 공개 키도 함께 둡니다.
    violation: 해당 없음(배포 설정)
    source: FR11.1
    rationale: >
      ADR-005는 공통 서명 키 하나로 발급한다고 정했습니다(IdentityAccess는 논리적으로 하나).
      앱마다 키를 나누면, 정산 서비스가 관리할 kid가 늘고 교체 절차도 세 번 필요합니다.

  # ---------- BR4: 계정 데이터 ----------
  - id: BR4.1
    statement: 계정 비밀번호는 공통 BCrypt PasswordEncoder의 해시로만 저장합니다.
    category: constraint
    applies_to: HostCredential.passwordHash, AdminUser.passwordHash
    trigger: 시드 실행
    logic: 원문을 저장하거나 로그에 남기지 않습니다. 해시는 #16의 공통 PasswordEncoder로 만듭니다.
    violation: 해당 없음
    source: FR11.1, FR11.2
    rationale: #16과 같은 방식이며 기존 고객 비밀번호와 일관됩니다.
  - id: BR4.2
    statement: loginId는 3~64자의 영문·숫자·`._@-`이며 계정 종류마다 유일합니다.
    category: validation
    applies_to: HostCredential.loginId, AdminUser.loginId
    trigger: 시드 실행, 로그인 요청
    logic: IF 형식이 틀리면 THEN 시드는 시작 실패, 로그인은 401(BR1.3)입니다. 유일성은 DB 유일 인덱스가 보장합니다.
    violation: "시작 실패 또는 401"
    source: FR11.1, FR11.2
    rationale: 이메일 형식도 허용하는 단순한 문자 집합입니다. 대소문자를 구분해 비교해 DB 콜레이션과 상관없이 같은 결과를 냅니다(BINARY 비교).
  - id: BR4.3
    statement: 호스트 자격 증명은 이미 있는 Host에만 만들고, 호스트 한 명에 하나입니다.
    category: constraint
    applies_to: HostCredential.host
    trigger: 시드 실행
    logic: IF Host가 없으면 THEN 시드 실패. IF 그 Host에 자격 증명이 이미 있으면 THEN 만들지 않습니다(BR5.1).
    violation: "시작 실패"
    source: FR11.1
    rationale: >
      호스트 등록 API는 범위 밖입니다(C5). 외래 키와 유일 인덱스로 보장합니다.
      Host 행은 이 단위가 만들지 않습니다. 개발 DB에는 기존 Host 행이 있고, 기준선 키트는 `scripts/baseline/seed.sql`로 Host 행을 넣습니다.
      그래서 B3 데모는 그중 하나의 host_id를 IDENTITY_SEED_HOST_ID로 줍니다. Host 행이 없는 빈 DB라면 호스트 시드 변수를 주지 않아야 하며, 주면 시작에 실패합니다(BR5.1).

  # ---------- BR5: 시드 계정 ----------
  - id: BR5.1
    statement: 호스트·관리자 시드 계정은 환경 변수로 받은 값으로, 앱 시작 시 없을 때만 만듭니다.
    category: policy
    applies_to: HostCredential, AdminUser
    trigger: yeogi-host·yeogi-admin 시작
    logic: >
      관리자: IDENTITY_SEED_ADMIN_LOGIN_ID와 IDENTITY_SEED_ADMIN_PASSWORD가 있으면 yeogi-admin이 시작할 때 그 loginId의 AdminUser가 없을 때만 만듭니다.
      호스트: IDENTITY_SEED_HOST_ID·IDENTITY_SEED_HOST_LOGIN_ID·IDENTITY_SEED_HOST_PASSWORD가 있으면 yeogi-host가 같은 방식으로 HostCredential을 만듭니다.
      이미 있으면 비밀번호를 포함해 아무것도 바꾸지 않습니다. 변수가 하나도 없으면 시드를 하지 않습니다. 일부만 있으면 시작 실패입니다.
    violation: "시작 실패(일부만 설정, 형식 오류)"
    source: FR11.1, FR11.2
    rationale: >
      bolt-plan에서 "시드 데이터"로 정했습니다. 다만 비밀번호(해시 포함)를 마이그레이션 파일에 넣으면 커밋에 들어갑니다(Main 지시 2026-11-29: 비밀번호를 코드·설정·커밋에 넣지 않음).
      그래서 표는 마이그레이션으로 만들고, 행은 실행 환경의 환경 변수로 만듭니다. external-dependency-map의 "마이그레이션 시드"와 수단이 다르므로 단위 기록에 남깁니다.
      없을 때만 만드는 방식이라 여러 번 시작해도 결과가 같습니다(NFR3). 덮어쓰지 않는 이유는, 운영 중 바꾼 비밀번호가 재시작으로 되돌아가지 않게 하기 위해서입니다.
  - id: BR5.2
    statement: 시드 비밀번호는 8~72바이트여야 합니다.
    category: validation
    applies_to: 시드 비밀번호
    trigger: 시드 실행
    logic: IF 8바이트 미만이거나 72바이트를 넘으면 THEN 시작 실패. 비밀번호 값은 로그와 오류 메시지에 남기지 않습니다.
    violation: "시작 실패"
    source: FR11.1, FR11.2
    rationale: 72바이트는 BR1.4와 같습니다. 8바이트는 시험용으로도 너무 짧은 값을 막는 최소 기준입니다.
```

## 규칙 요약

| ID | 규칙 | 종류 | 근거 |
|---|---|---|---|
| BR1.1 | 호스트 로그인 → HOST 토큰(hostId 포함) | authorization | FR11.1, C5 |
| BR1.2 | 관리자 로그인 → ADMIN 토큰 | authorization | FR11.2, C5 |
| BR1.3 | 로그인 실패는 모두 같은 401, 더미 해시 비교 | policy | FR11.1, FR11.2 |
| BR1.4 | 비밀번호 72바이트 이하만 | validation | FR11.1 |
| BR2.1 | 공통 발급기 RS256, C4 클레임, 30분 | policy | FR11.1, FR11.2, C4 |
| BR2.2 | 고객 sub=user_id, typ=CUSTOMER | policy | FR7.1 |
| BR2.3 | 고객 앱은 공개 키로 검증하고 user_id 주체 제공 | authorization | FR7.1 |
| BR2.4 | 고객 갱신 토큰 typ=REFRESH, 갱신에서만 | validation | FR7.1 |
| BR3.1 | 개인 키는 파일 경로 + kid 환경 변수, 없으면 시작 실패 | constraint | FR11.1, ADR-005 |
| BR3.2 | 공개 키는 `<kid>.pem` 디렉터리, 짝 확인, 이전 키 7일 유지 | constraint | FR11.1, C4 |
| BR3.3 | 세 앱이 같은 키 쌍·kid | policy | FR11.1, ADR-005 |
| BR4.1 | 비밀번호는 BCrypt 해시로만 | constraint | FR11.1, FR11.2 |
| BR4.2 | loginId 형식·유일, 대소문자 구분 | validation | FR11.1, FR11.2 |
| BR4.3 | 호스트 자격 증명은 기존 Host에 1개 | constraint | FR11.1 |
| BR5.1 | 시드는 환경 변수로, 없을 때만 생성 | policy | FR11.1, FR11.2 |
| BR5.2 | 시드 비밀번호 8~72바이트 | validation | FR11.1, FR11.2 |
