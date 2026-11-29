# U11 CI/CD 구성: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-design/`(전체), `construction/u11-settlement-dispute/functional-design/functional-spec.md`(6절), `inception/domain-design/components.md`(SettlementDispute, 외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/verify-settlement.sh`, `settlement-service/tests/db/conftest.py`, `settlement-service/tests/test_migrations.py`

`.github/workflows/main.yml`과 `scripts/verify.sh`의 단계는 바꾸지 않습니다. U11 시험은 단계 2(`stage_python` → `scripts/verify-settlement.sh`)에서 pytest 전체와 함께 실행됩니다(린트·형식, 커버리지 80% 하한 포함).

## 1. 바뀌는 것

| 파일 | 변경 |
|---|---|
| `settlement-service/src/settlement/dispute/` | 신규: `__init__`, `models`, `service`, `consistency`, `api` |
| `settlement-service/src/settlement/startup.py` | 라우터 두 개 연결 |
| `settlement-service/migrations/versions/0004_settlement_dispute.py` | 신규(만들기만). `revision = "0004"`, `down_revision = "0003"`. 기존 파괴적 문장 검사가 `upgrade` 본문에서 `drop_*`·`DELETE`·`TRUNCATE` 단어를 찾으므로, 외래 키 삭제 동작은 원시 SQL `ON DELETE` 대신 `ondelete=` 인자를 쓰거나 두지 않습니다(이 단위는 두지 않음) |
| `settlement-service/migrations/env.py` | U11 모델 가져오기(자동 생성·비교 대상) |
| `settlement-service/tests/test_migrations.py` | 기대 목록에 0004. 파괴적 문장 검사가 0004에도 적용됨 |
| `settlement-service/tests/db/test_schema.py` | 마이그레이션 스키마와 모델 비교에 U11 표 포함 |
| `settlement-service/tests/db/conftest.py` | `_U10_TABLES` 맨 앞에 `dispute_status_history`, `settlement_dispute`(외래 키 정리 순서) |
| `settlement-service/tests/db/statement/dispute/` | 신규: `__init__.py`, `conftest.py`(자동 `check_disputes`, `allow_inconsistency`면 건너뜀), 시험 파일 |
| `settlement-service/README.md` | API 절에 U11 경로·오류 코드 |

## 1.1 시험 분류 (요구사항별 결과는 code-summary에 기록)

| 분류 | 확인 내용 | 요구사항 |
|---|---|---|
| 흐름 | 제기 201·이력, 승인(양수·음수, 합계·상태·항목 불변)·반려, 목록 필터·정렬·쪽 | FR21, NFR7.73 |
| 권한 | 세 경로 × 역할(401·403), 다른 호스트·초안·없는 정산서 404, 없는 이의 404 | NFR6.31, NFR6.32 |
| 입력 | 모르는 필드, 금액 경계·형식·null, REJECT 금액, 길이·공백만 | NFR6.33 |
| 상태 | 처리 완료 정산서 제기 409, 열린 이의 409, 결정된 이의 409, 처리 완료 뒤 승인 409·반려 200 | BR1.2, BR1.4, BR2.3, BR2.5 |
| 경합 | 결정 둘, 지급 대 승인 두 순서, 제기 둘 | NFR3.23~3.25 |
| 실패 주입 | 이의 이력 저장 실패 → 조정·정산서·이의 그대로 | NFR7.72 |
| 정합성 | 자동 점검(U10 + U11), 위반 네 종류를 점검이 잡음 | NFR4.4 |
| 이력·로그 | 수행자·시각, 로그 형식과 금지 항목, 커밋 뒤 성공 로그 | NFR6.35, NFR7.74, NFR7.75 |
| 삭제 없음 | 소스·라우터에 DELETE 없음 | NFR5.7 |
| 성능(`perf`) | 승인 한 건(항목 1,000건 정산서), 제기 한 건, 목록 1,000건 중 200 | NFR1.8 |

## 2. 검증 순서와 격리 값

- 격리 값(Main 배정): `VERIFY_DB_NAME=yeogi_verify_u11`, `BASELINE_PORT_OFFSET=10`, `VERIFY_REDIS_DB=1`. 기준선 키트에는 `BASELINE_REDIS_DB=1`을 줍니다.

| 순서 | 명령 | 기록 |
|---|---|---|
| 1 | `scripts/verify-settlement.sh`(같은 격리 값, 개발 중) | 통과 수, 커버리지 |
| 2 | `./scripts/verify.sh` | 종료 코드 0 |
| 3 | 기준선 키트 + `compare.sh` | 회귀 0건(기존 서비스 변경 없음) |

- 기존 흐름을 바꾸지 않으므로 변경 전 특성 시험은 없습니다. 기존 U10 시험이 그대로 통과하는 것이 회귀 확인입니다(NFR8.22).

## 3. 병합과 계약

- 구현 시작 전과 PR 전에 최신 `origin/feature-try-ai-dlc`를 병합합니다.
- 계약 C7·C8에 더하는 항목은 Main의 문서 PR로 요청합니다(PR 본문에 적음).
  - 409 사유: `DISPUTE_ALREADY_OPEN`, `DISPUTE_ALREADY_DECIDED`, `DISPUTE_NOT_ALLOWED`, `STATEMENT_ALREADY_PROCESSED`
  - 목록 필터: `status`, `statementId`, `limit`, `offset`
