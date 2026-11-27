# 컴포넌트 카탈로그: 숙소 운영자 정산 기능

> 근거 문서: `inception/requirements-analysis/requirements.md` (requirements), codekb `architecture.md` (architecture), codekb `component-inventory.md` (component-inventory), `domain-design-questions.md` (Q1~Q16, Requested Changes Feedback), `decisions.md`
>
> 이 문서는 논리 컴포넌트(코드로 작성하는 단위)를 정의합니다. 데이터베이스와 스케줄러는 컴포넌트가 아니라 외부 의존성입니다. 배포 단위(어떤 컴포넌트를 어느 앱·서비스에 넣을지)의 최종 구성은 Units Generation에서 확정합니다. 다만 ADR-001에 따라 정산 컴포넌트 5개는 Python 정산 서비스에, 나머지는 기존 Spring 앱에 속한다고 전제합니다.
>
> 엔티티는 소유 컴포넌트, 식별자, 속성 이름, 다른 컴포넌트 참조까지만 적었습니다. 타입·제약·카디널리티는 Functional Design에서 정합니다.
>
> **의존 성격 표기**: `depends_on`의 interaction 앞에 `[런타임 호출]` 또는 `[토큰 계약]`을 붙였습니다. `[토큰 계약]`은 공통 JWT 형식과 서명 키를 공유한다는 뜻입니다. 런타임 호출은 없으므로 IdentityAccess가 멈춰도 이미 발급된 토큰의 검증은 계속됩니다(ADR-005).

## 컴포넌트 카탈로그 (machine-readable)

```yaml
components:
  # ---------- 기존 Spring 시스템 (보완 대상) ----------
  - name: AccommodationCatalog
    summary: 호스트, 숙소, 객실타입, 물리 객실의 등록과 소유 관계 관리 (기존 host-accommodation, common-domain)
    behaviour: >
      호스트가 숙소·객실타입·물리 객실을 등록한다. 숙소는 한 시점에 정확히 한 호스트에 속한다.
      다른 컴포넌트에 숙소 ID로 현재 소유 호스트 ID를 알려 준다(예약 생성 시점의 귀속 스냅샷과 호스트 계정 연결에 사용).
      현재 코드에는 숙소 소유를 바꾸는 경로가 없고, 이번 범위에서 등록 로직도 바꾸지 않는다.
      정산 권한은 현재 소유가 아니라 정산서의 귀속 호스트로 판단하므로(FR11.3), 소유 변경 기능이 생겨도 정산에는 영향이 없다.
    responsibilities:
      - 호스트·숙소·객실타입·물리 객실 정보의 소유
      - 숙소 ID로 현재 소유 호스트 ID 조회 제공
    depends_on: []
    dependents:
      - component: Reservation
        interaction: 예약 생성 시 숙소 ID와 호스트 ID를 스냅샷으로 받음 (FR5)
      - component: IdentityAccess
        interaction: 호스트 계정을 Host와 연결
      - component: SettlementBackfill
        interaction: 초기 반영 시 기존 예약의 귀속 숙소·호스트 복원 (FR23.2)
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 호스트·숙소·객실타입 저장
    entities:
      - name: Host
        identifier: id
        attributes: [businessName, businessContact]
      - name: Accommodation
        identifier: id
        attributes: [name, location, hostId]
        references:
          - entity: Host
            owned_by: AccommodationCatalog
            relationship: 각 숙소는 한 시점에 한 호스트에 속함
      - name: RoomType
        identifier: id
        attributes: [name, capacity, pricePerNight, accommodationId]
        references:
          - entity: Accommodation
            owned_by: AccommodationCatalog
            relationship: 각 객실타입은 한 숙소에 속함
      - name: ActualRoom
        identifier: id
        attributes: [roomNumber, floor, roomTypeId]
        references:
          - entity: RoomType
            owned_by: AccommodationCatalog
            relationship: 각 물리 객실은 한 객실타입에 속함

  - name: Inventory
    summary: 날짜별 판매 객실과 재고의 점유·복구 (기존 Room, RoomTypeStock, 분산락)
    behaviour: >
      같은 날짜의 같은 객실은 한 예약에만 배정한다(FR8.1). 재고가 0 미만이 되는 점유는 거부한다(FR8.2).
      점유와 재고 차감은 같은 원자적 단위에서 일어나고, 잠금 범위는 조회부터 저장 완료까지를 포함한다.
      취소·만료 시 복구도 원자적으로 하며, 같은 예약에 대해 두 번 복구하지 않는다.
    responsibilities:
      - 날짜별 객실 점유·해제
      - 날짜별 재고 차감·복구와 음수 방지
    depends_on: []
    dependents:
      - component: Reservation
        interaction: 예약 생성 시 객실 점유와 재고 차감
      - component: Payment
        interaction: 결제 취소 시 객실 해제와 재고 복구
      - component: ReservationExpiry
        interaction: 미결제 만료 시 객실 해제와 재고 복구
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: Room, RoomTypeStock 저장
      - name: Redis (Redisson)
        kind: cache
        purpose: 객실 단위 분산 잠금
    entities:
      - name: Room
        identifier: id
        attributes: [date, status, roomTypeId, reservationId]
        references:
          - entity: RoomType
            owned_by: AccommodationCatalog
            relationship: 각 날짜별 객실은 한 객실타입의 판매 단위
          - entity: Reservation
            owned_by: Reservation
            relationship: 점유 중인 날짜별 객실은 한 예약을 가리킴
      - name: RoomTypeStock
        identifier: roomTypeId+date
        attributes: [stock]
        references:
          - entity: RoomType
            owned_by: AccommodationCatalog
            relationship: 객실타입별·날짜별 재고 한 건

  - name: IdentityAccess
    summary: 고객·호스트·관리자 인증과 공통 JWT 발급, 토큰 계약(주체 유형·주체 ID·호스트 ID)의 정의
    behaviour: >
      고객(기존), 호스트(신규), 관리자(신규) 로그인을 처리하고 공통 서명 키로 JWT를 발급한다.
      토큰에는 주체 유형(고객·호스트·관리자), 주체 ID, 호스트이면 호스트 ID를 담는다.
      Spring 측 컴포넌트는 같은 프로세스에서 토큰을 검증한다.
      Python 정산 서비스는 토큰 계약만 공유하고 같은 키로 검증하며, IdentityAccess를 런타임에 호출하지 않는다(ADR-005).
      운영자 권한은 토큰의 호스트 ID와 대상 데이터의 귀속 호스트 ID를 비교해 판단한다. 현재 숙소 소유 여부는 보지 않는다(FR11.3).
    responsibilities:
      - 고객·호스트·관리자 로그인과 토큰 발급
      - 호스트 계정과 Host의 연결
      - 토큰 계약(형식, 서명 방식, 만료)의 정의와 공개
    depends_on:
      - component: AccommodationCatalog
        interaction: "[런타임 호출] 호스트 계정을 Host와 연결"
        style: sync
    dependents:
      - component: Reservation
        interaction: "[런타임 호출] 예약 생성 요청자 본인 확인"
      - component: Payment
        interaction: "[런타임 호출] 결제·취소 요청자 본인 확인 (FR7)"
      - component: CommissionPolicy
        interaction: "[토큰 계약] 관리자 권한 확인"
      - component: SourceTransactionIngestion
        interaction: "[토큰 계약] 귀속 확인 처리 시 관리자 권한 확인"
      - component: SettlementStatement
        interaction: "[토큰 계약] 관리자 권한과 정산서 귀속 호스트 확인"
      - component: PayoutRecord
        interaction: "[토큰 계약] 관리자 권한 확인"
      - component: SettlementDispute
        interaction: "[토큰 계약] 호스트 본인 확인과 관리자 권한 확인"
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 계정 저장
      - name: Redis
        kind: cache
        purpose: 토큰 블랙리스트 (기존)
    entities:
      - name: User
        identifier: id
        attributes: [userIdentifier, password, nickname, phoneNumber]
      - name: HostCredential
        identifier: id
        attributes: [loginId, passwordHash, hostId, status]
        references:
          - entity: Host
            owned_by: AccommodationCatalog
            relationship: 각 호스트 계정은 한 호스트를 나타냄
      - name: AdminUser
        identifier: id
        attributes: [loginId, passwordHash, name]

  - name: Reservation
    summary: 예약 생성·상태 관리와 예약 시점의 숙소·호스트 귀속 고정
    behaviour: >
      예약 생성 시 객실을 점유하고, 그 시점의 숙소 ID와 호스트 ID를 예약에 직접 저장한다(FR5). 저장된 귀속은 이후 바뀌지 않는다.
      상태는 결제 대기, 결제 완료, 취소이며, 취소에는 고객 취소와 미결제 만료를 구분하는 취소 유형을 함께 둔다(FR3.1).
      숙박 완료는 상태를 추가하지 않고 "결제 완료 상태이고 체크아웃 날짜가 지남" 규칙으로 판단한다(FR3.2, ADR-006).
      상태가 바뀌는 같은 트랜잭션에서 정산 사건을 아웃박스에 기록한다(FR4, ADR-003).
      동시 수정은 버전 기반 낙관적 잠금으로 막는다(기존 유지).
    responsibilities:
      - 예약 생성과 상태 전이
      - 취소 유형 구분
      - 예약 시점 귀속(숙소·호스트) 보존
      - 숙박 완료 판단 규칙 제공
    depends_on:
      - component: Inventory
        interaction: "[런타임 호출] 객실 점유와 재고 차감"
        style: sync
      - component: AccommodationCatalog
        interaction: "[런타임 호출] 숙소 ID와 호스트 ID 스냅샷 조회"
        style: sync
      - component: IdentityAccess
        interaction: "[런타임 호출] 요청 고객 확인"
        style: sync
      - component: SettlementOutbox
        interaction: "[런타임 호출] 상태 변경 사건 기록 (같은 트랜잭션)"
        style: sync
    dependents:
      - component: Payment
        interaction: 결제·취소 시 예약 상태 전이
      - component: ReservationExpiry
        interaction: 미결제 예약 만료 처리
      - component: SettlementBackfill
        interaction: 초기 반영 시 기존 예약 조회 (FR23.2)
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 예약 저장
    entities:
      - name: Reservation
        identifier: id
        attributes: [checkIn, checkOut, guestCount, totalPrice, status, cancelType, accommodationId, hostId, userId, roomTypeId, version, createdAt, updatedAt]
        references:
          - entity: User
            owned_by: IdentityAccess
            relationship: 각 예약은 한 고객의 것
          - entity: RoomType
            owned_by: AccommodationCatalog
            relationship: 각 예약은 한 객실타입을 예약함
          - entity: Accommodation
            owned_by: AccommodationCatalog
            relationship: 각 예약은 예약 시점의 한 숙소에 귀속됨
          - entity: Host
            owned_by: AccommodationCatalog
            relationship: 각 예약은 예약 시점의 한 호스트에 귀속됨

  - name: Payment
    summary: 결제 시도·확정 결제·결제 취소(환불 기록)의 원자적 처리
    behaviour: >
      결제 요청은 모두 결제 시도로 기록한다. 금액이 일치하면 확정 결제를 만들고 예약을 결제 완료로 바꾸며,
      이 둘과 정산 사건 기록은 하나의 원자적 단위다(FR1.2). 예약 한 건의 확정 결제는 최대 1건이다(FR6.1).
      결제 완료 시각은 성공한 결제에만 기록한다(FR6.2).
      취소는 확정 결제 상태 변경, 예약 취소, 객실·재고 복구, 환불 기록 생성, 정산 사건 기록을 하나의 원자적 단위로 수행한다(FR1.1, FR2.1).
      환불 기록은 한 건마다 고유 ID를 가지며 정산 사건에 그 ID를 담는다. 현행 정책상 환불은 한 건(전액)이지만, 구조는 한 결제에 여러 건의 부분 환불을 담을 수 있다(FR2.2).
      결제·취소는 인증된 고객이 자기 예약에 대해서만 할 수 있다(FR7.1).
    responsibilities:
      - 결제 시도 기록
      - 확정 결제 생성
      - 결제 취소와 환불 기록 생성
    depends_on:
      - component: Reservation
        interaction: "[런타임 호출] 결제 완료·취소 시 예약 상태 전이 (같은 트랜잭션)"
        style: sync
      - component: Inventory
        interaction: "[런타임 호출] 취소 시 객실 해제와 재고 복구"
        style: sync
      - component: IdentityAccess
        interaction: "[런타임 호출] 요청 고객 본인 확인"
        style: sync
      - component: SettlementOutbox
        interaction: "[런타임 호출] 결제 완료·환불 사건 기록 (같은 트랜잭션)"
        style: sync
    dependents:
      - component: SettlementBackfill
        interaction: 초기 반영 시 기존 결제·취소 상태 조회 (FR23.2)
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 결제·결제 시도·환불 기록 저장
    entities:
      - name: Payment
        identifier: id
        attributes: [amount, status, paidAt, reservationId, createdAt, updatedAt]
        references:
          - entity: Reservation
            owned_by: Reservation
            relationship: 각 확정 결제는 한 예약에 속하며, 예약당 최대 1건
      - name: PaymentAttempt
        identifier: id
        attributes: [requestedAmount, result, failureReason, attemptedAt, reservationId]
        references:
          - entity: Reservation
            owned_by: Reservation
            relationship: 한 예약에 결제 시도가 여러 건 있을 수 있음
      - name: PaymentCancel
        identifier: id
        attributes: [refundAmount, canceledAt, reason, cancelType, paymentId]
        references:
          - entity: Payment
            owned_by: Payment
            relationship: 한 확정 결제에 환불 기록이 여러 건 있을 수 있음 (현행 정책은 1건)

  - name: ReservationExpiry
    summary: 미결제 예약을 정해진 주기로 만료 처리하는 배치 (기존 batch-reservation-expire 보완)
    behaviour: >
      5분마다 실행한다(FR9.1, ADR-010). 실행할 때마다 "결제 대기 상태이고 생성 후 15분이 지난" 예약을 새로 조회한다(FR9.2).
      예약 한 건마다 독립된 원자적 단위로 만료 처리(취소 유형=미결제 만료, 객실·재고 복구, 정산 사건 기록)를 한다.
      한 건의 실패가 다른 건을 되돌리지 않고, 실패 건은 다음 실행에서 다시 대상이 되며 실패 횟수를 확인할 수 있다(FR9.3).
      결제와 경합해 결제가 먼저 반영되면 해당 건은 건너뛰고, 재고를 복구하지 않는다.
    responsibilities:
      - 미결제 예약 만료 판단과 처리
      - 만료 실패 건의 재처리
    depends_on:
      - component: Reservation
        interaction: "[런타임 호출] 만료 대상 조회와 상태 전이"
        style: sync
      - component: Inventory
        interaction: "[런타임 호출] 객실 해제와 재고 복구"
        style: sync
      - component: SettlementOutbox
        interaction: "[런타임 호출] 만료 사건 기록 (같은 트랜잭션)"
        style: sync
    dependents: []
    external_dependencies:
      - name: Spring Batch 스케줄러
        kind: other
        purpose: 5분 주기 실행
    entities: []

  - name: SettlementBackfill
    summary: 운영 시작 시 한 번, 기존 예약·결제를 초기 반영 사건으로 아웃박스에 기록하는 일회성 작업 (신규, Spring 측)
    behaviour: >
      초기 반영 대상은 운영 시작 전에 결제되고 운영 시작 월 이후에 체크아웃하는 기존 예약이다(FR23.2).
      각 예약의 귀속 숙소·호스트, 확정 결제 금액·시각, 취소 여부를 기존 데이터에서 복원해 "초기 반영" 사건으로 기록한다.
      복원이 확실하지 않은 경우(숙소-호스트 연결 없음, 예약·결제 상태 불일치, 취소 여부 불확실)에는 해당 값을 비워 두고 귀속 상태를 "확인 필요"로 표시한다.
      현재 숙소 호스트를 임의로 채우지 않는다(FR23.3, ADR-013).
      같은 예약에 초기 반영 사건을 두 번 만들지 않으며, 중단 후 다시 실행할 수 있다.
    responsibilities:
      - 초기 반영 대상 선정
      - 귀속·금액·취소 여부 복원과 불확실 표시
      - 초기 반영 사건 기록
    depends_on:
      - component: Reservation
        interaction: "[런타임 호출] 초기 반영 대상 기존 예약 조회"
        style: sync
      - component: Payment
        interaction: "[런타임 호출] 초기 반영 대상 결제·취소 상태 조회"
        style: sync
      - component: AccommodationCatalog
        interaction: "[런타임 호출] 귀속 숙소·호스트 복원"
        style: sync
      - component: SettlementOutbox
        interaction: "[런타임 호출] 초기 반영 사건 기록"
        style: sync
    dependents: []
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 기존 예약·결제 조회와 아웃박스 기록
    entities: []

  - name: SettlementOutbox
    summary: 기존 서비스의 예약·결제 상태 변경과 초기 반영을 정산 사건으로 기록하는 아웃박스 (신규, Spring 측)
    behaviour: >
      상태 변경을 일으키는 컴포넌트가 같은 트랜잭션 안에서 사건을 기록하게 하는 기록 수단이다.
      사건은 고유 사건 ID와 순번을 가지며, 변경 전·후 상태, 원인, 발생 시각, 정산에 필요한 값(예약 ID, 결제 ID, 환불 기록 ID, 금액, 숙소 ID, 호스트 ID, 체크아웃 날짜 등)을 담는다.
      사건은 수정하거나 삭제하지 않는다. 예약·결제 상태 이력의 원천이기도 하다(FR4.1, ADR-003).
      순번이 늦게 커밋되어 소비자가 건너뛰지 않도록 보장하는 방식은 Contract Design의 필수 결정 사항이다(ADR-003).
      초기 반영 사건(SettlementBackfill이 기록)도 같은 형식과 순번 체계를 따르며, 귀속 상태(확인됨·확인 필요)를 담는다(ADR-013).
    responsibilities:
      - 정산 사건의 원자적 기록
      - 순번 기반 순차 조회 제공
      - 예약·결제 상태 이력 보존
    depends_on: []
    dependents:
      - component: SettlementBackfill
        interaction: 초기 반영 사건 기록
      - component: Reservation
        interaction: 예약 상태 변경 사건 기록
      - component: Payment
        interaction: 결제 완료·환불 사건 기록
      - component: ReservationExpiry
        interaction: 미결제 만료 사건 기록
      - component: SourceTransactionIngestion
        interaction: 마지막으로 처리한 위치 이후의 사건을 순서대로 가져감
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 아웃박스 테이블 저장
    entities:
      - name: SettlementEvent
        identifier: eventId
        attributes: [sequence, eventType, aggregateType, aggregateId, reservationId, paymentId, refundId, previousStatus, newStatus, cause, occurredAt, attributionStatus, payload]

  # ---------- 신규 Python 정산 서비스 ----------
  - name: CommissionPolicy
    summary: 기본 수수료율의 버전 관리와 시각별 유효 수수료율 조회
    behaviour: >
      관리자만 수수료율 버전을 등록한다. 수수료율은 0% 이상 100% 미만, 소수점 둘째 자리까지다(FR12.1).
      변경은 새 버전 추가로만 하며, 이미 적용이 시작된 버전은 수정·삭제할 수 없다(FR12.2, FR12.3).
      주어진 시각에 유효한 버전(적용 시작 시각이 그 시각 이하인 가장 최근 버전)을 돌려준다.
    responsibilities:
      - 수수료율 버전 등록
      - 시각별 유효 수수료율 조회
    depends_on:
      - component: IdentityAccess
        interaction: "[토큰 계약] 관리자 토큰 검증 (런타임 호출 없음)"
        style: sync
    dependents:
      - component: SourceTransactionIngestion
        interaction: 결제 완료 시각의 유효 수수료율 조회 (FR13)
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 수수료율 버전 저장
    entities:
      - name: CommissionRateVersion
        identifier: id
        attributes: [rate, effectiveFrom, createdBy, createdAt]
        references:
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 각 버전은 등록한 관리자 한 명을 가리킴

  - name: SourceTransactionIngestion
    summary: 아웃박스 사건을 수집해 결제·환불 단위의 정산 원천 거래로 반영하고, 대사와 귀속 확인을 책임짐
    behaviour: >
      아웃박스 사건을 순서대로 가져와, 사건 ID 기준으로 한 번만 반영한다(NFR3). 같은 사건을 다시 받아도 결과가 바뀌지 않는다.
      결제 완료 사건이 오면 예약 단위 원천 거래를 만들고 확정 결제 ID를 기록하며, 결제 완료 시각에 유효한 수수료율 버전을 고정한다(FR13.1).
      환불 사건은 환불 기록 ID 단위의 원천 환불로 따로 남기고, 원천 거래의 누적 환불 금액은 원천 환불의 합으로 계산한다(FR22.1, ADR-012).
      미결제 만료 사건은 원천 거래를 만들지 않는다(FR14.4).
      초기 반영 사건 중 귀속이나 금액이 확실하지 않은 것은 원천 거래로 만들지 않고 "귀속 확인 필요" 목록에 넣는다.
      관리자가 귀속 호스트와 금액을 지정하면 그때 원천 거래로 반영하고 지정 이력을 남긴다(FR23.3).
      처리 위치(체크포인트)는 사건 반영과 같은 원자적 단위로 저장해, 중단 후 다시 시작해도 누락·중복이 없다.
      대사 책임: 원천 사건 건수와 반영 건수를 비교하고, 사건 순번의 빈틈을 감지해 결과를 제공한다(NFR7).
      정산서 초안 생성과 확정 전에 정산서 컴포넌트가 이 결과를 조회한다. 빈틈을 어떻게 보장·감지할지의 구체 방식은 Contract Design에서 정한다.
    responsibilities:
      - 정산 사건 수집과 멱등 반영
      - 결제·환불 단위 원천 거래 유지
      - 결제 시점 수수료율 고정
      - 귀속 확인 필요 목록 관리
      - 미반영 사건·순번 빈틈 대사
    depends_on:
      - component: SettlementOutbox
        interaction: "[런타임 호출] 처리 위치 이후 사건을 주기적으로 가져감"
        style: async
      - component: CommissionPolicy
        interaction: "[런타임 호출] 결제 완료 시각의 유효 수수료율 조회"
        style: sync
      - component: IdentityAccess
        interaction: "[토큰 계약] 귀속 확인 처리 시 관리자 토큰 검증 (런타임 호출 없음)"
        style: sync
    dependents:
      - component: SettlementStatement
        interaction: 정산 대상 원천 거래·원천 환불 조회, 대사 결과 확인
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 원천 거래, 원천 환불, 귀속 확인, 처리 위치, 처리 사건 저장
      - name: MySQL (기존 서비스 스키마, 아웃박스 테이블 읽기 전용)
        kind: database
        purpose: 정산 사건 조회
    entities:
      - name: SourceTransaction
        identifier: reservationId
        attributes: [paymentId, accommodationId, hostId, checkOutDate, paidAmount, paidAt, refundedAmountTotal, appliedRateVersionId, appliedRate, origin, lastEventSequence]
        references:
          - entity: Reservation
            owned_by: Reservation
            relationship: 각 원천 거래는 결제 완료된 예약 한 건을 나타냄 (ID 참조)
          - entity: Payment
            owned_by: Payment
            relationship: 각 원천 거래는 그 예약의 확정 결제 한 건을 가리킴 (ID 참조)
          - entity: CommissionRateVersion
            owned_by: CommissionPolicy
            relationship: 각 원천 거래는 결제 시점에 유효한 수수료율 버전 하나를 고정함
      - name: SourceRefund
        identifier: refundId
        attributes: [reservationId, paymentId, refundAmount, canceledAt, eventId]
        references:
          - entity: PaymentCancel
            owned_by: Payment
            relationship: 각 원천 환불은 환불 기록 한 건에 대응 (ID 참조)
          - entity: SourceTransaction
            owned_by: SourceTransactionIngestion
            relationship: 한 원천 거래에 원천 환불이 여러 건 있을 수 있음
      - name: AttributionReview
        identifier: id
        attributes: [reservationId, eventId, reason, status, resolvedHostId, resolvedAccommodationId, resolvedAmount, resolvedBy, resolvedAt]
        references:
          - entity: SettlementEvent
            owned_by: SettlementOutbox
            relationship: 각 귀속 확인 건은 초기 반영 사건 하나에서 만들어짐
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 귀속을 지정한 관리자 한 명
      - name: IngestionCheckpoint
        identifier: consumerName
        attributes: [lastPosition, updatedAt]
      - name: ProcessedEvent
        identifier: eventId
        attributes: [sequence, processedAt]
        references:
          - entity: SettlementEvent
            owned_by: SettlementOutbox
            relationship: 각 처리 기록은 아웃박스 사건 하나에 대응 (ID 참조)

  - name: SettlementStatement
    summary: (숙소, 귀속 호스트, 월) 단위 정산서의 생성·계산·확정·조정·상태 전이·이월·조회 (정산의 핵심 집합체)
    behaviour: >
      정산서는 (숙소 ID, 귀속 호스트 ID, 대상 월)로 유일하다(FR14.1, ADR-011). 원천 거래의 귀속 호스트 ID가 정산서 귀속 호스트 ID가 된다.
      매월 1일 전월분 초안을 만든다(FR16.1). 대상은 체크아웃 날짜가 대상 월에 속하고 운영 시작 월 이후인 원천 거래다(FR14.2, FR23.1).
      초안 생성 전에 취소된 거래는 결제·환불을 함께 적어 0원 항목으로 넣는다(FR14.3).
      수수료는 floor((결제 − 누적 환불) × 적용 수수료율), 지급액은 (결제 − 누적 환불) − 수수료다(FR15).
      같은 단위의 초안 생성은 멱등이며, 초안은 확정 전까지 재생성할 수 있다(FR16.2, FR16.4).
      정산서는 지급·회수·무매출을 모두 다루는 하나의 금전 의무 모델이다(FR19.1).
      확정 시 합계가 양수면 지급 대기, 음수면 회수 대기, 0원이면 처리 불필요가 된다.
      처리되지 않은 상태(지급 대기, 회수 대기, 처리 불필요)에서 조정으로 합계의 부호가 바뀌면 부호에 맞는 상태로 바뀐다(Q14, Q15).
      확정 후에는 정산 항목을 바꾸지 않고 조정 항목만 추가한다(FR17.2).
      확정 후 환불은 환불 기록 한 건마다, 그 예약의 재계산 지급액에서 직전 반영 지급액을 뺀 금액으로 조정한다(FR18.3).
      조정 항목은 (원인 유형, 원인 ID)로 유일하다. 환불은 환불 기록 ID, 이의는 이의 ID가 원인 ID이므로 같은 사건을 다시 받아도 조정이 늘지 않는다(FR18.4, ADR-012).
      대상 정산서가 처리되지 않은 상태면 그 정산서에, 지급 완료·회수 완료면 같은 숙소·호스트의 다음 정산서에 반영한다(FR18.2).
      다음 정산서가 아직 없으면 이월 대기 조정으로 보관한다. 다음 달 초안 생성 때 그 숙소·호스트의 정산서에 붙이며, 대상 거래가 없으면 조정만 있는 정산서를 만든다.
      숙소 운영 종료나 호스트 탈퇴에도 같은 규칙을 적용한다(FR18.5, ADR-014).
      트랜잭션 소유: 정산서 상태 전이, 조정 추가, 지급·회수 완료 기록 저장은 이 컴포넌트가 정산서 단위로 하나의 트랜잭션과 낙관적 잠금으로 처리한다.
      다른 컴포넌트는 이 컴포넌트에 요청만 한다(ADR-014).
      완료 기록과 조정 추가가 동시에 오면 하나만 먼저 반영되고, 나중 요청은 바뀐 상태로 다시 판단한다. 완료 기록 시점의 합계가 처리 금액이다(FR19.5).
      정산서 초안 생성과 확정 전에 원천 거래 수집의 대사 결과를 확인한다. 확정 시 미반영 사건이 있을 때 확정을 막을지, 경고만 할지는 Functional Design에서 정한다.
      호스트는 자기에게 귀속된 확정 이후 정산서만, 관리자는 전체를 조회한다(FR20, FR11.3). 모든 상태 전이는 이력으로 남긴다(FR19.3).
    responsibilities:
      - 정산서 초안 생성과 금액 계산
      - 정산서 확정과 부호 기반 상태 전이
      - 확정 후 환불 조정, 이의 승인 조정, 이월 조정의 멱등 반영
      - 지급·회수 완료 기록을 포함한 정산서 변경의 트랜잭션 소유
      - 정산서·항목·조정·근거 조회
    depends_on:
      - component: SourceTransactionIngestion
        interaction: "[런타임 호출] 대상 원천 거래·원천 환불 조회, 대사 결과 확인"
        style: sync
      - component: IdentityAccess
        interaction: "[토큰 계약] 관리자·호스트 토큰 검증 (런타임 호출 없음)"
        style: sync
    dependents:
      - component: PayoutRecord
        interaction: 지급 완료·회수 완료 기록과 상태 전이를 정산서 트랜잭션 안에서 요청
      - component: SettlementDispute
        interaction: 이의 대상 정산서 상태 확인과 승인 시 조정 항목 추가 요청
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 정산서·항목·조정·이월 대기 조정·상태 이력 저장
      - name: 스케줄러 (정산 서비스 내부)
        kind: other
        purpose: 매월 1일 초안 생성, 확정 후 환불 조정 주기 반영
    entities:
      - name: SettlementStatement
        identifier: id
        attributes: [accommodationId, hostId, targetMonth, status, lineTotal, adjustmentTotal, totalAmount, payoutDueDate, confirmedAt, confirmedBy, version]
        references:
          - entity: Accommodation
            owned_by: AccommodationCatalog
            relationship: 각 정산서는 한 숙소의 한 달 치 중 한 귀속 호스트의 몫 (ID 참조)
          - entity: Host
            owned_by: AccommodationCatalog
            relationship: 각 정산서는 한 귀속 호스트에 대한 금전 의무 (ID 참조)
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 확정한 관리자 한 명을 가리킴
      - name: SettlementLineItem
        identifier: id
        attributes: [statementId, reservationId, paymentId, checkOutDate, paidAmount, refundAmountTotal, appliedRate, appliedRateVersionId, commission, payoutAmount]
        references:
          - entity: SourceTransaction
            owned_by: SourceTransactionIngestion
            relationship: 각 정산 항목은 원천 거래 한 건에서 만들어짐
      - name: SettlementAdjustment
        identifier: id
        attributes: [statementId, adjustmentType, amount, reason, sourceType, sourceId, previousPayoutAmount, recalculatedPayoutAmount, carriedFromStatementId, createdAt, createdBy]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 각 조정 항목은 한 정산서에 속하며 (sourceType, sourceId)로 유일
          - entity: SourceRefund
            owned_by: SourceTransactionIngestion
            relationship: 환불 조정은 원천 환불 한 건을 원인으로 가리킴 (sourceType=REFUND)
      - name: CarryoverAdjustment
        identifier: id
        attributes: [accommodationId, hostId, amount, reason, sourceType, sourceId, originStatementId, appliedStatementId, createdAt]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 이월 원인이 된 정산서와 이월되어 붙은 정산서를 가리킴
      - name: StatementStatusHistory
        identifier: id
        attributes: [statementId, fromStatus, toStatus, totalAmountAtChange, actorType, actorId, changedAt]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 한 정산서의 상태 변경 한 건

  - name: PayoutRecord
    summary: 정산서별 지급 완료·회수 완료 기록 (실제 송금 없음)
    behaviour: >
      관리자만 기록한다. 지급 대기 정산서에 지급 완료를, 회수 대기 정산서에 회수 완료를 기록한다(FR19.1, FR19.2).
      기록 시각, 기록자, 기록 시점의 정산서 합계(처리 금액)를 남긴다(FR19.5).
      기록 저장과 정산서 상태 전이는 정산서 컴포넌트가 소유한 하나의 트랜잭션 안에서 일어난다(ADR-014).
      같은 정산서에 같은 종류의 기록은 한 번만 할 수 있다.
    responsibilities:
      - 지급 완료·회수 완료 기록의 형식과 검증
    depends_on:
      - component: SettlementStatement
        interaction: "[런타임 호출] 기록 가능 상태 확인과, 정산서 트랜잭션 안에서 기록·상태 전이 요청"
        style: sync
      - component: IdentityAccess
        interaction: "[토큰 계약] 관리자 토큰 검증 (런타임 호출 없음)"
        style: sync
    dependents: []
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 지급·회수 기록 저장
    entities:
      - name: PayoutRecord
        identifier: id
        attributes: [statementId, recordType, processedAmount, recordedAt, recordedBy, memo]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 각 기록은 한 정산서에 대한 것
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 기록한 관리자 한 명

  - name: SettlementDispute
    summary: 숙소 운영자의 정산 이의 제기와 관리자의 승인·반려 처리
    behaviour: >
      호스트는 자기에게 귀속된 정산서 중 처리되지 않은 상태(지급 대기, 회수 대기, 처리 불필요)인 것에만 이의를 제기할 수 있다(FR21.1).
      관리자는 승인하거나 반려하고, 반려 시 사유를 남긴다(FR21.2).
      승인 시 관리자가 입력한 금액과 사유로 조정 항목 추가를 정산서 컴포넌트에 요청한다(원인 ID=이의 ID)(FR21.3).
      승인 시점에 정산서가 이미 지급 완료·회수 완료면 승인을 거부한다(FR21.1).
      제기·처리 과정은 모두 기록한다(FR21.4).
    responsibilities:
      - 이의 제기 접수
      - 이의 승인·반려와 조정 요청
    depends_on:
      - component: SettlementStatement
        interaction: "[런타임 호출] 정산서 상태 확인과 승인 시 조정 항목 추가"
        style: sync
      - component: IdentityAccess
        interaction: "[토큰 계약] 호스트 본인 확인과 관리자 권한 확인 (런타임 호출 없음)"
        style: sync
    dependents: []
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 이의 기록 저장
    entities:
      - name: Dispute
        identifier: id
        attributes: [statementId, hostId, content, status, submittedAt, decidedBy, decidedAt, decisionReason, adjustmentId]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 각 이의는 한 정산서에 대한 것
          - entity: SettlementAdjustment
            owned_by: SettlementStatement
            relationship: 승인된 이의는 조정 항목 하나를 가리킴
          - entity: Host
            owned_by: AccommodationCatalog
            relationship: 이의를 제기한 호스트 한 명
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 처리한 관리자 한 명
```

## 컴포넌트 다이어그램

실선은 런타임 호출, 점선은 토큰 계약(런타임 호출 없음)입니다.

```mermaid
flowchart LR
    subgraph Spring["기존 Spring 시스템"]
        AC["AccommodationCatalog"]
        INV["Inventory"]
        IA["IdentityAccess"]
        RES["Reservation"]
        PAY["Payment"]
        EXP["ReservationExpiry"]
        OB["SettlementOutbox"]
        BF["SettlementBackfill (일회성)"]
    end
    subgraph Py["신규 Python 정산 서비스"]
        CP["CommissionPolicy"]
        STI["SourceTransactionIngestion"]
        SS["SettlementStatement"]
        PR["PayoutRecord"]
        SD["SettlementDispute"]
    end
    IA -->|"호스트 계정 연결"| AC
    RES -->|"객실 점유"| INV
    RES -->|"귀속 스냅샷"| AC
    RES -->|"고객 확인"| IA
    RES -->|"사건 기록"| OB
    PAY -->|"상태 전이"| RES
    PAY -->|"재고 복구"| INV
    PAY -->|"본인 확인"| IA
    PAY -->|"사건 기록"| OB
    EXP -->|"만료 전이"| RES
    EXP -->|"재고 복구"| INV
    EXP -->|"사건 기록"| OB
    BF -->|"기존 예약 조회"| RES
    BF -->|"기존 결제 조회"| PAY
    BF -->|"귀속 복원"| AC
    BF -->|"초기 반영 사건 기록"| OB
    STI -->|"사건 수집 (async)"| OB
    STI -->|"유효 수수료율"| CP
    SS -->|"원천 거래·대사 조회"| STI
    PR -->|"정산서 트랜잭션 안에서 기록"| SS
    SD -->|"조정 요청"| SS
    CP -.->|"토큰 계약"| IA
    STI -.->|"토큰 계약"| IA
    SS -.->|"토큰 계약"| IA
    PR -.->|"토큰 계약"| IA
    SD -.->|"토큰 계약"| IA
```

<!-- Text fallback:
- Spring 쪽:
  - Reservation, Payment, ReservationExpiry가 Inventory를 호출하고, SettlementOutbox에 사건을 기록한다.
  - Reservation과 IdentityAccess는 AccommodationCatalog를 호출한다.
  - 일회성 작업인 SettlementBackfill은 Reservation, Payment, AccommodationCatalog를 조회한 뒤 SettlementOutbox에 초기 반영 사건을 기록한다.
  - 순환 의존은 없다.
- Python 정산 서비스:
  - SourceTransactionIngestion이 SettlementOutbox에서 사건을 비동기로 가져가고, CommissionPolicy에서 수수료율을 조회한다.
  - SettlementStatement는 SourceTransactionIngestion을 조회한다.
  - PayoutRecord와 SettlementDispute는 SettlementStatement에 요청한다.
  - Python 컴포넌트 5개는 IdentityAccess와 토큰 계약만 공유하고, IdentityAccess를 런타임에 호출하지 않는다.
-->

## 컴포넌트 요약

| Component | Purpose | Depends On | Dependents | Entities Owned |
|---|---|---|---|---|
| AccommodationCatalog | 호스트·숙소·객실타입 소유 관계 | - | Reservation, IdentityAccess, SettlementBackfill | Host, Accommodation, RoomType, ActualRoom |
| Inventory | 날짜별 객실·재고 점유·복구 | - | Reservation, Payment, ReservationExpiry | Room, RoomTypeStock |
| IdentityAccess | 고객·호스트·관리자 인증, 토큰 계약 정의 | AccommodationCatalog | Reservation, Payment (런타임), CommissionPolicy, SourceTransactionIngestion, SettlementStatement, PayoutRecord, SettlementDispute (토큰 계약) | User, HostCredential, AdminUser |
| Reservation | 예약 상태, 취소 유형, 귀속 고정 | Inventory, AccommodationCatalog, IdentityAccess, SettlementOutbox | Payment, ReservationExpiry, SettlementBackfill | Reservation |
| Payment | 결제 시도·확정 결제·환불 기록 | Reservation, Inventory, IdentityAccess, SettlementOutbox | SettlementBackfill | Payment, PaymentAttempt, PaymentCancel |
| ReservationExpiry | 5분 주기 미결제 만료 | Reservation, Inventory, SettlementOutbox | - | - |
| SettlementBackfill | 기존 데이터 초기 반영(일회성), 복원 불확실 표시 | Reservation, Payment, AccommodationCatalog, SettlementOutbox | - | - |
| SettlementOutbox | 정산 사건 기록, 상태 이력 | - | Reservation, Payment, ReservationExpiry, SettlementBackfill, SourceTransactionIngestion | SettlementEvent |
| CommissionPolicy | 수수료율 버전 관리 | IdentityAccess (토큰 계약) | SourceTransactionIngestion | CommissionRateVersion |
| SourceTransactionIngestion | 사건 수집, 결제·환불 단위 원천 거래, 귀속 확인, 대사 | SettlementOutbox, CommissionPolicy, IdentityAccess (토큰 계약) | SettlementStatement | SourceTransaction, SourceRefund, AttributionReview, IngestionCheckpoint, ProcessedEvent |
| SettlementStatement | 정산서 생성·계산·확정·조정·이월·상태 전이·조회, 트랜잭션 소유 | SourceTransactionIngestion, IdentityAccess (토큰 계약) | PayoutRecord, SettlementDispute | SettlementStatement, SettlementLineItem, SettlementAdjustment, CarryoverAdjustment, StatementStatusHistory |
| PayoutRecord | 지급·회수 완료 기록 | SettlementStatement, IdentityAccess (토큰 계약) | - | PayoutRecord |
| SettlementDispute | 이의 제기·처리 | SettlementStatement, IdentityAccess (토큰 계약) | - | Dispute |

## 엔티티 소유

| Entity | Owning Component | Identifier | Attributes | References |
|---|---|---|---|---|
| Host | AccommodationCatalog | id | businessName, businessContact | - |
| Accommodation | AccommodationCatalog | id | name, location, hostId | Host |
| RoomType | AccommodationCatalog | id | name, capacity, pricePerNight, accommodationId | Accommodation |
| ActualRoom | AccommodationCatalog | id | roomNumber, floor, roomTypeId | RoomType |
| Room | Inventory | id | date, status, roomTypeId, reservationId | RoomType, Reservation |
| RoomTypeStock | Inventory | roomTypeId+date | stock | RoomType |
| User | IdentityAccess | id | userIdentifier, password, nickname, phoneNumber | - |
| HostCredential (신규) | IdentityAccess | id | loginId, passwordHash, hostId, status | Host |
| AdminUser (신규) | IdentityAccess | id | loginId, passwordHash, name | - |
| Reservation | Reservation | id | checkIn, checkOut, guestCount, totalPrice, status, cancelType(신규), accommodationId(신규), hostId(신규), userId, roomTypeId, version, createdAt, updatedAt | User, RoomType, Accommodation, Host |
| Payment | Payment | id | amount, status, paidAt, reservationId, createdAt(신규), updatedAt(신규) | Reservation |
| PaymentAttempt (신규) | Payment | id | requestedAmount, result, failureReason, attemptedAt, reservationId | Reservation |
| PaymentCancel | Payment | id | refundAmount, canceledAt, reason, cancelType(신규), paymentId | Payment |
| SettlementEvent (신규) | SettlementOutbox | eventId | sequence, eventType, aggregateType, aggregateId, reservationId, paymentId, refundId, previousStatus, newStatus, cause, occurredAt, attributionStatus, payload | - |
| CommissionRateVersion (신규) | CommissionPolicy | id | rate, effectiveFrom, createdBy, createdAt | AdminUser |
| SourceTransaction (신규) | SourceTransactionIngestion | reservationId | paymentId, accommodationId, hostId, checkOutDate, paidAmount, paidAt, refundedAmountTotal, appliedRateVersionId, appliedRate, origin, lastEventSequence | Reservation, Payment, CommissionRateVersion |
| SourceRefund (신규) | SourceTransactionIngestion | refundId | reservationId, paymentId, refundAmount, canceledAt, eventId | PaymentCancel, SourceTransaction |
| AttributionReview (신규) | SourceTransactionIngestion | id | reservationId, eventId, reason, status, resolvedHostId, resolvedAccommodationId, resolvedAmount, resolvedBy, resolvedAt | SettlementEvent, AdminUser |
| IngestionCheckpoint (신규) | SourceTransactionIngestion | consumerName | lastPosition, updatedAt | - |
| ProcessedEvent (신규) | SourceTransactionIngestion | eventId | sequence, processedAt | SettlementEvent |
| SettlementStatement (신규) | SettlementStatement | id (유일 키: accommodationId+hostId+targetMonth) | accommodationId, hostId, targetMonth, status, lineTotal, adjustmentTotal, totalAmount, payoutDueDate, confirmedAt, confirmedBy, version | Accommodation, Host, AdminUser |
| SettlementLineItem (신규) | SettlementStatement | id | statementId, reservationId, paymentId, checkOutDate, paidAmount, refundAmountTotal, appliedRate, appliedRateVersionId, commission, payoutAmount | SourceTransaction |
| SettlementAdjustment (신규) | SettlementStatement | id (유일 키: sourceType+sourceId) | statementId, adjustmentType, amount, reason, sourceType, sourceId, previousPayoutAmount, recalculatedPayoutAmount, carriedFromStatementId, createdAt, createdBy | SettlementStatement, SourceRefund |
| CarryoverAdjustment (신규) | SettlementStatement | id (유일 키: sourceType+sourceId) | accommodationId, hostId, amount, reason, sourceType, sourceId, originStatementId, appliedStatementId, createdAt | SettlementStatement |
| StatementStatusHistory (신규) | SettlementStatement | id | statementId, fromStatus, toStatus, totalAmountAtChange, actorType, actorId, changedAt | SettlementStatement |
| PayoutRecord (신규) | PayoutRecord | id | statementId, recordType, processedAmount, recordedAt, recordedBy, memo | SettlementStatement, AdminUser |
| Dispute (신규) | SettlementDispute | id | statementId, hostId, content, status, submittedAt, decidedBy, decidedAt, decisionReason, adjustmentId | SettlementStatement, SettlementAdjustment, Host, AdminUser |

## 외부 의존성

| Component | Dependency | Kind | Purpose |
|---|---|---|---|
| AccommodationCatalog, Inventory, IdentityAccess, Reservation, Payment, SettlementOutbox | MySQL (기존 서비스 스키마) | database | 기존 도메인 데이터와 아웃박스 저장 |
| Inventory | Redis (Redisson) | cache | 객실 단위 분산 잠금 |
| IdentityAccess | Redis | cache | 토큰 블랙리스트 |
| ReservationExpiry | Spring Batch 스케줄러 | other | 5분 주기 실행 |
| SettlementBackfill | MySQL (기존 서비스 스키마) | database | 기존 예약·결제 조회와 아웃박스 기록 |
| CommissionPolicy, SourceTransactionIngestion, SettlementStatement, PayoutRecord, SettlementDispute | MySQL (정산 전용 스키마) | database | 정산 데이터 저장 |
| SourceTransactionIngestion | MySQL (기존 서비스 스키마, 아웃박스 테이블 읽기 전용) | database | 정산 사건 조회 |
| SettlementStatement | 스케줄러 (정산 서비스 내부) | other | 월 초안 생성, 확정 후 환불 조정 반영 |

## 정산서 상태 (도메인 정책)

```mermaid
stateDiagram-v2
    [*] --> 초안
    초안 --> 지급대기: 확정, 합계 > 0
    초안 --> 회수대기: 확정, 합계 < 0
    초안 --> 처리불필요: 확정, 합계 = 0
    지급대기 --> 회수대기: 조정 후 합계 < 0
    지급대기 --> 처리불필요: 조정 후 합계 = 0
    회수대기 --> 지급대기: 조정 후 합계 > 0
    회수대기 --> 처리불필요: 조정 후 합계 = 0
    처리불필요 --> 지급대기: 조정 후 합계 > 0
    처리불필요 --> 회수대기: 조정 후 합계 < 0
    지급대기 --> 지급완료: 지급 완료 기록
    회수대기 --> 회수완료: 회수 완료 기록
    지급완료 --> [*]
    회수완료 --> [*]
```

<!-- Text fallback: 초안은 확정 시 합계의 부호에 따라 지급 대기(양수), 회수 대기(음수), 처리 불필요(0원)로 간다. 이 세 상태는 처리되지 않은 상태로, 조정으로 부호가 바뀌면 서로 오간다. 지급 대기에서만 지급 완료로, 회수 대기에서만 회수 완료로 간다. 지급 완료와 회수 완료 후의 조정은 다음 정산서로 이월된다. -->

## 근거 (Rationale)

| Component | 별도 컴포넌트인 이유 |
|---|---|
| AccommodationCatalog | 숙소 소유 관계를 정하는 원천입니다. 이번 작업에서 등록 로직은 바꾸지 않으며, 다른 컴포넌트와 변경 속도가 다릅니다. |
| Inventory | 객실·재고 점유는 예약과 별도의 동시성 규칙(잠금, 음수 방지)을 가집니다. 예약·취소·만료 세 곳에서 함께 씁니다. |
| IdentityAccess | 인증·권한은 고객·호스트·관리자, Spring과 Python에 걸친 공통 관심사입니다. 토큰 계약을 한 곳이 정의해야 합니다. |
| Reservation | 예약 상태 전이와 귀속 고정은 정산 대상을 판단하는 원천 규칙입니다. |
| Payment | 결제·환불은 금액의 원천입니다. 원자성 규칙(FR1)이 있어 예약과 변경 이유가 다릅니다. |
| ReservationExpiry | 시간에 따라 실행되는 배치입니다. 생명주기와 실패 처리가 요청 기반 흐름과 다릅니다. |
| SettlementBackfill | 운영 시작 때 한 번만 실행하는 작업입니다. 평상시 쓰기 경로와 생명주기가 달라 따로 둡니다. 초기 반영도 아웃박스를 거치게 해서, 정산 서비스가 기존 테이블을 직접 읽지 않게 합니다. |
| SettlementOutbox | Spring과 Python 사이의 유일한 데이터 경계입니다. 기록 형식이 서비스 간 계약이라 따로 관리합니다. |
| CommissionPolicy | 수수료율은 관리자가 바꾸는 정책 데이터입니다. 버전 불변성 규칙을 가지며 정산 계산보다 변경 빈도가 낮습니다. |
| SourceTransactionIngestion | 외부 사건을 내부 모델로 옮기는 변환 경계(Anti-Corruption Layer)입니다. 멱등 수집, 대사, 귀속 확인을 책임지므로 원천 형식이 바뀌어도 정산 계산 규칙이 흔들리지 않습니다. |
| SettlementStatement | 정산서와 항목·조정·이월은 "확정 후 불변, 조정만 추가, 부호 기반 상태"라는 불변식을 함께 지켜야 하는 하나의 집합체입니다. 트랜잭션도 이 컴포넌트가 소유합니다. |
| PayoutRecord | 지급 기록은 관리자가 외부에서 처리한 업무의 결과를 남깁니다. 계산 규칙과 독립적으로 바뀌고, 나중에 실제 송금 연동으로 대체될 수 있는 경계입니다. |
| SettlementDispute | 이의 처리는 운영자와 관리자 사이의 별도 워크플로이고, 우선순위(Should)와 구현 시점이 다릅니다. |

### 검토한 분해 대안 (Alternatives Rejected)

- **선택안 (Q10 A): 정산 서비스를 책임별 5개 컴포넌트로 분해**
  - 장점: 정산서 집합체가 계산과 불변식에 집중합니다. 지급·이의 기능은 나중에 따로 확장하거나 대체할 수 있습니다.
  - 단점: 컴포넌트 사이의 호출이 늘어납니다.
  - 되돌리기: 같은 서비스 안의 모듈 경계라 쉽습니다.
- **거절안 (Q10 B): 3개로 단순화(수수료율, 수집, 정산)**
  - 거절 이유: 정산 컴포넌트가 계산·확정·지급·이의를 모두 떠안아 변경 이유가 섞입니다. Should인 이의 기능을 Must 흐름과 분리해 일정을 잡기도 어렵습니다.
- **거절안: 초기 반영을 정산 서비스가 기존 테이블에서 직접 읽어 수행**
  - 거절 이유: 정산 서비스가 기존 스키마에 묶이고(ADR-003의 거절 이유와 같음), 평상시와 다른 경로로 데이터가 들어와 대사가 둘로 나뉩니다.
- 서비스 형태, 저장소, 연동 방식의 대안은 `decisions.md`의 ADR-001~ADR-003에 있습니다.

## 현 단계에서 확정한 도메인 정책과 후속 단계 결정 사항

| 구분 | 항목 | 내용 | 근거 |
|---|---|---|---|
| 확정 정책 | 정산서 식별 단위 | (숙소, 귀속 호스트, 월) | FR14.1, ADR-011 |
| 확정 정책 | 귀속과 권한 | 예약 생성 시점의 호스트로 귀속한다. 운영자 권한은 정산서의 귀속 호스트로 판단한다. | FR5.1, FR11.3 |
| 확정 정책 | 조정 금액과 멱등 | 재계산 지급액 − 직전 반영 지급액으로 계산한다. (원인 유형, 원인 ID)로 유일하며, 환불은 환불 기록 ID 단위다. | FR18.3, FR18.4, ADR-012 |
| 확정 정책 | 상태 모델 | 단일 금전 의무 모델로, 부호에 따라 지급 대기·회수 대기·처리 불필요가 된다. 별도 처리 중 상태는 없다. | FR19.1, FR19.5 |
| 확정 정책 | 조정 반영 위치 | 처리되지 않은 상태면 그 정산서에, 처리 완료 후면 다음 정산서에 반영한다. 다음 정산서가 없으면 조정만 있는 정산서를 만든다. | FR18.2, FR18.5, ADR-014 |
| 확정 정책 | 초기 반영 범위 | 운영 시작 월 이후 체크아웃하는 예약만 대상이다. 복원이 불확실하면 귀속 확인 목록으로 보내고 관리자가 지정한다. 현재 코드에는 숙소 소유를 바꾸는 경로가 없어 대부분 복원할 수 있을 것으로 보지만, 이력으로 증명할 수 없는 경우는 확인 대상으로 둔다. | FR23, ADR-013 |
| 확정 정책 | 트랜잭션 소유 | 정산서 변경(조정, 상태 전이, 완료 기록)은 SettlementStatement가 정산서 단위 트랜잭션으로 소유한다. | ADR-014 |
| Contract Design | 아웃박스 누락 방지(필수) | 순번 발급 방식과 늦게 커밋된 사건이 소비자에게 보이도록 보장하는 방식, 순번 빈틈 감지·재확인 방법 | ADR-003, NFR7 |
| Contract Design | 사건 형식 | 사건 유형 목록, 필드, 초기 반영 사건의 귀속 상태 표시 형식, 버전 정책 | ADR-003 |
| Contract Design | 토큰 계약 | 서명 방식(대칭·비대칭), 클레임, 만료 시간, 키 교체 절차 | ADR-005 |
| Contract Design | 정산 API | 관리자·운영자 API 경로, 요청·응답, 오류 코드 | FR17, FR19~FR21 |
| Functional Design | 확정 시 미반영 사건 처리 | 확정을 막을지, 경고만 할지 | NFR7, 요구사항 리뷰 R-02 |
| Functional Design | 늦게 발견된 정산 대상 거래 | 확정 후 발견된 거래를 다음 정산서에 어떤 항목으로 넣을지 | 요구사항 리뷰 R-02 |
| Functional Design | 확정 기한 초과 시 동작 | 확정 기한을 넘겼을 때 시스템이 무엇을 하는지 | 요구사항 리뷰 R-04 |
| Functional Design | 엔티티 스키마 | 필드 타입, 제약, 인덱스, 잠금 방식 | 이 문서 전반 |
| Delivery Planning | 운영 시작 월과 초기 반영 절차 | 구체 날짜, 실행 순서, 검증 절차 | FR23, OQ6 |
