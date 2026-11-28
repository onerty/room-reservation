# U5 인프라 명세: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-design/`(전체), `construction/u5-payment-integrity/functional-design/functional-spec.md`(6절 구현 순서), `inception/domain-design/components.md`(외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/migration/README.md`, `scripts/e2e/run-e2e.sh`

U5는 새 인프라를 더하지 않습니다. 기존 customer 앱, 공유 MySQL 스키마, Flyway 마이그레이션 실행기를 씁니다.

## 1. 저장소

- Flyway `V7__payment_attempt.sql`
  - `payment_attempt` 표를 만듭니다(`CREATE TABLE IF NOT EXISTS`).
  - 기존 행을 복사합니다(`-- legacy-copy:begin` ~ `-- legacy-copy:end` 구간, NOT EXISTS 조건).
  - FAILED 행의 `reservation_id`를 NULL로 바꿉니다(UPDATE).
  - `payment`에 `created_at`·`updated_at`을, `payment_cancel`에 `cancel_type`·`created_at`을 더합니다(ADD COLUMN, NULL 허용). 기존 값은 UPDATE로 채웁니다.
- `check-destructive.sh`에 걸리는 문장(DELETE, DROP, ALTER MODIFY/CHANGE, RENAME)은 쓰지 않습니다.
- 열 이름·순서·외래 키 이름은 엔티티 매핑과 같게 합니다. 외래 키 이름은 `@ForeignKey`로 직접 적고, ADD COLUMN에는 `AFTER`를 씁니다(U4와 같은 방식).
  - `fk_payment_attempt_reservation`
  - `fk_payment_attempt_payment`
- 마이그레이션 실행기(`yeogi-migration`)
  - Spring Boot Flyway 자동 구성에 `Callback` 빈 `LegacyPaymentCheck`(`afterMigrate`)를 등록합니다.
  - 등록 여부는 `MigrationApplication` 실행 시험으로 확인합니다.

## 1.1 스키마 비교 통과 조건 (verify.sh 두 비교, 인프라 리뷰 1차 Major)

`compare-schema.sh`는 열 순서와 외래 키·인덱스 이름까지 비교합니다. Hibernate는 열을 ID, 기본 속성(이름순), 참조 속성(이름순)의 순서로 만듭니다(U4 cicd-pipeline 3절). 그래서 V7과 엔티티 매핑을 다음과 같이 맞춥니다.

| 표 | 열 순서(Hibernate 기준) | V7 | 엔티티 |
|---|---|---|---|
| `payment` | id, amount, **created_at**, paid_at, status, **updated_at**, reservation_id | `created_at datetime(6) NULL AFTER amount`, `updated_at datetime(6) NULL AFTER status` | `createdAt`·`updatedAt` `LocalDateTime` |
| `payment_cancel` | id, **cancel_type**, canceled_at, **created_at**, reason, refund_amount, payment_id | `cancel_type enum('CUSTOMER_CANCEL','UNPAID_EXPIRED') NULL AFTER id`(엔티티가 U4 `CancelType`을 써서 Hibernate 기준 스키마가 두 값. 코드 생성에서 고침), `created_at datetime(6) NULL AFTER canceled_at` | `cancelType` `@Enumerated(STRING)`, `createdAt` |
| `payment_attempt`(신규) | id, attempted_at, expected_amount, legacy_status, requested_amount, requested_by, result, payment_id, reservation_id | `CREATE TABLE IF NOT EXISTS`. 타입은 오른쪽 | `id bigint AUTO_INCREMENT`, `attempted_at datetime(6) NULL`, `expected_amount int NULL`, `legacy_status varchar(20) NULL`(`@Column(length = 20)`), `requested_amount int NOT NULL`, `requested_by bigint NULL`, `result enum('AMOUNT_MISMATCH','LEGACY_FAILED','LEGACY_PENDING','SUCCEEDED') NOT NULL`(`@Enumerated(STRING)`, Hibernate는 값 이름순), `payment_id bigint NULL`, `reservation_id bigint NULL` |

- 인덱스·외래 키(`payment_attempt`)
  - 인덱스 `ix_payment_attempt_reservation (reservation_id, attempted_at)`를 엔티티 `@Table(indexes = …)`와 V7에 둡니다.
  - 외래 키 `fk_payment_attempt_reservation`(→ reservation)은 위 인덱스를 씁니다. MySQL이 따로 만들지 않습니다.
  - 외래 키 `fk_payment_attempt_payment`(→ payment)는 MySQL이 같은 이름의 인덱스를 자동으로 만듭니다. `payment_id`에 인덱스를 따로 두지 않습니다(중복 방지).
  - V7은 표 → 인덱스 → 외래 키 순서로 만듭니다(Hibernate DDL 순서).
- 기존 표의 인덱스·외래 키는 바꾸지 않습니다. `payment.reservation_id` 유일 키 `UK3llq7…`와 외래 키 이름은 V1 그대로입니다.
- 확인 절차(U4와 같음): V7과 엔티티를 쓴 뒤 `verify.sh`를 실행합니다. 첫 비교(신규 Flyway 대 Hibernate)의 차이 출력에 위치·타입·이름 차이가 있으면 V7이나 매핑을 고치고 다시 실행합니다. V7은 아직 어디에도 적용되지 않았으므로 고쳐도 됩니다.
- 기존 DB 경로(두 번째 비교)
  - `post-baseline-entity-tables.txt`에 `payment_attempt`를 가장 앞에 더합니다. 이 표가 `payment`·`reservation`을 참조하므로 먼저 지웁니다.
  - 그다음 `post-baseline-entity-revert.sql`이 Hibernate 기준 스키마에서 다음 열을 지웁니다: `payment.updated_at`, `payment.created_at`, `payment_cancel.created_at`, `payment_cancel.cancel_type`.
  - 이렇게 V1 상태로 만든 뒤 Flyway가 V1.1~V7을 적용합니다.

## 2. 앱 설정

- 새 환경 변수는 없습니다. customer 앱의 기존 JWT·DB 설정을 씁니다.
- 결제·취소 경로가 인증 경로에 들어갑니다. 대상은 `JwtAuthenticationFilter`와 `SecurityConfig`입니다.

## 3. 정산 서비스 쪽

- `settlement-service/src/settlement/source_ingestion/source.py`의 `source_backfill_targets` 질의에 결제 상태 조건(COMPLETED·CANCELED)을 더합니다.
- 다른 U9·U10 코드는 바꾸지 않습니다.
