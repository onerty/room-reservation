# U5 기술 스택 결정: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR1, FR2, FR4, FR6, FR7, NFR2, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3, C6, 5절), U4 NFR(같은 예약 행 잠금·사건 규칙)

U4와 같은 스택을 씁니다. 새 의존성은 없습니다.

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·프레임워크 | Java 17, Spring Boot 3.4.3, Spring Data JPA | 기존 서비스 |
| 트랜잭션 | 결제·취소 서비스 메서드에 `@Transactional`(READ COMMITTED, U4 예약 생성과 같음). 금액 불일치는 예외 없이 결과를 돌려 커밋 | FR1, BR1.6. 대안(REQUIRES_NEW로 시도 저장)은 예약 행 잠금 아래에서 자기 교착이 나므로 쓰지 않음 |
| 잠금 | 예약 행 `SELECT … FOR UPDATE`(대기 3초) + 기존 `@Version` | BR1.2, ADR-010. 대안(낙관적 잠금만)은 동시 결제 둘 중 하나가 커밋 시점에야 실패해 재고·사건 롤백이 늦어지므로 쓰지 않음 |
| 스키마 변경 | Flyway V7(SQL) + 마이그레이션 실행기의 적용 뒤 확인(Java, 남은 PENDING 수 로그) | ADR-009, BR4.2. 대안(Java 마이그레이션 전체)은 SQL 검사(`check-destructive.sh`)를 거치지 않으므로 쓰지 않음 |
| 사건 | U2 `SettlementEventRecorder`(호출 쪽 트랜잭션 필수), U4 `ReservationLifecycle` | 계약 C2·C3 |
| 시각 | 주입한 `Clock`(UTC), 마이크로초로 자름 | ADR-015, BR3.1 |
| 인증 | U3 고객 토큰 필터에 `/api/payment`(POST·DELETE)를 더하고 `SecurityConfig`에서 인증을 요구합니다. 컨트롤러는 인증 주체의 회원 ID를 씁니다 | C6, #63(예약 API)과 같은 방식. 지금 필터는 `/api/users`·`/api/reservation`에만 걸림 |
