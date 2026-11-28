# U9 관측성 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/observability-requirements.md`(NFR7.36~NFR7.38), `security-requirements.md`(NFR6.24)

## 1. 실행 로그 (NFR7.36, NFR7.37)

로거 이름은 `settlement.source_ingestion`입니다. U8 요청 문맥 로그와 같은 형식이고, 값은 키=값입니다.

- INFO(실행마다):
  ```
  source_ingestion.run read=<n> applied=<n> duplicate=<n> ignored=<n> quarantined=<n> held=<n>
    new_gaps=<n> pending_gaps=<n> expired_gaps=<n> committed=<seq> scanned=<seq> elapsed_ms=<ms>
  ```
- INFO(잠금 경합): `source_ingestion.skipped reason=lock_busy|already_running`
- WARN(미해결이 있을 때): `source_ingestion.attention expired_gaps=<n> open_malformed=<n> open_conflict=<n>`
- ERROR(실행 실패): `source_ingestion.failed stage=<read|process|commit> error=<예외 클래스>`
- INFO(관리자 처리): `source_ingestion.admin action=<retry|exclude|attribute|confirm_rollback> target=<eventId|reviewId|sequence> result=<ok|conflict>`

본문 값, 사유 원문, 예외 메시지는 남기지 않습니다(NFR6.24).

## 2. 대사 API (NFR7.38)

`GET /api/v1/admin/reconciliation` 응답에는 다음을 넣습니다.
- `ingestion`: committedPosition, scannedPosition, lastRunAt
- `categories`: 정상 수집(날짜별 원천·정산 건수), 초기 반영, 확인 대기, 미처리
- `mismatches`: 날짜·유형·원천·정산 건수

기간 매개변수(`from`, `to`, KST 날짜)가 없으면 운영 시작 이후 전체입니다. 운영 시작 시각이 없으면 처음부터 전부입니다.
