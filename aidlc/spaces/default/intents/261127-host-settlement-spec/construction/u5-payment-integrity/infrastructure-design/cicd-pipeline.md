# U5 CI/CD 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-design/`(전체), `construction/u5-payment-integrity/functional-design/functional-spec.md`(6절 구현 순서), `inception/domain-design/components.md`(외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/migration/README.md`, `scripts/e2e/run-e2e.sh`

`.github/workflows/main.yml`은 바꾸지 않습니다. CI는 `./scripts/verify.sh`를 실행하므로 아래 변경이 CI에도 그대로 적용됩니다.

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| `yeogi-migration/.../V7__payment_attempt.sql` | 신규(infrastructure-specification 1절) |
| `yeogi-migration/src/test/.../MigrationTest.java` | 기대값에 V7을 더합니다(실행 수, 버전 집합, 기준선 뒤 실행 수, 표 수 +1). V7 데이터 처리 시험(reliability-design 3절)을 추가합니다 |
| `scripts/verify.sh` | Flyway 이력 기대값 두 개에 `7:SQL:1`을 더합니다 |
| `scripts/migration/post-baseline-entity-tables.txt` | `payment_attempt`를 더합니다(Hibernate 기준 스키마에서 지우고 Flyway가 만들게 함, U3 방식) |
| `scripts/migration/post-baseline-entity-revert.sql` | `payment`·`payment_cancel`에 더한 열을 지우는 문장을 덧붙입니다(U4 방식, 격리 스키마에서만 실행) |
| `scripts/baseline/run-scenarios.sh` | PY1~PY3 결제·취소 호출에 예약한 고객의 토큰을 씁니다(RS5와 같은 토큰 발급 함수). PY4는 토큰 없음 401과 다른 고객 토큰 403 p0002를 모두 확인합니다 |
| `yeogi-customer` 시험(새로 만듦, `customer.payment` 패키지) | `PaymentCharacterizationTest`(NFR8.14, 커밋 A), `PaymentFlowTest`(결제·취소 정상, 사건 4건·본문·시각 UTC, 금액 불일치 커밋, 재결제 멱등, 기존 PENDING p0003, 귀속 없음 r0006, 응답 형식, 로그(금액·사유 없음): NFR7.50·7.51·7.53~7.55·7.57~7.59·8.12·8.16), `PaymentAuthorizationTest`(POST·DELETE 401·403 p0002, 변경 0건: NFR7.46·7.47), `PaymentConcurrencyTest`(결제 둘, 취소 둘, 결제 대 만료 두 방향: NFR3.14~3.16), `PaymentLockTimeoutTest`(예약 행 대기 409, 재고 행 1205 결정적 경로, 교착 불변식, 대기 설정 복원, 예약 행만 잠그는 SQL: NFR3.18·8.13), `PaymentFailureInjectionTest`(결제 3곳·취소 3곳 실패 주입: NFR7.51·7.52). 모두 `verify.sh` 단계 1(`./gradlew test`, `testKst` 포함)에서 실행됩니다 |
| `yeogi-common` 시험(새로 만듦) | `PaymentEventPayloadTest`(본문 키 집합이 계약 C2와 같음, 개인정보 없음: NFR7.49) |
| `yeogi-customer` 시험 `SettlementE2eProducerTest`, `settlement-service/tests/e2e/test_skeleton.py` | 실제 결제·취소 시나리오(reliability-design 4절). `scripts/e2e/run-e2e.sh`의 신호·기다림 한도는 그대로입니다 |
| `settlement-service` U9 `source.py` | 초기 반영 대상 질의(infrastructure-specification 3절) |

## 2. 검증 순서와 격리 값

- 격리 값(Main 배정): `VERIFY_DB_NAME=yeogi_verify_u5`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`. 기준선 키트에는 `BASELINE_REDIS_DB=1`을 함께 줍니다(Feature 배정 번호, 다른 Worker와 겹치지 않음). 기준선 스키마 이름은 키트 기본값(포트 오프셋에서 계산)을 씁니다.
- 특성 시험의 실행 기록(NFR8.14, U4 cicd-pipeline 4절과 같은 방식)

| 순서 | 커밋·명령 | 기록 |
|---|---|---|
| 1 | 커밋 A(시험만, 제품 코드 변경 없음): 결제·취소 특성 시험 | 커밋 해시 |
| 2 | 커밋 A 상태에서 변경 전 실행(아래 4단계) | 통과 수, 명령, 날짜, 커밋 해시 |
| 2.1 | 커밋 A 상태(변경 전 앱)에서 갱신한 기준선 키트 실행 | PY1 PASS, PY2·PY3·PY4 FAIL(키트 변경만으로는 판정이 바뀌지 않음을 기록) |
| 3 | 커밋 B 이후(구현): 같은 시험. 의도한 변경(인증, 재결제, 원자성)은 시험에 반영 | 모두 통과 |
| 4 | `./scripts/verify.sh`(격리 값) | 종료 코드 0(단계 3 끝단 간 포함) |
| 5 | 기준선 키트 갱신 뒤 실행 + `compare.sh` | PY2·PY3·PY4 FAIL→PASS, PY1 PASS 유지, 회귀 0건 |

- 변경 전 실행은 `verify.sh`를 쓰지 않습니다. `verify.sh`는 끝날 때 격리 스키마를 지우고 전체 시험과 커버리지를 함께 돌리기 때문입니다(U4와 같은 이유). 대신 다음 순서로 실행합니다.
  1. `yeogi_verify_u5_pre`를 만듭니다(`mysql_cli`, utf8mb4).
  2. 그 스키마로 `./gradlew :yeogi-migration:bootRun`을 실행합니다(`DB_URL`을 그 스키마로, `MIGRATION_DB_*`).
  3. `SPRING_DATA_REDIS_DATABASE=1 ./gradlew :yeogi-customer:test --tests '*PaymentCharacterizationTest'`를 실행합니다(`DB_URL`은 같은 스키마).
  4. 스키마를 지웁니다.
- 커밋 A는 merge commit 머지로 이력에 남으므로 누구나 돌아가 같은 실행을 할 수 있습니다. 기록(명령, 날짜, 커밋 해시, 결과)은 `code-summary.md`에 남깁니다.
- 기준선 키트의 판정이 바뀌면 README "기존 서비스 기능 검증 현황"과 `verification/baseline-existing-features.md` 반영이 필요합니다. README는 사람의 파일이고 정산 기록 문서는 Main이 docs PR로 하므로, U5는 바뀐 줄을 PR 본문에 적습니다.

## 3. 병합

- 구현 시작 전과 PR 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다.
- 고객 보안 파일(`JwtAuthenticationFilter`, `SecurityConfig`)은 bugfix 단위와 충돌할 수 있으므로, 병합할 때 확인합니다.
