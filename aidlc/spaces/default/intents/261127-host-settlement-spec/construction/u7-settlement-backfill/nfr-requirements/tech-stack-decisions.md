# U7 기술 스택 결정: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

새 의존성은 없습니다.

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·프레임워크 | Java 17, Spring Boot 3.4.3, Spring Batch 5, Spring Data JPA(yeogi-batch) | 기존 서비스 |
| 실행 | `ApplicationReadyEvent`에서 `SettlementBackfillJob`을 한 번 실행. 켠 경우에만 빈이 생김. 실행마다 고유 파라미터 | BR1.1. 대안(HTTP API)은 인증·노출이 늘어 쓰지 않음 |
| 건별 처리 | Tasklet 하나 + 예약마다 `TransactionTemplate`(REQUIRES_NEW, READ COMMITTED), U6 `LockWaitScope`(3초) | U6과 같은 방식 |
| 결제 사건 있음의 계산 | 페이지 조회는 사건 조건 없이 ID를 읽고, 건별 확인에서 (PAYMENT, 결제 ID, PAYMENT_COMPLETED) 유무를 봅니다. 그래서 요약의 합계 식이 성립합니다 | BR1.2, FD 리뷰 1차(한 가지로 고정) |
| 사건 | U2 `SettlementEventRecorder` | 계약 C3 |
| 시각 | 주입한 `Clock`, T는 `Instant` | ADR-015 |
| 실행 기록 | Spring Batch 메타데이터(V2) | 새 표 없음 |
| U9 | 기존 Python 코드 두 곳 수정. Alembic 없음 | 사람 결정 Q2 A |
