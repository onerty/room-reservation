# U3 엔티티 모델: 인증과 계정 (u3-identity-access)

> 근거 문서: `inception/units-generation/unit-of-work.md`(U3), `inception/domain-design/decisions.md`(ADR-005, ADR-009, ADR-015), `inception/contract-design/contract-summary.md`(C4 토큰 계약, C5 호스트·관리자 로그인), `inception/delivery-planning/bolt-plan.md`(B3, 시드 계정 결정), `inception/requirements-analysis/requirements.md`(FR7.1, FR11.1, FR11.2, NFR6)
>
> 이 단계에 배정된 결정은 두 가지입니다(github-tracking.md 구현 단계 실행 기준, 이슈 #4).
> - 계정 엔티티의 컬럼 타입·제약·인덱스
> - RS256 키 쌍 주입 방식
>
> 시드 계정을 둔다는 것은 이미 결정되어 있습니다(bolt-plan "결정됨: 시드 데이터"). 비밀번호를 커밋에 넣지 않는 방식은 rules.md BR5에 둡니다.

```yaml
entities:
  - name: HostCredential
    description: 숙소 운영자(Host)가 로그인할 때 쓰는 자격 증명입니다. 기존 Host 한 명에 하나만 둡니다.
    storage: 표 host_credential (신규, U3 마이그레이션)
    attributes:
      - name: id
        logical_type: 64비트 정수
        required: true
        unique: true
        constraints: [대리 키, DB 자동 증가]
        note: 토큰의 sub(주체 ID)로 씁니다(C4)
      - name: host
        logical_type: 참조
        required: true
        unique: true
        references: Host.hostId
        note: 토큰의 hostId 값입니다(C4). 호스트 한 명에 자격 증명 하나(1:1)
      - name: loginId
        logical_type: 문자열
        required: true
        unique: true
        min: 3
        max: 64
        constraints: ["^[A-Za-z0-9._@-]{3,64}$", "대소문자를 구분해 비교"]
      - name: passwordHash
        logical_type: 문자열
        required: true
        max: 100
        constraints: [BCrypt 해시(기존 공통 PasswordEncoder, #16), 원문 저장 금지]
      - name: createdAt
        logical_type: 시각(UTC, 마이크로초)
        required: true
        note: DB 세션 UTC(ADR-015)
    entity_constraints:
      - "loginId 유일"
      - "host 유일(호스트당 자격 증명 1개)"
    indexes:
      - { name: 기본 키, columns: [id] }
      - { name: loginId 유일 인덱스, columns: [loginId], purpose: 로그인 조회 }
      - { name: host 유일 인덱스, columns: [host], purpose: 1:1 보장, 외래 키 }
    relationships:
      - target: Host (기존)
        cardinality: "Host 1 : HostCredential 0..1"
        direction: HostCredential → Host (외래 키)

  - name: AdminUser
    description: 관리 기능(수수료율 설정, 정산 확정, 지급 기록 등)을 수행하는 관리자 계정입니다. 관리자 행위의 수행자 기록에 쓰입니다(FR11.2, FR19.3).
    storage: 표 admin_user (신규, U3 마이그레이션)
    attributes:
      - name: id
        logical_type: 64비트 정수
        required: true
        unique: true
        constraints: [대리 키, DB 자동 증가]
        note: 토큰의 sub입니다. 정산 서비스가 createdBy 등에 남기는 값입니다(U8 등록 기록)
      - name: loginId
        logical_type: 문자열
        required: true
        unique: true
        min: 3
        max: 64
        constraints: ["^[A-Za-z0-9._@-]{3,64}$", "대소문자를 구분해 비교"]
      - name: passwordHash
        logical_type: 문자열
        required: true
        max: 100
        constraints: [BCrypt 해시, 원문 저장 금지]
      - name: createdAt
        logical_type: 시각(UTC, 마이크로초)
        required: true
    entity_constraints:
      - "loginId 유일"
    indexes:
      - { name: 기본 키, columns: [id] }
      - { name: loginId 유일 인덱스, columns: [loginId], purpose: 로그인 조회 }
    relationships: []

  - name: AccessToken
    description: 저장하지 않는 값 객체입니다. IdentityAccess가 RS256으로 서명해 발급하는 접근 토큰입니다(계약 C4).
    storage: 없음(서명된 문자열)
    attributes:
      - { name: kid, logical_type: 문자열, required: true, note: "헤더. 서명 키 식별자" }
      - { name: iss, logical_type: 문자열, required: true, allowed_values: [yeogi-identity] }
      - { name: sub, logical_type: 문자열, required: true, max: 64, note: "CUSTOMER는 users.user_id, HOST는 host_credential.id, ADMIN은 admin_user.id(10진 문자열)" }
      - { name: typ, logical_type: 열거, required: true, allowed_values: [CUSTOMER, HOST, ADMIN] }
      - { name: hostId, logical_type: 정수, required: "typ == HOST일 때만", note: "host.host_id" }
      - { name: iat, logical_type: 초 단위 시각, required: true }
      - { name: exp, logical_type: 초 단위 시각, required: true, note: "iat + 1800초(30분)" }
      - { name: jti, logical_type: 문자열, required: true, note: "무작위 UUID" }

  - name: RefreshToken
    description: 고객(customer 앱)만 쓰는 갱신 토큰입니다. 저장하지 않습니다. 기존 갱신 흐름을 유지하려고 둡니다.
    storage: 없음(서명된 문자열)
    attributes:
      - { name: kid, logical_type: 문자열, required: true }
      - { name: iss, logical_type: 문자열, required: true, allowed_values: [yeogi-identity] }
      - { name: sub, logical_type: 문자열, required: true, note: "users.user_id" }
      - { name: typ, logical_type: 열거, required: true, allowed_values: [REFRESH], note: "접근 토큰의 typ 목록에 없는 값이라, 정산 서비스와 접근 토큰 검증에서 거부됨" }
      - { name: iat, logical_type: 초 단위 시각, required: true }
      - { name: exp, logical_type: 초 단위 시각, required: true, note: "iat + 7일(기존 값 유지)" }
      - { name: jti, logical_type: 문자열, required: true }

  - name: SigningKeySet
    description: 저장하지 않는 설정 값입니다. 토큰 서명용 개인 키와 검증용 공개 키 묶음입니다(이 단계에서 정한 키 주입 방식).
    storage: 실행 환경의 파일과 환경 변수(저장소에 커밋하지 않음)
    attributes:
      - { name: privateKeyFile, logical_type: 파일 경로, required: "발급하는 앱(customer, host, admin)", note: "IDENTITY_JWT_PRIVATE_KEY_FILE. PKCS#8 PEM, RSA 2048비트 이상" }
      - { name: kid, logical_type: 문자열, required: "발급하는 앱", constraints: ["^[A-Za-z0-9_.-]{1,64}$"], note: IDENTITY_JWT_KID }
      - { name: publicKeysDir, logical_type: 디렉터리 경로, required: "검증하는 앱(customer)", note: "IDENTITY_JWT_PUBLIC_KEYS_DIR. <kid>.pem(SPKI PEM) 파일들. 정산 서비스의 SETTLEMENT_JWT_PUBLIC_KEYS_DIR와 같은 형식이라 같은 디렉터리를 가리킬 수 있음" }
```

## 물리 타입 (MySQL 8, 이 단계에서 확정)

표 기본값은 기준선과 같습니다: InnoDB, `utf8mb4`, `utf8mb4_0900_ai_ci`. `login_id`만 대소문자를 구분하도록 `utf8mb4_bin` 콜레이션을 씁니다.

| 표.컬럼 | 타입 | NULL | 기타 |
|---|---|---|---|
| `host_credential.id` | `bigint` | NOT NULL | AUTO_INCREMENT, PRIMARY KEY |
| `host_credential.host_id` | `bigint` | NOT NULL | UNIQUE `uk_host_credential_host`, FOREIGN KEY `fk_host_credential_host` → `host.host_id` |
| `host_credential.login_id` | `varchar(64)` COLLATE `utf8mb4_bin` | NOT NULL | UNIQUE `uk_host_credential_login_id` |
| `host_credential.password_hash` | `varchar(100)` | NOT NULL | BCrypt 60자 + 여유 |
| `host_credential.created_at` | `datetime(6)` | NOT NULL | UTC |
| `admin_user.id` | `bigint` | NOT NULL | AUTO_INCREMENT, PRIMARY KEY |
| `admin_user.login_id` | `varchar(64)` COLLATE `utf8mb4_bin` | NOT NULL | UNIQUE `uk_admin_user_login_id` |
| `admin_user.password_hash` | `varchar(100)` | NOT NULL | |
| `admin_user.created_at` | `datetime(6)` | NOT NULL | UTC |

- **`utf8mb4_bin`을 쓰는 이유**: 기본 콜레이션(`_ai_ci`)은 대소문자를 구분하지 않습니다. 그러면 유일 인덱스가 "Admin"과 "admin"을 같은 값으로 막고, 조회도 대소문자를 무시합니다. BR4.2(대소문자 구분)와 맞추려고 이 컬럼만 이진 콜레이션을 씁니다.
- **JPA 엔티티와 맞추기**: 앱은 `ddl-auto: validate`로 시작합니다. 또 `verify.sh`는 Hibernate가 만든 기준 스키마와 마이그레이션 결과를 비교합니다. 그래서 JPA 엔티티의 컬럼 정의와 인덱스·제약 이름을 위 표와 같게 맞춥니다(구체 방법은 Code Generation).

## 요약

- **저장하는 엔티티**: `HostCredential`(호스트 자격 증명), `AdminUser`(관리자)를 새로 둡니다. 둘 다 Flyway 마이그레이션으로 만듭니다(ADR-009).
- **저장하지 않는 값**: 접근 토큰과 갱신 토큰은 계약 C4를 따릅니다. 서명 키는 파일과 환경 변수로 주입합니다.
- **기존 고객 토큰의 변화**:
  - 서명: 고정 문자열 키 HS512 → RS256 공통 발급기
  - sub: 이메일 → `user_id`
  - 접근 토큰 유효 시간: 1시간 → 30분(C4)
  - 로그인 응답 형식은 #17의 회원 요약 형식을 유지합니다.

## 이 단계에서 확정한 것과 후속 단계로 넘기는 것

| 항목 | 정한 단계 | 내용 |
|---|---|---|
| 계정 컬럼 타입·제약·인덱스 | 이 단계 | 위 YAML |
| RS256 키 주입 | 이 단계 | 개인 키 파일 + kid 환경 변수, 공개 키 디렉터리(`<kid>.pem`) |
| 토큰 클레임 | Contract Design(C4) | 그대로. 고객 sub와 갱신 토큰 typ만 이 단계에서 정함(BR2.2, BR2.4) |
| 시드 방식 | 이 단계(BR5) | 환경 변수로 받은 계정을 앱 시작 시 없을 때만 만듦 |
| 서명 라이브러리, 모듈 배치, 빈 등록 조건 | NFR Requirements(기술 스택)·NFR Design | - |
| 로그아웃 블랙리스트 확인, `/me` 500 | 범위 밖 | bugfix #18·#19가 U3 이후 처리 |
| 결제·취소 API의 본인 확인 적용 | U5 | U3는 인증된 고객의 user_id를 제공함(FR7.1 토큰 부분) |
