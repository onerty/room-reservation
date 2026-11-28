## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/logical-components.md > ReservationExpireScheduler(첫 실행 0초), ReservationExpireJobRunner(지움) / reliability-design.md > 5절 기준선 | (F-1) 기동 직후 동시 Job 생성 문제를 다루지 않습니다. 지금은 `RoomGenerationJobRunner`(ApplicationRunner)와 `ReservationExpireJobRunner`(CommandLineRunner)가 같은 메인 스레드에서 차례로 Job을 띄웁니다. 설계대로 `ReservationExpireJobRunner`를 지우고 스케줄러 첫 실행을 0초로 두면, 컨텍스트 갱신 직후 스케줄러 스레드와 `RoomGenerationJobRunner`가 거의 동시에 `JobLauncher.run`을 부릅니다. Spring Batch의 Job 실행 생성은 기본 SERIALIZABLE 격리(`spring.batch.jdbc.isolation-level-for-create`)라, MySQL InnoDB에서 두 Job이 같은 인스턴스 표 틈에 동시에 INSERT하면 교착이 날 수 있는 것으로 알려져 있습니다(이 저장소에서 확인한 것은 아님). 교착이 나면 `RoomGenerationJobRunner`는 예외로 앱이 내려가거나 BA2가 FAIL이 되고, 만료 Job 쪽은 `launch_failed`만 남긴 채 5분 뒤에야 다시 돕니다. 그러면 `run-batch.sh`의 120초 대기 안에 `ReservationExpireJob]] completed`가 나오지 않아 BA1이 FAIL이 되어 NFR8.20(회귀 0건)을 깰 수 있습니다. 설계는 BA1 로그 문자열이 맞는다는 것만 확인하고 이 경쟁은 보지 않았습니다. | 기동 시 첫 실행이 다른 Job 시작과 겹치지 않는 방법을 정합니다. 예: 첫 실행은 기존 러너와 같은 스레드에서 차례로 돌리고 스케줄러의 initial-delay는 주기와 같게 둡니다. 또는 Job 생성 격리를 READ_COMMITTED로 낮추는 설정을 쓰고 이유를 기록합니다. 어느 쪽이든 기동 실패 시 첫 실행이 5분 밀리지 않게(짧은 재시도 또는 `launch_failed` 뒤 재시도) 정하고, 기준선 키트 `run-batch.sh`를 여러 번 반복해 BA1·BA2 PASS를 확인하는 것을 검증 방법에 적습니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/logical-components.md > ReservationExpireJobRunner(지움), ReservationExpireScheduler, ReservationExpiryProperties.enabled | (F-2) 기존 배치 `@SpringBootTest`에 미치는 영향이 빠져 있습니다. `yeogi-batch/src/test/.../room/RoomGenerationJobTest`가 `@MockitoBean ReservationExpireJobRunner`를 쓰므로, 러너를 지우면 이 테스트가 컴파일되지 않습니다. 또 `application.yaml`에 `enabled` 기본값이 true이고 첫 실행이 0초라서, 배치의 모든 `@SpringBootTest`(새로 만들 실패 주입·경합·성능·키셋 시험 포함)가 컨텍스트가 뜨자마자 검증용 스키마에서 실제 만료 Job을 돌립니다. 시험이 만든 예약이 시험 의도와 다르게 만료되어 결과가 불안정해집니다. 설계는 `enabled` 속성이 있다고만 하고, 어떤 시험이 끄고 어떤 시험이 켜는지 정하지 않았습니다. NFR8.21 시험(주기를 짧게)만 스케줄러가 켜진 상태여야 합니다. | 시험에서 스케줄러를 기본으로 끄는 방법을 정합니다(예: `yeogi-batch/src/test/resources`의 설정 또는 시험 공통 속성으로 `yeogi.batch.reservation-expiry.enabled=false`). 켜야 하는 NFR8.21 시험만 켭니다. `RoomGenerationJobTest`에서 지운 러너의 `@MockitoBean`을 빼는 것을 구현 변경 목록에 넣습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/logical-components.md > ReservationExpireJobConfig 다시 씀 | (F-3) 질문 1의 답은 "가능"입니다. `ResourcelessTransactionManager`는 리소스에 묶이지 않아, 태스크릿 단계의 바깥 트랜잭션과 상관없이 `expireOne`의 `TransactionTemplate`(JPA, REQUIRES_NEW, READ COMMITTED)이 건마다 새 트랜잭션과 새 EntityManager를 엽니다. Spring Batch 5의 Job 저장소 갱신은 저장소 자신의 트랜잭션을 쓰므로 서로 섞이지 않습니다. 그런데 이 관리자를 `@Bean`으로 만들면 Boot의 `JpaTransactionManager`가 물러나 `ReservationLifecycle`의 MANDATORY와 `expireOne`이 리소스 없는 관리자를 쓰게 됩니다. 설계 문구는 이 점을 말하지 않아 구현자가 빈으로 만들 여지가 있습니다. | "단계를 만들 때 `new ResourcelessTransactionManager()`를 직접 넘기고, 빈으로 등록하지 않는다. `expireOne`은 JPA 트랜잭션 관리자를 주입받는다"를 reliability-design 1절에 한 줄 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/scalability-design.md > 3절 키셋 조회 | (F-4) 질문 2의 답은 "논리는 맞음"입니다. `(k > lastK) OR (k = lastK AND id > lastId)`와 `ORDER BY k, id`는 같은 키가 겹쳐도 건너뜀·중복이 없고, 건너뛴 건과 실패한 건도 위치가 앞으로 가므로 막히지 않습니다. 다만 네이티브 SQL의 `k` 값(Hibernate가 `Timestamp`나 `LocalDateTime`으로 돌려줌)을 어떤 타입으로 읽고 다시 묶는지 정하지 않았습니다. 읽을 때와 묶을 때 타입이나 시간대 처리가 다르면 위치가 어긋나 같은 행을 반복해 읽습니다(`max-per-run`에서만 멈춤). 시험 계획도 같은 키 경계와 생성 시각 NULL 혼합을 다루지 않습니다. | 읽기와 묶기에 같은 타입을 쓰도록 적고, 시험에 (a) 페이지 경계에 `COALESCE` 값이 같은 두 건, (b) `created_at` NULL인 건(수정 시각 대체)이 섞인 경우, (c) KST·UTC JVM 시간대에서의 결과를 넣습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/scalability-design.md > 1절·2절 | (F-5) NFR3.19(만료 실행 둘이 같은 예약에 겹쳐도 한 번만 만료, 사건 각 1건, 재고 숙박일마다 1) 검증이 시험 계획에 없습니다. 2절은 결제와의 경합만 다룹니다. 또 질문 3(JPQL 잠금이 예약 행만 잡는지)의 근거는 U5 `findForUpdate`와 같은 JPQL이라는 점(조인 가져오기 없음, 즉시 로딩 연관은 별도 SELECT)뿐이고, `ReservationExpiry`에서 그것을 직접 확인하는 시험은 없습니다. | 같은 예약에 `expireOne`을 두 스레드로 동시에 부르는 시험(결과 EXPIRED 1건·NOT_PENDING 1건, 사건 2건, 재고 +1)을 추가합니다. 잠금 범위는 예약 잠금 중 회원·객실 유형 행을 다른 트랜잭션이 갱신할 수 있는지 시험 한 건으로 확인합니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u6-reservation-expiry/nfr-design/traceability.json > upstream_ids | (F-6) 설계 문서가 근거로 쓰는 NFR7.69, NFR7.70, NFR7.71(observability-design 표)과 NFR5.6(security-design 4절)이 `upstream_ids`와 `coverage`에 없습니다. | 네 ID를 추가하고 각각 observability-design, security-design 절로 연결합니다. | New |

### 질문별 확인 결과

- 질문 3(JPQL 잠금 범위): `Reservation`의 `roomType`·`user`는 즉시 로딩 `@ManyToOne`, `payment`는 즉시 로딩 `@OneToOne(mappedBy)`이지만, JPQL `SELECT r FROM Reservation r WHERE r.id = :id`은 조인 없이 예약 표에만 `FOR UPDATE`를 걸고 연관은 별도 SELECT로 읽습니다. U5 `ReservationRepository.findForUpdate`가 같은 형태이고 U5에서 이미 쓰입니다. 문제 없다고 봅니다(F-5의 시험 한 건으로 확인).
- 질문 6(e2e 순번): `SettlementE2eProducerTest`는 R1~R3 생성, R4·R5 결제, R1 사건 순으로 가고 Python 단정은 `rolledBackSequence`·`lateSequence`·`lastSequence` 같은 상대 값입니다. R6의 사건 3건이 R4·R5 뒤, R1 사건 앞에 오는 것과 충돌하는 단정이 없습니다. `history == 3`은 `fixture["reservations"]`(R1~R3)만 세므로 R6을 이 목록에 넣지 않으면 그대로입니다. `run-e2e.sh`의 최소 건수 8은 9로 올려야 하고 설계가 이를 적었습니다.
- 질문 7(`ReservationExpiry`를 yeogi-common에 둠): `ReservationLifecycle`·`ReservationInventory`·`LockFailures`와 같은 자리이고 batch는 common만 의존하므로 순환이 없습니다. 끝단 간 생산자와 customer 시험이 같은 구성 요소를 부를 수 있는 이점이 있습니다. customer 앱에도 사용하지 않는 빈이 생기지만 무해합니다. 타당합니다.
- 질문 4(BA1): 기동 로그 `ReservationExpireJob]] completed`와 `BATCH_JOB_EXECUTION` 상태는 스케줄러 첫 실행이 만들고, `run-scenarios.sh`는 `created_at`·`updated_at`을 함께 20분 당기므로 새 기준에서도 만료됩니다. 남는 위험은 F-1입니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (단계 정의에 검증 도구 없음) | 실행 안 함 | 설계 문서를 NFR 요구사항, 기능 설계, ADR-010·ADR-015, 계약 C2·C3, 실제 코드(`yeogi-batch`, `yeogi-common` reservation, `PaymentService`, `SettlementE2eProducerTest`, `test_skeleton.py`, `run-e2e.sh`, `run-batch.sh`)와 대조했습니다. |

### Summary

설계는 승인된 요구사항·기능 설계·계약과 일관되고, 건별 REQUIRES_NEW, 잠금 순서, 키셋 논리, 끝단 간 순번 모두 실제 코드와 맞아 구현 가능합니다. Major 2건(기동 직후 동시 Job 생성 경쟁과 BA1, 기존 배치 `@SpringBootTest`의 컴파일 오류·스케줄러 간섭)은 Major 2건 이하라 READY로 판정하지만, Code Generation 전에 F-1과 F-2를 설계에 반영하길 권합니다.
