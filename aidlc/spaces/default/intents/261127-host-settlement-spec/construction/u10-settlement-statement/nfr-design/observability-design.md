# U10 관찰성 설계: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-requirements/`(전체), `construction/u10-settlement-statement/functional-design/`(BR1~BR10, functional-spec), `inception/contract-design/contract-summary.md`(C7·C8, C9), U8·U9 코드(`settlement-service/src/settlement/`)

로거는 `settlement.statement`이고, U8 로그 형식(요청 ID, 값 정리 `clean`)을 따릅니다.

| 로그 | 수준 | 내용 | 근거 |
|---|---|---|---|
| `statement.generation month=… created=… refreshed=… carryovers=… global_warnings=… failed=… seconds=…` | INFO(실패 있으면 ERROR 한 줄 추가) | 월 생성 실행 결과 | NFR7.42 |
| `statement.reflection refund_adjustments=… late_adjustments=… carryovers=… drafts_refreshed=… failed=… seconds=…` | INFO | 반영 작업 결과 | NFR7.43 |
| `statement.overdue drafts=…` | WARN | 기한 초과 초안 수(사람 결정 Q3) | NFR7.44 |
| `statement.failed statement_id=… stage=… error=<예외 종류>` | ERROR | 정산서 하나의 실패(본문 값 없음) | NFR7.44, NFR7.41 |
| `statement.inconsistent statement_id=… field=…` | ERROR | 정합성 점검 불일치 | NFR4.1 |
| `statement_jobs.skipped reason=busy\|already_running` | INFO | 작업 잠금 경합 | NFR3.10 |
| `statement.admin action=confirm\|payout\|generate target=… result=…` | INFO | 관리자 처리 결과 | NFR6.28 |
| `statement_jobs.lock_lost` | ERROR | 작업 잠금 연결 끊김으로 작업 중단 | NFR3.10, NFR7.41 |
| `statement.generation_retry month=… attempts=…` | WARN | 같은 달이 RUNNING으로 남아 다시 시도(2회째부터) | NFR7.41 |
| `statement.integrity_violation check=… count=…` | ERROR | 표 사이 중복 점검 위반 | NFR4.3 |

- 금액과 사건 본문은 로그에 넣지 않습니다(NFR6.30).
- 관리자 상세가 상태 기준 화면입니다(NFR7.45). 상태 이력, 지급 기록, 경고, 기한 초과 여부를 줍니다.
- 커버리지(NFR8.11): `verify-settlement.sh`의 80% 하한을 그대로 씁니다.
- 기준선(NFR8.10): 기준선 키트를 실행하고 `compare.sh`로 비교합니다.
