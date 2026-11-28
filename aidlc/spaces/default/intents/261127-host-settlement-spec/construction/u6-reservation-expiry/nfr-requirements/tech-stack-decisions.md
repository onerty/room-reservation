# U6 기술 스택 결정: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

기존 batch 스택을 씁니다. 새 의존성은 없습니다.

| 영역 | 선택 | 근거 |
|---|---|---|
| 언어·프레임워크 | Java 17, Spring Boot 3.4.3, Spring Batch 5, Spring Data JPA(yeogi-batch) | 기존 서비스 |
| 주기 실행 | 기동 러너가 끝난 뒤(`ApplicationReadyEvent`) `TaskScheduler.scheduleWithFixedDelay`(고정 지연, 첫 실행 즉시)로 기존 `ReservationExpireJob`을 실행합니다. `@Scheduled`는 기동 러너와 동시에 돌 수 있어 쓰지 않습니다(NFR 설계 리뷰 1차 F-1). 설정 속성으로 켜고 끄며 주기를 바꿉니다(기본 5분, 시험은 짧게). 실행마다 고유한 작업 파라미터(실행 시각)를 줘 매번 새 작업 실행이 생깁니다. 기동 시 `CommandLineRunner`는 없앱니다 | FR9.1, ADR-010. 대안(외부 cron)은 배포 구성이 늘고 지금 배치 앱이 계속 떠 있으므로 쓰지 않음 |
| 건별 처리 | Tasklet 단계 하나에서 ID를 키셋으로 읽고, 건마다 `TransactionTemplate`(READ COMMITTED)으로 처리합니다. 건 하나를 만료하는 구성 요소는 yeogi-common에 둬 배치와 끝단 간 생산자(yeogi-customer 시험)가 같이 씁니다(U4 `ReservationLifecycle`과 같은 위치) | ADR-010(chunk 트랜잭션 거절), BR1.2, BR2.1. 대안(chunk + skip 정책)은 chunk 재시도·스킵 동작이 건별 경계와 어긋나므로 쓰지 않음 |
| 잠금 | 예약 행 `SELECT … FOR UPDATE`(대기 3초) + 기존 `@Version` | BR2.1, U5와 같은 순서 |
| 상태 전이·재고 | U4 `ReservationLifecycle.expireUnpaid`·`ReservationInventory` | FD 경계 |
| 사건 | U2 `SettlementEventRecorder` | 계약 C2·C3 |
| 시각 | 주입한 `Clock`(batch `ClockConfig`, UTC). 질의·엔티티에는 JVM 시간대 `LocalDateTime`으로 넘김 | ADR-015, U5 결정 |
| 실행 기록 | Spring Batch 메타데이터(V2) | FR9.3, 새 표 없음 |
| 스키마 | 변경 없음(Flyway V8 없음) | entities.md |

NFR5.6: 만료 배치에는 삭제 경로가 없습니다. 예약·결제·사건 행을 지우지 않고, 스키마를 바꾸지 않습니다(검증: 코드 검색, `check-destructive.sh`).
