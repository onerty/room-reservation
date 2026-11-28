# U2 기술 스택 결정: 정산 아웃박스 (u2-settlement-outbox)

> 근거 문서: `codekb/room-reservation-fork/technology-stack.md`, `construction/u2-settlement-outbox/functional-design/`, `inception/contract-design/contract-summary.md`(C1, C3, 4절), `inception/domain-design/decisions.md`(ADR-003, ADR-009, ADR-015), U1이 만든 `yeogi-migration` 모듈과 `scripts/migration/`
>
> 새 의존성은 추가하지 않습니다. 기존 Spring Boot 3.4.3 관리 버전 안에서 고릅니다.

| 항목 | 결정 | 이유 | 검토한 대안 |
|---|---|---|---|
| 언어·런타임 | Java 17, Spring Boot 3.4.3 | 기존 서비스와 같음(requirements C2) | - |
| 위치 | `yeogi-common` 모듈, 패키지 `com.onerty.yeogi.common.settlement.outbox` | U2 구현 메모(yeogi-common). 네 업무 앱(customer, admin, host, batch)이 모두 `scanBasePackages = com.onerty.yeogi`로 스캔하므로 빈 등록이 따로 필요 없음. `yeogi-migration` 등 이 패키지를 스캔하지 않거나 DataSource가 없는 실행 맥락에서의 빈 등록 조건은 NFR Design(논리 구성)에서 정함 | 새 Gradle 모듈: 모듈 하나 늘어 빌드 구성만 커짐 |
| DB 접근 | Spring JDBC `NamedParameterJdbcTemplate`(spring-boot-starter-data-jpa에 이미 포함) | ① 추가만 하는 표라 JPA 엔티티의 변경 감지·수정 경로가 필요 없고, 수정 경로가 없다는 것을 코드로 드러냄(NFR7.3). ② JPA 엔티티를 두면 `verify.sh`의 Hibernate 기준 스키마 비교에 CHECK 제약·JSON 타입 차이가 생김. JDBC로 두고 이 표를 `scripts/migration/migration-only-tables.txt`에 올리는 것이 U1이 마련한 방식. ③ `JpaTransactionManager`는 같은 트랜잭션의 JDBC 연결을 공유하므로 JPA로 상태를 바꾼 호출한 쪽 트랜잭션에 그대로 참여함 | JPA 엔티티 + 리포지토리: 위 ①② 문제. jOOQ·QueryDSL SQL: 새 의존성 |
| 트랜잭션 참여 | `@Transactional(propagation = MANDATORY)` | 계약 C3 그대로. 트랜잭션이 없으면 Spring이 `IllegalTransactionStateException`을 냄 | `TransactionSynchronizationManager` 직접 확인: 같은 효과지만 선언적 방식이 읽기 쉬움 |
| 본문 직렬화 | Jackson `ObjectMapper`(Spring Boot 관리). 라이브러리 전용 설정 사본을 만들어 `WRITE_DATES_AS_TIMESTAMPS` 끔, `JavaTimeModule` 사용 | BR3.2(ISO 8601 UTC Z). 앱 전역 ObjectMapper 설정이 바뀌어도 사건 형식이 흔들리지 않게 사본을 씀 | 앱 전역 ObjectMapper 그대로 사용: 앱마다 설정이 달라질 위험 |
| 사건 ID | `java.util.UUID.randomUUID()` | 버전 4, `SecureRandom` 기반(NFR7.7) | 시간 기반 UUID(v1·v7): 정렬성은 필요 없음(순번이 따로 있음) |
| 시각 | 인자 `Instant`, `truncatedTo(ChronoUnit.MICROS)` 후 `UTC LocalDateTime`으로 바인딩 | ADR-015, BR2.3. U1이 앱 DB 세션을 UTC로 고정함(`connectionTimeZone=UTC` 등). 바인딩 값을 UTC로 명시해 JVM 시간대와 무관하게 함 | `Timestamp.from(Instant)`: 드라이버 시간대 설정에 따라 해석이 달라질 수 있음 |
| 마이그레이션 | U1의 Flyway 모듈(`yeogi-migration`)에 다음 버전 SQL 파일 추가 | ADR-009, 계약 4절("아웃박스 표 변경은 U1의 마이그레이션 파일로만") | Hibernate `ddl-auto`: U1에서 폐지함 |
| 테스트 | JUnit 5, Spring Boot Test, 실제 MySQL(U1 검증 격리 스키마) | 트랜잭션·순번·시간대 동작은 실제 DB로만 확인됨. 기존 `yeogi-common` 테스트 방식(`UtcStorageTest`, `testKst`)을 따름 | H2·Testcontainers: H2는 MySQL JSON·CHECK·자동 증가 동작이 다름, Testcontainers는 새 의존성·Docker 필요 |
| MySQL 버전 | 8.4(로컬·CI), 8.0.41에서도 동작 | CHECK 제약은 8.0.16 이상 필요. U1이 두 버전을 검증함 | - |

## 다음 단계로 넘기는 것

- 구성 요소 나누기(검증기, 직렬화, 저장소, 공개 인터페이스)와 예외 타입: NFR Design(논리 구성)
- 권한 목록, `verify.sh`·CI 반영: Infrastructure Design(CI/CD)
