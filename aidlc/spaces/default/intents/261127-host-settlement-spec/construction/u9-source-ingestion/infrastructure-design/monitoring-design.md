# U9 모니터링 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-design/observability-design.md`(NFR7.36~NFR7.38), `performance-design.md`(NFR7.25~NFR7.28)
>
> 지표 수집 도구와 알림 시스템은 없습니다(기존 구성, 운영 국면 범위 밖). 로그와 대사 API가 확인 수단입니다.

## Metrics & KPIs

| 항목 | 출처 | 확인 방법 |
|---|---|---|
| 실행당 처리 건수·걸린 시간 | `source_ingestion.run` 로그 | 로그 검색. 시험은 500건 10초를 단정(NFR7.25) |
| 확정 위치·읽은 위치·마지막 실행 시각 | 대사 API `ingestion` | 관리자가 조회 |
| 미해결 빈틈·격리·확인 대기 건수 | 대사 API `categories.unprocessed`, `source_ingestion.attention` 로그 | 관리자 조회, 로그 |
| 사건 기록부터 첫 수집까지의 시간 | 끝단 간 단계 출력 | NFR7.27 측정, code-summary 기록 |

## Alerts

알림 시스템이 없어 규칙은 두지 않습니다. 운영 국면에서 알림을 만들 때 쓸 기준은 다음과 같습니다.
- `source_ingestion.failed`가 연속 3회
- `expired_gaps > 0`이 1시간 넘게 지속
- `lastRunAt`이 주기의 5배 넘게 지남

## SLIs / SLOs

이 단위는 SLO를 새로 정하지 않습니다. 검증 기준은 다음과 같습니다.
- NFR7.25: 500건을 10초 안에 처리
- NFR7.26: 반영 지연 = 주기 + 실행 시간(+ 빈틈 대기)
- NFR7.28: 대사 5초

## Logs & Tracing

| 로그 | 수준 | 내용 | 근거 |
|---|---|---|---|
| `source_ingestion.run` | INFO | 건수, 위치, 시간 | NFR7.36 |
| `source_ingestion.skipped` | INFO | 잠금 경합·실행 중 | NFR7.29 |
| `source_ingestion.attention` | WARN | 만료 빈틈·미해결 격리 건수 | NFR7.37 |
| `source_ingestion.failed` | ERROR | 단계, 예외 클래스(본문 값 없음) | NFR7.37, NFR6.24 |
| `source_ingestion.admin` | INFO | 처리 종류, 대상 ID, 결과(사유 원문 없음) | NFR6.24 |

분산 추적은 없습니다. 관리자 API 요청은 U8 요청 ID 로그 체계를 그대로 씁니다.
