# U4 기술 스택 결정: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `codekb/room-reservation-fork/technology-stack.md`, `construction/u4-reservation-integrity/functional-design/`(BR5, functional-spec 4절), `inception/domain-design/decisions.md`(ADR-009, ADR-015), U2 기록 라이브러리(C3)

새 의존성은 없습니다.

| 항목 | 결정 | 이유 | 검토한 대안 |
|---|---|---|---|
| 잠금 | MySQL InnoDB 행 잠금(배타 잠금 조회)과 조건부 UPDATE, Spring `@Transactional` | BR5. 재고·객실·예약·사건을 한 커밋으로 묶음 | Redisson 잠금 범위 확대, 낙관적 잠금 재시도(functional-spec 4절) |
| 잠금 대기 한도 | MySQL 세션 변수 `innodb_lock_wait_timeout = 3`. 예약 생성 트랜잭션에만 걸고, 끝나면 원래 값으로 되돌림(NFR8.4). 구체 방법은 NFR Design에서 정함 | MySQL은 질의별 대기 시간 힌트를 지원하지 않음(BR5.4) | `NOWAIT`: 짧은 경합에도 바로 실패해 정상 동시 요청이 거부됨 |
| 잠금 실패 변환 | Spring의 비관적 잠금 실패 예외(대기 초과 1205, 교착 1213)를 `LOCK_ACQUISITION_FAILED`(409 l0001)로 변환 | 기존 오류 응답 재사용, 500 방지 | 오류별 새 코드: 고객에게 같은 의미(다시 시도) |
| Redis 잠금 | 예약 생성에서 `DistributedLockExecutor` 사용을 없앰. 다른 사용처가 없으면 클래스를 지움. Redisson 의존성과 `RedissonConfig`(#14)는 그대로 | BR5.5. 쓰지 않는 잠금 코드가 남으면 다시 잘못 쓰일 수 있음 | 유지: 쓰이지 않는 코드 |
| 상태 전이·숙박 완료 판단 위치 | `yeogi-common`(customer·batch가 함께 씀) | U5(customer)·U6(batch)가 호출(BR4.4) | customer 안: batch에서 쓸 수 없음 |
| 사건 기록 | U2 `SettlementEventRecorder`(C3) | 계약 C3이 유일한 쓰기 입구 | - |
| 스키마 변경 | Flyway 다음 버전(V5), 열·외래 키 추가만. JPA 엔티티 매핑을 맞춰 `ddl-auto: validate`와 `verify.sh` 스키마 비교 통과 | ADR-009, U1·U3와 같은 방식 | - |
| 시각 | `java.time.Clock` 주입. 사건 occurredAt은 UTC, 숙박 완료 판단의 오늘은 Asia/Seoul | ADR-015, 이슈 #5 시각 기준 | - |
| 테스트 | JUnit 5, Spring Boot Test, MockMvc, 실제 MySQL 격리 스키마, `CountDownLatch`로 동시 출발 | 행 잠금은 실제 DB에서만 검증 가능 | 메모리 DB: InnoDB 잠금 동작이 다름 |
