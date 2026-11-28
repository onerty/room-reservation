## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-design/security-design.md > 3. 입력과 오류 응답 (잠금 실패 변환) | 잠금 실패를 Spring의 `PessimisticLockingFailureException`으로 잡는다고 했지만, 잠금 조회와 조건부 UPDATE는 `ReservationInventory`가 `EntityManager`로 직접 실행하고(logical-components.md), 이 클래스는 일반 `@Component`입니다. 그러면 Spring Data 리포지토리의 예외 변환이 적용되지 않아, 대기 초과(1205)와 교착(1213)이 `jakarta.persistence.PessimisticLockException`, `LockTimeoutException`, 또는 Hibernate의 `PersistenceException`으로 올라옵니다. 이 경우 `catch (PessimisticLockingFailureException)`이 잡지 못해 409 l0001 대신 500이 됩니다. 마지막 명시적 flush(`em.flush()`)도 같습니다. | 변환 대상을 실제로 올라오는 예외 종류로 정하세요. 예를 들어 `ReservationInventory`에 `@Repository`를 붙여 예외 변환을 켜거나, 서비스에서 JPA 예외(`PessimisticLockException`, `LockTimeoutException`)와 원인 체인의 SQLState 40001/MySQL 1205·1213까지 함께 변환한다고 적으세요. 통합 테스트에서 잠금 대기 초과와 교착 각각이 409가 되는지 확인하는 항목을 추가하세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-design/performance-design.md > 1. 잠금 대기 한도 (finally의 SET ... = DEFAULT) | 복원 문장이 메서드의 `finally`에서, 아직 열려 있는 트랜잭션 안에서 실행됩니다. `EntityManager` 네이티브 질의로 실행하면 Hibernate가 질의 전에 영속성 문맥을 flush하므로, 예외로 끝난 상황(교착 뒤, 반쯤 반영된 상태 등)에서 복원 문장이 다시 예외를 내어 원래 예외(404, 409)를 덮고 500이 될 수 있습니다. 또 복원이 실패하면 "로그만 남기고" 연결을 풀에 돌려보내므로, 연결이 끊기지 않은 실패에서는 3초 설정이 남은 연결이 다른 흐름(결제, 만료 등)에 재사용됩니다. 3번 항목의 "연결이 끊긴 경우는 풀이 연결을 버립니다"는 이 경우를 덮지 못합니다. | 설정과 복원을 flush를 일으키지 않는 방식(예: `Session.doWork` 또는 연결 직접 사용의 JDBC 문장)으로 하고, 복원 실패 시 원래 예외를 보존하면서 그 연결을 풀에서 폐기(evict)하거나 복원 실패를 오류로 취급한다고 정하세요. 복원 문장이 롤백된 트랜잭션에서도 동작하는지 통합 테스트 항목에 넣으세요(연결을 하나로 제한한 풀에서 다음 요청의 `@@session.innodb_lock_wait_timeout` 값을 확인). | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-design/logical-components.md > 1. 구성 요소 (`ReservationService.reserveRoom` 변경) | 순서가 기능 명세 2.1과 다릅니다. 여기서는 "잠금·배정·차감 → 예약 저장"인데, 객실 UPDATE가 `reservation_id = ?`를 쓰므로 예약이 먼저 저장되어야 하고(명세 2.1의 7번 저장, 8번 조건부 UPDATE), 기능 명세도 그 순서입니다. | 이 표의 순서를 명세 2.1(재고 잠금 → 객실 선택 → 사용자 → 예약 저장 → 조건부 차감·배정 → 사건 기록)에 맞추세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-design/security-design.md > 3. 입력과 오류 응답 (검사 시점 열) | reliability-design 1절은 `reserveRoom` 전체를 `@Transactional(isolation = READ_COMMITTED)`로 두는데, 이 표는 r0001·r0006을 "트랜잭션 전"이라고 적어 두 문서의 트랜잭션 경계가 다릅니다. 메서드 전체가 트랜잭션이면 객실 유형의 `accommodation`·`host` 읽기도 트랜잭션 안에서 일어나 `SET`이 첫 문장이라는 설명과도 어긋납니다. | 경계를 하나로 정하세요(메서드 전체, 또는 사전 검사와 트랜잭션 메서드 분리). 분리한다면 같은 클래스 내부 호출은 프록시를 거치지 않으니 별도 빈이나 `TransactionTemplate`을 쓴다고 적으세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u4-reservation-integrity/nfr-design/performance-design.md > 2. 잠금 범위 (재고 잠금 조회) | 재고 잠금 조회의 `IN (날짜들) ORDER BY date`가 PK `(date, room_type_id)` 순서로 잠기는지 보장하는 설명이 없습니다. 옵티마이저가 `room_type_id` 보조 인덱스를 고르면 잠금 순서가 날짜 순서와 달라질 수 있어 BR5.1의 "교착 없음" 근거가 약해집니다. | 날짜가 각각 단일 PK 조회가 되도록(날짜별 조회 또는 PK 범위) 하거나, 통합 테스트에서 잠금 순서를 확인한다고 적으세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| nfr-design/traceability.json (sensor) | 모든 NFR ID가 OK로 대응됨 | 요구사항 대응은 완전함. 위 두 Major는 대응 설명의 정확성 문제임 |
| 소스 대조 | `DistributedLockExecutor` 사용처는 `ReservationService`뿐(`yeogi-*/src` 전체 검색), `RedissonConfig`는 유지 | 제거는 안전함. `updatable=false`는 DDL에 영향 없어 스키마 비교에 안전함. yeogi-common의 `@Component`는 U2 `JdbcSettlementEventStore`와 같은 방식이고 4개 앱이 `com.onerty.yeogi`를 스캔하므로 로딩에 문제없음 |

### Summary

설계 방향(재고 행 잠금, 읽기 커밋, 조건부 UPDATE, DB 기반 잠금)은 타당하고 구현 가능합니다. 다만 잠금 실패의 409 변환이 실제 예외 종류와 맞지 않을 가능성과, `finally`의 세션 변수 복원이 flush로 실패하거나 오염된 연결을 남길 가능성(Major 2건)을 코드 생성 전에 명세에 반영해야 합니다. Major가 2건이라 READY이며, 이 두 건과 Minor 3건은 반영을 권장합니다.
