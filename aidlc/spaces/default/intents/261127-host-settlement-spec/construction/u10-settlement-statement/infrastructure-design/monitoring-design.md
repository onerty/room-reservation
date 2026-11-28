# U10 모니터링 설계: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-design/`(전체), `construction/u10-settlement-statement/nfr-requirements/`, `construction/u10-settlement-statement/functional-design/functional-spec.md`(2절 API, 3절 흐름), `inception/domain-design/components.md`(외부 의존성), U8·U9 구성(`settlement-service/`, `scripts/verify.sh`, `scripts/verify-settlement.sh`)

## Metrics (로그 기반)

외부 모니터링 도구는 없습니다. observability-design의 로그 줄이 지표 역할을 합니다.

| 지표 | 출처 | 기준 |
|---|---|---|
| 월 생성 시간 | `statement.generation … seconds` | 10만 건 10분 이내(NFR1.4). 시험에서 단정 |
| 반영 작업 시간 | `statement.reflection … seconds` | 미반영 환불 1,000건 1분 이내(NFR1.6) |
| 기한 초과 초안 | `statement.overdue drafts` | 0이 정상. 1 이상이면 WARN(사람 결정 Q3) |
| 실패·정합성 | `statement.failed`, `statement.inconsistent`, `statement.integrity_violation` | 0이 정상. ERROR |
| 작업 잠금 | `statement_jobs.skipped`, `statement_jobs.lock_lost` | skipped는 정보, lock_lost는 ERROR |

## SLIs

- 조회 API 응답 1초(NFR1.7, 성능 시험)
- 확정 전 대사 조회는 U9 대사 성능(NFR7.28, 5초)에 기댑니다. 확정 응답 시간 = 대사 조회 + 확정 처리입니다.
- 정합성: `check_statements` 불일치 0건(NFR4.1·NFR4.3), 확정 정산서 재계산 일치(NFR4.2)

## 확인 화면

관리자 상세 API가 정산서 상태의 기준 화면입니다(NFR7.45). 운영자 쪽은 호스트 API입니다.
