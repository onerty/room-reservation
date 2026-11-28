# U4 인프라 명세: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-design/`(logical-components.md, performance-design.md, reliability-design.md), `construction/u4-reservation-integrity/functional-design/entities.md`·`functional-spec.md`, `inception/domain-design/components.md`(Reservation, Inventory 구성 요소: U4가 바꾸는 두 구성 요소이며, 배포 단위는 기존 customer·batch 앱 그대로)
>
> 새 서버·외부 서비스·환경 변수는 없습니다. 기존 MySQL `reservation` 표에 열 세 개가 생기고, 예약 생성이 Redis 잠금 대신 MySQL 행 잠금을 씁니다.

## Deployment

| Facet | Choice | Rationale |
|---|---|---|
| Compute model | 기존 Spring Boot 프로세스(customer 8083, batch). 새 프로세스 없음 | U4는 기존 예약 흐름을 고침 |
| Networking | 변화 없음 | API 경로 그대로 |
| Storage | MySQL `reservation`에 `accommodation_id`·`host_id`·`cancel_type` 열과 외래 키 두 개 추가(Flyway V5, 추가만) | entities.md, ADR-009 |
| 배포 순서 | 마이그레이션(V5) → 앱 | 새 엔티티 매핑이 `ddl-auto: validate`에서 새 열을 요구함 |
| 되돌리기 | 앱만 이전 버전으로 되돌려도 동작합니다. validate는 DB에 남은 추가 열을 문제 삼지 않습니다. V5 열은 지우지 않습니다(파괴적 변경 금지, `check-destructive.sh`) | ADR-009 |
| Environments | 로컬·검증·기준선 모두 같은 마이그레이션 | U1 체계 |
| IaC | 없음 | 운영 국면 범위 밖 |
| Resource sizing | 변화 없음 | 질의 수십 ms(performance-design 3절) |

## Infrastructure Services

| Service | Role | Configuration | Notes |
|---|---|---|---|
| MySQL 8.4(로컬)·8.0.41(검증) | database | 예약 생성 트랜잭션만 READ COMMITTED와 세션 `innodb_lock_wait_timeout=3`. 끝나면 `DEFAULT`로 복원. 서버 설정은 바꾸지 않음 | performance-design 1·2절 |
| Redis | cache | 예약 생성에서 쓰지 않음. 블랙리스트·인증 코드는 기존 그대로. Redisson 설정(`RedissonConfig`, #14)은 그대로 | BR5.5 |
| 아웃박스 `settlement_event` | shared schema | 예약 상태 변경 사건 행 추가(U2 표, 구조 변화 없음) | C1, C2 |

## Shared Infrastructure

| 공유 대상 | 공유하는 쪽 | U4의 영향 |
|---|---|---|
| `reservation`, `room`, `room_type_stock` 표 | customer(예약·결제), batch(만료·객실 생성), host(객실 등록) | 열 추가만. 다른 앱의 엔티티 매핑은 공통 모듈의 같은 엔티티라 함께 바뀜 |
| yeogi-common `reservation` 패키지 | customer, batch(U5·U6이 호출), host·admin(빈만 등록) | 의존은 `EntityManager`, U2 기록 기능, `Clock`뿐 |
| HikariCP 연결 풀(customer) | customer의 모든 흐름 | 예약 생성이 세션 변수를 바꿨다가 복원함. 복원에 실패한 연결은 풀에서 뺌(performance-design 1절) |
