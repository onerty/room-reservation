# U11 모니터링 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-design/`(전체), `construction/u11-settlement-dispute/functional-design/functional-spec.md`(6절), `inception/domain-design/components.md`(SettlementDispute, 외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/verify-settlement.sh`, `settlement-service/tests/db/conftest.py`, `settlement-service/tests/test_migrations.py`

## Metrics (로그 기반)

| 지표 | 원천 | 뜻 |
|---|---|---|
| 접수 수 | INFO `statement.dispute result=submitted` | 이의 제기 건수 |
| 거부된 제기 | INFO `result=rejected reason=…` | not_found·not_allowed·already_open 분포 |
| 승인·반려 수 | INFO `result=approved` / `result=rejected_decision` | 결정 건수 |
| 거부된 결정 | INFO `result=decision_refused reason=…` | 특히 already_processed(지급과 경합) |
| 열린 이의 | `GET /admin/disputes?status=SUBMITTED` | 처리 대기 목록 |

## SLIs

- 열린 이의 수와 가장 오래된 접수 시각은 관리자 목록으로 확인합니다. 알림 시스템은 더하지 않습니다(사이드 프로젝트 규모).
- 정합성은 U11 점검 함수(`check_disputes`)가 시험마다 확인합니다. 운영에서는 필요할 때 관리자가 같은 함수를 부를 수 있지만, 이 단위는 주기 실행을 더하지 않습니다.

## 로그 내용 제한 (NFR6.34)

- 이의 내용·결정 사유·금액·토큰은 로그에 남기지 않습니다. 시험이 `caplog`로 확인합니다.
