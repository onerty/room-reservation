# U10 확장성 요구사항: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR3.10 | 정산서 작업(초안 생성, 확정 후 반영)은 정산 서비스 인스턴스가 여럿이어도 한 번에 하나만 실행합니다. 잠금은 작업 전용 DB 연결에서 \`settlement_lock\` 행 \`statement_jobs\`를 \`FOR UPDATE\`로 잡고, 작업 전체(여러 정산서 묶음 커밋 포함)가 끝날 때까지 그 연결의 트랜잭션을 열어 둡니다. 묶음 처리는 다른 연결에서 커밋합니다. 잠금 행은 Alembic 0003이 넣습니다. 주기 작업은 잠금을 5초 기다리고 넘으면 그 주기를 INFO로 건너뜁니다. 같은 프로세스 안에서 앞 실행이 끝나지 않았으면 그 주기를 건너뜁니다 | 통합 시험: 별도 세션 두 개(서로 다른 연결)로 생성을 동시에 실행하면 하나는 기다리거나 건너뛰고, 결과는 한 번 실행과 같습니다(정산서·항목·조정·이월 대기 조정 중복 0). 한 세션이 잠금을 쥔 동안 다른 세션의 생성 요청 API는 409. 0003 적용 뒤 잠금 행 존재 | NFR3, BR3.2, BR5.5, 리뷰 1차 Major |
| NFR3.11 | 정산서 하나의 변경(생성 갱신, 확정, 조정, 지급 기록)은 정산서 행 잠금으로 직렬화되고, API 요청은 If-Match version이 다르면 409입니다 | 통합 시험: 지급 기록과 환불 조정 동시 실행, 같은 version으로 두 번 확정 | FR19.5, ADR-014, BR6.5 |
| NFR3.12 | 생성 요청 API는 정산서 작업 잠금을 5초 기다리고, 넘으면 409 STATEMENT_JOBS_BUSY입니다 | API 시험 | functional-spec 2절 |
| NFR3.13 | 같은 요청을 반복하거나 실패 뒤 다시 실행해도 정산서, 항목, 조정, 반영 기록, 이력이 중복되거나 빠지지 않습니다. 최종 방어선은 유일 제약입니다: 정산서 (숙소, 호스트, 월), 정산 항목의 원천 거래 ID, 조정·이월 대기 조정의 (원인 유형, 원인 ID), 반영 기록의 원천 환불 ID, 지급 기록의 정산서 ID | 통합 시험: 생성 2회, 반영 작업 2회, 실패 주입 뒤 재실행 결과 비교 | NFR3, FR16.2, FR16.3, FR18.4 |
