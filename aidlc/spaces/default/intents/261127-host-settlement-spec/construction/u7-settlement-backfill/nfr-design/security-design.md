# U7 보안 설계: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/nfr-requirements/`(performance-requirements, security-requirements, scalability-requirements, reliability-requirements, observability-requirements, tech-stack-decisions, reviews/review-01.md), `construction/u7-settlement-backfill/functional-design/`(functional-spec, rules), `inception/contract-design/contract-summary.md`(contract-summary C2·C3, 1.1~1.4절), 기존 코드(`yeogi-batch`, `yeogi-common` settlement.outbox·reservation, `settlement-service` source_ingestion)

## 1. 접근과 비밀값 (NFR7.76, NFR7.77)

- 기존 배치 연결 환경 변수만 씁니다. 새 속성은 비밀이 아닙니다.
- HTTP 진입점이 없습니다. 작업 빈은 있어도 Runner가 없으면 실행되지 않습니다(`spring.batch.job.enabled=false`).
- 켜진 동안은 기동할 때마다 실행됩니다. 절차에 "끝나면 끈다"와 "인스턴스 하나에서만 켠다"를 적습니다. 어기더라도 멱등이라 사건이 늘지 않습니다(NFR3.26, NFR3.28).

## 2. 실수 방지 (NFR7.80, NFR7.89)

- 실행 조건은 둘이고, 하나라도 맞지 않으면 사건 없이 FAILED입니다. Tasklet이 예외를 던집니다.
  1. `operation-started-at`이 있음(MISSING_START)
  2. 그 시각이 지금보다 미래가 아님(START_IN_FUTURE)
- 결제가 COMPLETED인 대상은 판정 단계에서 항상 CANCEL_UNCERTAIN이 붙으므로 CONFIRMED가 될 수 없습니다(Q3 A). 잘못 지급되는 길은 관리자 지정뿐이고, 지정은 ADMIN 토큰과 이력이 있습니다(U9).

## 3. 로그와 사건 (NFR7.78, NFR7.79)

- 로그에는 예약 ID, 건수, 사유 코드, 오류 클래스 이름, T, 운영 시작 월만 남기고 예외 메시지는 남기지 않습니다.
- 사건 본문은 record 필드로 고정하고 단위 시험이 필드 목록을 확인합니다.

## 4. 변경 범위 (NFR5.8)

- DELETE·UPDATE 문이 없습니다. 시험은 예약·결제·환불 행의 실행 전후 값을 비교합니다.
