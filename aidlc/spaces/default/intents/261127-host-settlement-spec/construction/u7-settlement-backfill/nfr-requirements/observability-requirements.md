# U7 관측 요구사항: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.90 | 시작할 때 INFO로 T(UTC)와 운영 시작 월(KST)을 남깁니다. 사람이 정산 서비스 설정과 바로 비교합니다 | 로그 캡처 시험 | BR1.1, FD 리뷰 1차 |
| NFR7.91 | 끝날 때 INFO 한 줄에 읽음·확정(스냅샷/복원)·확인 필요(스냅샷/복원/찾지 못함, 사유별)·이미 반영·결제 사건 있음·대상 아님·실패 수와 확정 중 T 전 취소 수를 남기고, 읽음은 나머지의 합입니다 | 로그 캡처 시험 | BR5.2, Q1 A, Q3 A |
| NFR7.92 | 건별 실패는 WARN에 예약 ID와 오류 분류를 남기고, 작업·단계 상태 FAILED와 EXIT_MESSAGE의 실패 예약 ID로 확인할 수 있습니다 | 통합 시험: BATCH_* 조회 | BR5.1, BR5.2 |
| NFR7.93 | 운영 절차에 관리자 지정 표(functional-spec 5절 6번과 정산 제외), 관리자 확인용 조회문, 실행 직후 확인(담당·순서), T 전 환불 충돌의 대조 조회문과 기준, 보류 환불이 미처리 수에 남는 이유를 적습니다 | 문서 확인, 조회문 실행 시험 | FD 리뷰, Q3 A |
