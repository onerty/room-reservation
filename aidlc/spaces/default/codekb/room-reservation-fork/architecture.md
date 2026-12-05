# 아키텍처 — room-reservation-fork (yeogi)

## Architecture Analysis

### System Overview

Gradle 멀티모듈 하나에 Spring Boot 실행 애플리케이션 4개(`yeogi-customer`, `yeogi-host`, `yeogi-admin`, `yeogi-batch`)와 공유 모듈 1개(`yeogi-common`)가 있습니다. 네 애플리케이션은 모두 같은 MySQL 스키마를 직접 읽고 쓰며(서비스 간 API 호출 없음), `yeogi-customer`만 Redis를 사용합니다(Redisson 분산 락, 토큰 블랙리스트, SMS 인증 코드). 모듈별 책임은 [component-inventory.md](component-inventory.md), 의존 관계는 [dependencies.md](dependencies.md)에 있습니다.

### Architectural Style

**공유 데이터베이스를 쓰는 모듈러 모놀리스(여러 배포 단위)**입니다. 근거:

- 각 앱은 독립 `@SpringBootApplication`과 별도 포트(8082~8085)를 갖지만, 엔티티는 모두 `yeogi-common`의 같은 클래스를 사용하고 같은 `DB_URL`을 가리킵니다.
- 앱 사이 통신 수단(HTTP 클라이언트, 메시지 브로커, 이벤트)이 없습니다. 협업은 DB 행 상태를 통해서만 일어납니다(예: 고객 앱이 만든 `PENDING` 예약을 배치 앱이 만료).
- 각 앱 내부는 `controller → service → repository(Spring Data JPA)` 3계층이며, 도메인 로직은 서비스 메서드 안에서 엔티티 setter를 호출하는 트랜잭션 스크립트 형태입니다(엔티티 쪽 도메인 메서드는 `Reservation.addRoom` 정도).
- 모든 앱이 `scanBasePackages = "com.onerty.yeogi"`로 스캔하므로 `yeogi-common`의 `GlobalExceptionHandler`, `TimeLoggingAspect`, 그리고 `@EnableJpaAuditing`이 붙은 `YeogiCommonApplication` 설정 클래스가 각 앱에 함께 올라갑니다.

### Component Relationships

```mermaid
flowchart LR
    Client["고객 클라이언트"]
    HostClient["호스트 클라이언트"]
    AdminClient["관리자 클라이언트"]

    subgraph customer["yeogi-customer :8083"]
        CSec["SecurityConfig + JwtAuthenticationFilter"]
        CAuth["auth / user / term"]
        CRoom["room 검색 - QueryDSL"]
        CRes["reservation"]
        CPay["payment"]
        CLock["DistributedLockExecutor"]
    end

    subgraph host["yeogi-host :8084"]
        HRoom["room 숙소 등록"]
    end

    subgraph admin["yeogi-admin :8082"]
        ATerm["term 약관 관리"]
    end

    subgraph batch["yeogi-batch :8085"]
        BExp["ReservationExpireJob"]
        BGen["RoomGenerationJob2"]
    end

    Common["yeogi-common - 엔티티, 예외, BaseResponse, AOP"]

    MySQL[("MySQL")]
    Redis[("Redis")]

    Client --> CSec
    CSec --> CAuth
    CSec --> CRoom
    CSec --> CRes
    CSec --> CPay
    CRes --> CLock
    CLock --> Redis
    CAuth --> Redis
    HostClient --> HRoom
    AdminClient --> ATerm

    customer -.-> Common
    host -.-> Common
    admin -.-> Common
    batch -.-> Common

    CAuth --> MySQL
    CRoom --> MySQL
    CRes --> MySQL
    CPay --> MySQL
    HRoom --> MySQL
    ATerm --> MySQL
    BExp --> MySQL
    BGen --> MySQL
```

텍스트 대체 설명: 고객 클라이언트는 `yeogi-customer`의 보안 필터를 거쳐 인증·회원, 검색, 예약, 결제 컴포넌트로 들어갑니다. 예약 컴포넌트만 분산 락 실행기를 통해 Redis를 쓰고, 인증·회원 컴포넌트도 Redis(블랙리스트·SMS 코드)를 씁니다. 호스트 클라이언트는 `yeogi-host`의 숙소 등록, 관리자 클라이언트는 `yeogi-admin`의 약관 관리로 들어갑니다. `yeogi-batch`의 두 Job은 외부 요청 없이 기동 시 실행됩니다. 네 앱은 모두 `yeogi-common`을 컴파일 의존으로 쓰고, 모두 같은 MySQL을 직접 읽고 씁니다.

### Data Flow

```mermaid
flowchart TD
    H["호스트 숙소 등록"] --> AR["ActualRoom 생성"]
    AR --> R1["Room 생성 - 오늘부터 다음 달 말까지"]
    AR --> S1["RoomTypeStock 생성 - 실제 객실 수"]
    BG["RoomGenerationJob2"] --> R2["다음 달 Room 생성"]
    R2 --> S2["다음 달 RoomTypeStock 생성 - Room 개수"]
    S1 --> Q["고객 검색 - stock > 0 인 날짜 수 = 박수"]
    S2 --> Q
    Q --> RV["예약 생성 - Room RESERVED, stock -1, Reservation PENDING"]
    RV --> PY["결제 - Reservation RESERVED, Payment COMPLETED"]
    RV --> EX["15분 미결제 - 배치 만료"]
    PY --> CN["결제 취소 - Payment CANCELED, Reservation CANCELED"]
    CN --> RS["stock +1, Room AVAILABLE"]
    EX --> RS
```

텍스트 대체 설명: 판매 가능한 객실은 호스트 등록(오늘~다음 달 말)과 배치(다음 달)로 `Room`·`RoomTypeStock` 형태로 만들어집니다. 검색은 투숙 기간의 모든 날짜에 재고가 0보다 큰지로 판단합니다. 예약 생성은 날짜별 `Room`을 `RESERVED`로 바꾸고 재고를 1 줄이며 `PENDING` 예약을 만듭니다. 결제가 되면 예약은 `RESERVED`, 결제는 `COMPLETED`가 됩니다. 결제 취소와 배치 만료는 모두 재고를 1 늘리고 `Room`을 `AVAILABLE`로 되돌리는 같은 복구 경로로 모입니다.

재고는 두 곳에 이중으로 표현됩니다: `Room.status`(개별 판매 단위)와 `RoomTypeStock.stock`(집계 수). 검색은 `RoomTypeStock`만, 예약 생성은 `Room`을 고른 뒤 `RoomTypeStock`을 함께 갱신하므로 두 값의 일치는 애플리케이션 코드가 매번 맞춰 줘야 합니다.

### Key Design Decisions

| 결정 | 코드상 근거 | 함의 |
|------|------------|------|
| 앱별 분리 배포 + 공유 엔티티 모듈 | `settings.gradle`, 각 `Yeogi*Application`, `yeogi-common/.../room/*` | 엔티티 변경은 네 앱 모두에 영향. 저장소 인터페이스는 앱마다 따로 정의되어 중복 |
| 날짜별 판매 단위(`Room`)를 미리 생성 | `host.room.RoomService.generateRooms`, `RoomGenerationJobConfig` | 예약은 행 선점 방식. 재고 집계(`RoomTypeStock`)와 이중 관리 |
| 분산 락은 `Room` 단위(`lock:room:{id}`) | `ReservationService.java:52-69` | 재고 행(`RoomTypeStock`)은 락 대상이 아님 |
| 낙관적 락은 `Reservation`에만(`@Version`) | `Reservation.java:53-54` | `pay()`에서 `ObjectOptimisticLockingFailureException`을 `CONCURRENT_RESERVATION_CONFLICT`로 변환 |
| 선언적 트랜잭션을 쓰지 않음 | 서비스 전역에 `@Transactional` 없음 | 각 `save()`가 독립 커밋. 기본 OSIV에 의존해 dirty checking이 다음 쓰기 트랜잭션 커밋 때 함께 flush되는 구조 |
| 스키마는 Hibernate `ddl-auto: update` | 각 `application.yaml` | 마이그레이션 이력·제약조건 관리 없음 |
| 오류 응답 표준화 | `ErrorType`, `YeogiException`, `GlobalExceptionHandler`, `BaseResponse` | 도메인 오류는 `ErrorType` 코드와 HTTP 상태로 일관 반환 |

### Improvement Opportunities

설계 제안이 아니라 이후 단계가 다뤄야 할 구조적 제약의 목록입니다(세부 근거는 [code-quality-assessment.md](code-quality-assessment.md)).

- 예약·결제·취소·만료가 여러 독립 트랜잭션과 OSIV flush에 흩어져 있어, 상태·결제·재고를 한 단위로 묶는 경계가 코드에 없습니다.
- 취소 후 복구 로직이 고객 앱(`PaymentService.cancelPayment`)과 배치 앱(`ReservationExpireJobConfig`)에 따로 있습니다.
- 인증이 사실상 비활성(`/api/**` permitAll)이라 "본인 예약" 판정에 쓸 신뢰할 만한 사용자 식별이 없습니다. 호스트 앱에는 인증 자체가 없습니다.
- 동시성 보호가 `Room` 락과 `Reservation` 버전에 한정되어 재고 행·결제 행은 보호받지 않습니다.

## Interaction Diagrams

아래는 코드 경로를 그대로 옮긴 것입니다. "flush" 표기는 정적 분석상 추정 시점이며 실행으로 검증하지 않았습니다.

### 1. 예약 생성 — `POST /api/reservation`

```mermaid
sequenceDiagram
    participant C as 고객
    participant RC as ReservationController
    participant RS as ReservationService
    participant DB as MySQL
    participant L as DistributedLockExecutor
    participant RD as Redis

    C->>RC: POST /api/reservation userId, roomTypeId, checkIn, checkOut, guestCount
    RC->>RS: reserveRoom
    RS->>DB: RoomType 조회
    loop 투숙 날짜마다 - 락 없이
        RS->>DB: findFirstByRoomTypeAndDateAndStatus AVAILABLE
    end
    loop 선택된 Room마다 - id 정렬
        RS->>L: executeWithLock lock:room:id wait 3s lease 10s
        L->>RD: tryLock
        L->>RS: 메모리 엔티티 상태 확인 후 Room RESERVED
        RS->>DB: RoomTypeStock 조회
        Note over RS: stock - 1 은 메모리에서만 변경
        L->>RD: unlock
    end
    RS->>DB: User 조회
    RS->>DB: save Reservation PENDING - 이 커밋에서 Room, Stock 변경도 함께 flush 추정
    RS-->>C: CreateReservationResponse
```

텍스트 대체 설명: 컨트롤러가 서비스를 부르면 서비스는 객실 유형을 읽고, 날짜마다 빈 `Room` 하나를 락 없이 고릅니다. 고른 방마다 Redisson 락을 잡고 메모리상 상태를 확인해 `RESERVED`로 바꾼 뒤 해당 날짜 재고를 읽어 메모리에서 1 줄이고 락을 풉니다. 이후 사용자를 읽고 `PENDING` 예약을 저장하며, 이 저장 트랜잭션 커밋 때 앞서 바뀐 `Room`과 재고가 함께 DB에 쓰이는 것으로 보입니다(락 해제 이후).

### 2. 결제 — `POST /api/payment`

```mermaid
sequenceDiagram
    participant C as 고객
    participant PC as PaymentController
    participant PS as PaymentService
    participant DB as MySQL

    C->>PC: POST /api/payment reservationId, amount
    PC->>PS: pay
    PS->>DB: Reservation 조회
    alt 상태가 PENDING 아님
        PS-->>C: RESERVATION_ALREADY_PAID
    else 금액 불일치
        PS->>DB: save Payment FAILED - 트랜잭션 1
        PS-->>C: RESERVATION_AMOUNT_MISMATCH
    else 정상
        PS->>DB: save Reservation RESERVED, version 검사 - 트랜잭션 1
        PS->>DB: save Payment COMPLETED - 트랜잭션 2
        PS-->>C: CreatePaymentResponse
    end
```

텍스트 대체 설명: 서비스는 예약을 읽어 `PENDING`이 아니면 거절하고, 금액이 다르면 `FAILED` 결제를 저장한 뒤 거절합니다. 정상이면 예약을 `RESERVED`로 저장(낙관적 락 충돌 시 `CONCURRENT_RESERVATION_CONFLICT`)하고, 별도 트랜잭션으로 `COMPLETED` 결제를 저장합니다.

### 3. 결제 취소(현재 고객 취소) — `DELETE /api/payment`

```mermaid
sequenceDiagram
    participant C as 고객
    participant PC as PaymentController
    participant PS as PaymentService
    participant DB as MySQL

    C->>PC: DELETE /api/payment body reservationId
    PC->>PS: cancelPayment
    PS->>DB: Reservation 조회
    alt 상태가 RESERVED 아님
        PS-->>C: RESERVATION_NOT_PAYABLE
    else 결제 없음 또는 COMPLETED 아님
        PS-->>C: PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED
    else 취소 진행
        Note over PS: Payment CANCELED, Reservation CANCELED - 메모리 변경
        loop checkIn부터 checkOut 전날까지
            PS->>DB: RoomTypeStock 조회 - 읽기 전용 트랜잭션
            Note over PS: stock + 1 - 메모리 변경
        end
        Note over PS: Room AVAILABLE, reservation null - 메모리 변경
        Note over PS,DB: save 호출과 쓰기 트랜잭션 없음 - 반영 여부 불확실
        PS-->>C: CancelPaymentResponse
    end
```

텍스트 대체 설명: 서비스는 예약을 읽어 `RESERVED`가 아니면, 결제가 없거나 `COMPLETED`가 아니면 거절합니다. 통과하면 결제와 예약을 `CANCELED`로, 날짜별 재고를 1씩 늘리고, `Room`을 `AVAILABLE`로 바꾸며 예약 연결을 끊습니다. 이 모든 변경은 엔티티 메모리 상태에만 가해지고 저장 호출이나 쓰기 트랜잭션이 없어, 정적 분석상 DB에 반영되지 않을 가능성이 높습니다. 요청자 확인, 취소 기한 검사, `PaymentCancel` 기록은 없습니다.

### 4. 미결제 예약 만료 — `ReservationExpireJob`

```mermaid
sequenceDiagram
    participant APP as 배치 기동
    participant RD as Reader
    participant PR as Processor
    participant WR as Writer
    participant DB as MySQL

    APP->>RD: 빈 생성 시 findExpiredWithRooms PENDING, updatedAt 15분 이전
    RD->>DB: Reservation + rooms fetch join - 기동 시점 1회
    APP->>RD: ReservationExpireJobRunner가 Job 실행
    loop chunk 100 단위 트랜잭션
        RD->>PR: Reservation
        PR->>PR: Reservation CANCELED, Room AVAILABLE, reservation null
        PR->>WR: Reservation
        loop 예약마다 try
            WR->>DB: 날짜별 RoomTypeStock 조회 후 stock + 1
            WR->>DB: save Reservation - 분리 상태 병합, rooms cascade
        end
        Note over WR: 예외는 catch 후 로그만 - 이미 늘린 stock 은 청크 커밋에 포함
    end
```

텍스트 대체 설명: 리더 빈이 만들어질 때(애플리케이션 기동 시) 마지막 수정 15분 이전의 `PENDING` 예약을 객실과 함께 한 번에 읽어 둡니다. 러너가 Job을 실행하면 100건 청크마다 프로세서가 예약을 `CANCELED`, 객실을 `AVAILABLE`로 바꾸고, 라이터가 날짜별 재고를 1씩 늘린 뒤 예약을 저장(병합)합니다. 라이터는 예외를 삼키므로 중간 실패 시 재고만 늘고 예약은 그대로 남는 부분 반영이 생길 수 있습니다. 결제 행은 건드리지 않습니다.

### 5. 숙소 등록과 판매 단위 생성 — `POST /api/rooms/accommodation`(host)

```mermaid
sequenceDiagram
    participant HC as 호스트
    participant HR as host RoomController
    participant HS as host RoomService
    participant DB as MySQL

    HC->>HR: POST /api/rooms/accommodation
    HR->>HS: createAccommodation
    HS->>DB: Host 조회, save Accommodation
    loop 객실 유형마다
        HS->>DB: save RoomType
        HS->>DB: save ActualRoom 반복
    end
    HS->>DB: 객실 유형별 ActualRoom 수 집계
    loop 객실 유형마다
        HS->>DB: 오늘부터 다음 달 말까지 Room saveAll
        HS->>DB: 같은 기간 RoomTypeStock saveAll
    end
    HS-->>HC: CreateAccommodationResponse
```

텍스트 대체 설명: 호스트 앱은 호스트를 확인하고 숙소, 객실 유형, 실제 객실을 차례로 개별 저장한 뒤, 객실 유형별 실제 객실 수만큼 오늘부터 다음 달 말일까지의 `Room`과 `RoomTypeStock`을 일괄 저장합니다. 전체가 하나의 트랜잭션이 아니어서 중간 실패 시 일부만 생성될 수 있습니다.
