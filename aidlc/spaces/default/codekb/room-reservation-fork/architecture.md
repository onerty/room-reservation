# 아키텍처

## Architecture Analysis

### System Overview

Gradle 멀티모듈 Spring Boot 3.4.3(Java 17) 프로젝트다. 공유 라이브러리 `yeogi-common`(JPA 엔티티, 예외/응답 포맷, AOP)을 네 개의 독립 실행 앱이 의존한다.

| 앱 | 포트 | 역할 |
|---|---|---|
| `yeogi-customer` | 8083 | 고객 API (검색, 예약, 결제, 결제취소, 회원/인증) |
| `yeogi-host` | 8084 | 호스트 API (숙소 등록) |
| `yeogi-admin` | 8082 | 관리자 API (약관) |
| `yeogi-batch` | 8085 | Spring Batch (예약 만료, 객실/재고 생성) |
| `yeogi-common` | 8081 | 라이브러리지만 `@SpringBootApplication`과 `application.yaml`을 가진 실행 가능 앱 형태 |

모든 앱은 하나의 MySQL 스키마를 공유하고(`DB_URL` 환경변수), 스키마는 각 앱의 Hibernate `ddl-auto: update`로 생성·변경된다. `yeogi-customer`는 Redis(토큰 블랙리스트, SMS 코드)와 Redisson(분산락)을 추가로 사용한다.

### Architectural Style

**모듈러 모놀리스 + 공유 데이터베이스(Shared Database)** 형태다.
- 근거: 앱별로 배포 단위는 분리(각 모듈 `@SpringBootApplication(scanBasePackages = "com.onerty.yeogi")`)되어 있지만, 도메인 모델(`yeogi-common/.../room/*`, `user/*`)과 DB 스키마를 공유한다.
- 앱 사이의 HTTP/메시지 통신은 없다. 통합 지점은 오직 DB 테이블이다.
- 각 앱 내부는 Controller → Service → Spring Data Repository의 계층형 구조다. 레포지토리 인터페이스는 앱마다 중복 정의된다(예: `RoomTypeStockRepository`가 customer/host/batch에 각각 존재).

### Component Relationships

```mermaid
flowchart LR
    subgraph Apps["실행 앱"]
        CUS["yeogi-customer :8083"]
        HOST["yeogi-host :8084"]
        ADM["yeogi-admin :8082"]
        BAT["yeogi-batch :8085"]
    end
    COMMON["yeogi-common - 엔티티, 예외, AOP"]
    DB[("MySQL 공유 스키마")]
    REDIS[("Redis")]

    CUS --> COMMON
    HOST --> COMMON
    ADM --> COMMON
    BAT --> COMMON
    CUS --> DB
    HOST --> DB
    ADM --> DB
    BAT --> DB
    CUS --> REDIS
```

텍스트 대안: customer/host/admin/batch 네 앱이 모두 `yeogi-common`을 컴파일 의존으로 가지며 같은 MySQL 스키마에 직접 접근한다. Redis는 customer만 사용한다. 앱 간 직접 호출은 없다.

### 도메인 모델 (정산 관련 엔티티)

```mermaid
flowchart TD
    HOSTE["Host - host_id 수동 할당, businessName, businessContact"]
    ACC["Accommodation - name, location"]
    RT["RoomType - name, capacity, pricePerNight int"]
    AR["ActualRoom - roomNumber, floor"]
    ROOM["Room - 날짜별 판매 단위, id UUID, date, status"]
    STOCK["RoomTypeStock - roomTypeId+date, stock int"]
    RES["Reservation - checkIn, checkOut, guestCount, totalPrice int, status, version, createdAt, updatedAt"]
    PAY["Payment - amount int, status, paidAt"]
    PC["PaymentCancel - canceledAt, reason, refundAmount int (미사용)"]
    USR["User - users 테이블"]

    HOSTE -->|"1:N host_id"| ACC
    ACC -->|"1:N accommodation_id"| RT
    RT -->|"1:N room_type_id"| AR
    RT -->|"1:N room_type_id"| ROOM
    RT -->|"1:N roomTypeId"| STOCK
    USR -->|"1:N user_id"| RES
    RT -->|"1:N room_type_id"| RES
    RES -->|"1:N reservation_id, 취소 시 해제"| ROOM
    RES -->|"1:1 reservation_id"| PAY
    PAY -->|"1:N payment_id"| PC
```

텍스트 대안: Host 1:N Accommodation 1:N RoomType. RoomType은 ActualRoom(물리 객실), Room(날짜별 판매 단위), RoomTypeStock(날짜별 재고 수), Reservation을 가진다. Reservation은 User에 속하고, 점유한 날짜별 Room들과 1:1 Payment를 가진다. Payment 1:N PaymentCancel 관계는 매핑만 있고 코드에서 생성되지 않는다. `Host`는 `User`와 연결되지 않는다.

### Data Flow

1. 호스트가 숙소를 등록하면(`yeogi-host`) `Accommodation`, `RoomType`, `ActualRoom`이 저장되고 오늘~다음 달 말 날짜별 `Room`(실객실 수만큼)과 `RoomTypeStock`이 생성된다.
2. 배치(`RoomGenerationJob2`)가 다음 달분 `Room`·`RoomTypeStock`을 생성한다.
3. 고객 검색은 `RoomTypeStock.stock > 0`과 숙박일수 일치 조건으로 숙소/객실타입을 조회한다.
4. 고객 예약은 날짜별 `AVAILABLE` Room 하나씩을 `RESERVED`로 바꾸고 재고를 1씩 차감, `Reservation(PENDING, totalPrice)`를 저장한다.
5. 결제는 금액 일치 시 `Reservation`을 `RESERVED`로, `Payment(COMPLETED, paidAt)`를 저장한다.
6. 결제취소는 `Payment`·`Reservation`을 `CANCELED`로, 재고/Room을 복구한다(영속 보장 미흡).
7. 배치(`ReservationExpireJob`)는 15분 넘은 `PENDING` 예약을 `CANCELED`로, 재고/Room을 복구한다.

정산 기능은 5·6·7의 결과(`payment`, `reservation`, `payment_cancel` 테이블)와 1의 연결(`host` → `accommodation` → `room_type`)을 읽어야 한다.

### Key Design Decisions

| 결정 | 관찰 | 함의 |
|---|---|---|
| 공유 엔티티 모듈 | 모든 앱이 `yeogi-common` 엔티티 사용 | 엔티티 변경이 전 앱에 파급. 신규 Python 정산 서비스는 이 JPA 모델을 공유할 수 없어 DB 스키마나 별도 계약에 의존하게 된다 |
| 날짜별 Room 행 사전 생성 | `Room` = (roomType, date) 단위, UUID PK | 예약은 날짜 수만큼 Room 행을 점유. 객실 수 × 일수만큼 행 증가 |
| 재고 이중 관리 | `Room.status`와 `RoomTypeStock.stock`을 동시에 갱신 | 두 값이 어긋날 위험. 검색은 stock, 예약은 Room 기준 |
| 낙관적 락(예약) | `Reservation.@Version` | 결제 ↔ 배치 만료 경합 시 한쪽 실패 |
| 분산락(Room) | Redisson `lock:room:{roomId}`, wait 3s / lease 10s | 락 범위 밖 조회·락 해제 후 flush로 보호 범위 불완전 |
| 트랜잭션 경계 없음 | 서비스 계층 `@Transactional` 0건 | Repository 호출마다 개별 트랜잭션. 다단계 상태 변경의 원자성 없음 |
| 스키마 자동 생성 | `ddl-auto: update`, 마이그레이션 도구 없음 | 정산 스키마 추가·기존 테이블 변경 시 이력 관리 수단 없음 |
| 인증 미적용 | `/api/**` `permitAll`, host/admin 앱은 보안 설정 자체 없음 | 호스트 정산 조회 API를 추가하려면 호스트 인증부터 필요 |

### Improvement Opportunities

정산을 위해 기존 아키텍처에서 보완이 필요할 수 있는 후보(관찰 기반, 결정 아님):
- 결제/취소 서비스의 트랜잭션 경계 확립과 `PaymentCancel` 기록
- 예약·결제 상태 변경 이력(또는 이벤트) 보존 수단
- 앱 간 통합 수단: 현재는 공유 DB뿐이며 이벤트/메시지 발행이 없다. Python 정산 서비스의 연동 방식(공유 DB 읽기, API, 이벤트 등)은 미정이며, 어떤 방식이든 현재 코드에는 그 출력 지점이 없다.
- 스키마 마이그레이션 도구 도입 여부
- 호스트 인증·인가

## Interaction Diagrams

### 1. 예약 생성 (`POST /api/reservation`)

```mermaid
sequenceDiagram
    participant C as 고객
    participant RC as ReservationController
    participant RS as ReservationService
    participant DB as MySQL
    participant L as Redisson
    C->>RC: POST /api/reservation userId, roomTypeId, checkIn, checkOut, guestCount
    RC->>RS: reserveRoom(req)
    RS->>DB: RoomType 조회
    loop 숙박 날짜마다
        RS->>DB: findFirstByRoomTypeAndDateAndStatus AVAILABLE
    end
    loop 선택된 Room마다 id 정렬
        RS->>L: tryLock lock:room:id wait 3s lease 10s
        RS->>RS: room.status 확인 후 RESERVED 설정 - 메모리
        RS->>DB: RoomTypeStock 조회 후 stock - 1 - 메모리
        RS->>L: unlock
    end
    RS->>RS: totalPrice = 박수 x pricePerNight
    RS->>DB: User 조회
    RS->>DB: save Reservation PENDING, cascade Room
    RS-->>C: reservationId, totalPrice, status PENDING
```

텍스트 대안: 컨트롤러가 바디의 `userId`를 그대로 사용한다. 서비스는 락 밖에서 날짜별 가용 Room을 조회한 뒤 Room마다 Redisson 락을 잡고 메모리 상에서 Room 상태와 재고를 변경하고 락을 푼다. 마지막에 `Reservation(PENDING)`을 저장할 때 변경이 flush된다(OSIV 영속성 컨텍스트 기준, 트랜잭션 없음). 따라서 실제 DB 반영은 락 해제 이후이다. 재고 음수 검사는 없다.

### 2. 결제 (`POST /api/payment`)

```mermaid
sequenceDiagram
    participant C as 고객
    participant PC as PaymentController
    participant PS as PaymentService
    participant DB as MySQL
    C->>PC: POST /api/payment reservationId, amount
    PC->>PS: pay(req)
    PS->>DB: Reservation 조회
    alt status != PENDING
        PS-->>C: RESERVATION_ALREADY_PAID 409
    else amount != totalPrice
        PS->>DB: save Payment FAILED, paidAt=now
        PS-->>C: RESERVATION_AMOUNT_MISMATCH 400
    else 정상
        PS->>DB: save Reservation RESERVED - version 검사, 트랜잭션 1
        alt 낙관적 락 실패
            PS-->>C: CONCURRENT_RESERVATION_CONFLICT 409
        end
        PS->>DB: save Payment COMPLETED, paidAt=now - 트랜잭션 2
        PS-->>C: paymentId, amount, paidAt, reservationId
    end
```

텍스트 대안: 예약 상태 변경과 결제 저장이 서로 다른 트랜잭션이다. 두 번째 저장이 실패하면 예약은 `RESERVED`인데 결제 행이 없는 상태가 남는다. 외부 결제대행(PG) 호출은 없다. 금액 불일치 시 FAILED 결제 행이 같은 예약에 1:1 관계로 저장된다.

### 3. 결제 취소 / 환불 (`DELETE /api/payment`)

```mermaid
sequenceDiagram
    participant C as 고객
    participant PC as PaymentController
    participant PS as PaymentService
    participant DB as MySQL
    C->>PC: DELETE /api/payment reservationId
    PC->>PS: cancelPayment(req)
    PS->>DB: Reservation 조회
    alt status != RESERVED
        PS-->>C: RESERVATION_NOT_PAYABLE 400
    else payment 없음 또는 != COMPLETED
        PS-->>C: PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED 400
    else 정상
        PS->>PS: payment.status = CANCELED - 메모리
        PS->>PS: reservation.status = CANCELED - 메모리
        loop checkIn 부터 checkOut 전날까지
            PS->>DB: RoomTypeStock 조회 후 stock + 1 - 메모리
        end
        PS->>PS: rooms status AVAILABLE, reservation 연결 해제 - 메모리
        Note over PS,DB: save 호출과 쓰기 트랜잭션 없음, PaymentCancel 미생성
        PS-->>C: reservationId
    end
```

텍스트 대안: 취소 흐름은 엔티티 필드만 바꾸고 어떤 `save`도, 쓰기 트랜잭션도 열지 않는다. OSIV로 영속성 컨텍스트가 열려 있더라도 커밋되는 쓰기 트랜잭션이 없으므로 변경이 DB에 반영되지 않을 가능성이 높다(실행 검증 필요). 환불 금액·취소 시각·사유를 담는 `PaymentCancel`은 만들어지지 않는다. 요청자 본인 확인, 취소 기한 검사가 없다.

### 4. 미결제 예약 배치 만료 (`ReservationExpireJob`)

```mermaid
sequenceDiagram
    participant APP as YeogiBatchApplication 기동
    participant RUN as ReservationExpireJobRunner
    participant RD as expiredReservationReader
    participant PR as expiredReservationProcessor
    participant WR as expiredReservationWriter
    participant DB as MySQL
    Note over RD,DB: Reader 빈 생성 시점에 1회 조회
    RD->>DB: findExpiredWithRooms PENDING, updatedAt before now minus 15m, fetch rooms
    APP->>RUN: CommandLineRunner.run
    RUN->>RD: Job 시작 chunk 100
    loop 예약마다
        RD-->>PR: Reservation
        PR->>PR: status = CANCELED, rooms AVAILABLE, 연결 해제
        PR-->>WR: Reservation
    end
    loop chunk 내 예약마다
        WR->>DB: 날짜별 RoomTypeStock 조회 후 stock + 1
        WR->>DB: save Reservation - version 검사
        Note over WR: 예외는 log.error 후 계속 진행
    end
```

텍스트 대안: 배치 앱이 기동될 때 Runner가 Job을 1회 실행한다(스케줄러 없음). Reader는 `@StepScope`가 아닌 싱글턴 빈이라 컨텍스트 초기화 시각 기준으로 대상을 미리 읽는다. 기준 시각은 `createdAt`이 아니라 `updatedAt`이다. Writer는 chunk 트랜잭션 안에서 재고를 복구하고 예약을 저장하며, 예외(예: 같은 예약을 결제가 먼저 갱신해 발생하는 낙관적 락 충돌)를 잡아 로그만 남긴다. 연결된 `Payment`(예: FAILED 행)는 건드리지 않는다. 만료 취소는 고객 취소와 동일하게 `CANCELED`로 기록되어 구분되지 않는다.

### 5. 결제와 배치 만료의 경합

```mermaid
sequenceDiagram
    participant PS as PaymentService
    participant DB as MySQL
    participant WR as ExpireWriter
    PS->>DB: Reservation 조회 version=0, PENDING
    WR->>DB: 같은 Reservation을 Reader가 이미 version=0으로 보유
    PS->>DB: save RESERVED, version 0 to 1
    WR->>DB: save CANCELED, version=0 기대
    DB-->>WR: 낙관적 락 실패, 예외를 로그로 삼킴
    Note over WR,DB: 같은 chunk에서 재고 + 1이 먼저 수행되어 있어 롤백 여부 검증 필요
```

텍스트 대안: 15분 경계 근처에서 결제와 만료가 동시에 같은 예약을 갱신하면 `@Version` 덕분에 한쪽만 성공한다. 결제가 이기면 배치 저장이 실패하지만 같은 chunk에서 재고 증가가 이미 실행되었다. 리포지토리 예외가 참여 트랜잭션을 rollback-only로 표시하므로 chunk 전체가 롤백될 가능성이 크지만(그 경우 같은 chunk의 다른 만료도 롤백), 실제 동작은 테스트로 확인되지 않았다.
