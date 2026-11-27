# 컴포넌트 카탈로그: 숙소 운영자 정산 기능

> 근거 문서: `inception/requirements-analysis/requirements.md` (requirements), codekb `architecture.md` (architecture), codekb `component-inventory.md` (component-inventory), `domain-design-questions.md`, `decisions.md`
>
> 이 문서는 논리 컴포넌트(코드로 작성하는 단위)를 정의합니다. 데이터베이스와 스케줄러는 컴포넌트가 아니라 외부 의존성입니다. 배포 단위(어떤 컴포넌트를 어느 앱·서비스에 넣을지)의 최종 구성은 Units Generation에서 확정합니다. 다만 ADR-001에 따라 정산 컴포넌트 5개는 Python 정산 서비스에, 나머지는 기존 Spring 앱에 속한다고 전제합니다.
>
> 엔티티는 소유 컴포넌트, 식별자, 속성 이름, 다른 컴포넌트 참조까지만 적었습니다. 타입·제약·카디널리티는 Functional Design에서 정합니다.

## 컴포넌트 카탈로그 (machine-readable)

```yaml
components:
  # ---------- 기존 Spring 시스템 (보완 대상) ----------
  - name: AccommodationCatalog
    summary: 호스트, 숙소, 객실타입, 물리 객실의 등록과 소유 관계 관리 (기존 host-accommodation, common-domain)
    behaviour: >
      호스트가 숙소·객실타입·물리 객실을 등록한다. 숙소는 정확히 한 호스트에 속한다.
      다른 컴포넌트에 숙소 ID로 소유 호스트 ID를 알려 준다(예약 시점 귀속 스냅샷과 운영자 권한 판단에 사용).
      이번 범위에서 등록 로직 자체는 바꾸지 않는다.
    responsibilities:
      - 호스트·숙소·객실타입·물리 객실 정보의 소유
      - 숙소 ID로 소유 호스트 ID 조회 제공
    depends_on: []
    dependents:
      - component: Reservation
        interaction: 예약 생성 시 숙소 ID와 호스트 ID를 스냅샷으로 받음 (FR5)
      - component: IdentityAccess
        interaction: 호스트 계정을 Host와 연결하고, 호스트가 소유한 숙소 목록을 조회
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
            relationship: 각 숙소는 한 호스트에 속함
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
    summary: 고객·호스트·관리자 인증과 공통 JWT 발급, 역할·호스트 ID 기반 권한 정보 제공
    behaviour: >
      고객(기존), 호스트(신규), 관리자(신규) 로그인을 처리하고 공통 서명 키로 JWT를 발급한다.
      토큰에는 주체 유형(고객·호스트·관리자)과 주체 ID, 호스트이면 호스트 ID를 담는다.
      다른 컴포넌트는 토큰을 검증해 본인 확인(FR7)과 소유 숙소 접근 제한(FR11.1), 관리자 권한 확인(FR11.2)을 한다.
      Python 정산 서비스는 같은 키로 토큰을 검증만 하며, 런타임 호출은 하지 않는다(ADR-005).
    responsibilities:
      - 고객·호스트·관리자 로그인과 토큰 발급
      - 호스트 계정과 Host의 연결
      - 토큰 검증 규칙(주체 유형, 호스트 ID)의 정의
    depends_on:
      - component: AccommodationCatalog
        interaction: 호스트 계정을 Host와 연결하고, 호스트가 소유한 숙소 ID를 조회
        style: sync
    dependents:
      - component: Reservation
        interaction: 예약 생성 요청자 본인 확인
      - component: Payment
        interaction: 결제·취소 요청자 본인 확인 (FR7)
      - component: CommissionPolicy
        interaction: 관리자 권한 확인
      - component: SettlementStatement
        interaction: 관리자 권한과 호스트의 숙소 소유 확인
      - component: PayoutRecord
        interaction: 관리자 권한 확인
      - component: SettlementDispute
        interaction: 호스트 본인 확인과 관리자 권한 확인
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
        attributes: [loginId, passwordHash, hostId]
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
      예약 생성 시 객실을 점유하고, 숙소 ID와 호스트 ID를 예약에 직접 저장한다(FR5).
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
        interaction: 객실 점유와 재고 차감
        style: sync
      - component: AccommodationCatalog
        interaction: 숙소 ID와 호스트 ID 스냅샷 조회
        style: sync
      - component: IdentityAccess
        interaction: 요청 고객 확인
        style: sync
      - component: SettlementOutbox
        interaction: 상태 변경 사건 기록 (같은 트랜잭션)
        style: sync
    dependents:
      - component: Payment
        interaction: 결제·취소 시 예약 상태 전이
      - component: ReservationExpiry
        interaction: 미결제 예약 만료 처리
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
      환불 금액은 현행 정책상 결제 금액 전액이지만, 환불 기록은 부분 금액을 담을 수 있다(FR2.2).
      결제·취소는 인증된 고객이 자기 예약에 대해서만 할 수 있다(FR7.1).
    responsibilities:
      - 결제 시도 기록
      - 확정 결제 생성
      - 결제 취소와 환불 기록 생성
    depends_on:
      - component: Reservation
        interaction: 결제 완료·취소 시 예약 상태 전이 (같은 트랜잭션)
        style: sync
      - component: Inventory
        interaction: 취소 시 객실 해제와 재고 복구
        style: sync
      - component: IdentityAccess
        interaction: 요청 고객 본인 확인
        style: sync
      - component: SettlementOutbox
        interaction: 결제 완료·환불 사건 기록 (같은 트랜잭션)
        style: sync
    dependents: []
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
            relationship: 각 환불 기록은 한 확정 결제에 대한 것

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
        interaction: 만료 대상 조회와 상태 전이
        style: sync
      - component: Inventory
        interaction: 객실 해제와 재고 복구
        style: sync
      - component: SettlementOutbox
        interaction: 만료 사건 기록 (같은 트랜잭션)
        style: sync
    dependents: []
    external_dependencies:
      - name: Spring Batch 스케줄러
        kind: other
        purpose: 5분 주기 실행
    entities: []

  - name: SettlementOutbox
    summary: 기존 서비스의 예약·결제 상태 변경을 정산 사건으로 기록하는 아웃박스 (신규, Spring 측)
    behaviour: >
      상태 변경을 일으키는 컴포넌트가 같은 트랜잭션 안에서 사건을 기록하게 하는 기록 수단이다.
      사건은 고유 사건 ID와 단조 증가하는 순번을 가지며, 변경 전·후 상태, 원인, 발생 시각, 정산에 필요한 값(금액, 숙소 ID, 호스트 ID, 체크아웃 날짜 등)을 담는다.
      사건은 수정하거나 삭제하지 않는다. 예약·결제 상태 이력의 원천이기도 하다(FR4.1, ADR-003).
      사건 형식은 정산 서비스와의 계약이며 Contract Design에서 확정한다.
    responsibilities:
      - 정산 사건의 원자적 기록
      - 순번 기반 순차 조회 제공
      - 예약·결제 상태 이력 보존
    depends_on: []
    dependents:
      - component: Reservation
        interaction: 예약 상태 변경 사건 기록
      - component: Payment
        interaction: 결제 완료·환불 사건 기록
      - component: ReservationExpiry
        interaction: 미결제 만료 사건 기록
      - component: SourceTransactionIngestion
        interaction: 마지막으로 처리한 순번 이후의 사건을 순서대로 가져감
    external_dependencies:
      - name: MySQL (기존 서비스 스키마)
        kind: database
        purpose: 아웃박스 테이블 저장
    entities:
      - name: SettlementEvent
        identifier: eventId
        attributes: [sequence, eventType, aggregateType, aggregateId, previousStatus, newStatus, cause, occurredAt, payload]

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
        interaction: 관리자 토큰 검증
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
    summary: 아웃박스 사건을 순서대로 수집해 예약 단위 정산 원천 거래로 반영하고 대사를 제공
    behaviour: >
      마지막으로 처리한 순번 이후의 사건을 순서대로 가져와, 사건 ID 기준으로 한 번만 반영한다(NFR3).
      결제 완료 사건이 오면 예약 단위 원천 거래를 만들고, 결제 완료 시각에 유효한 수수료율 버전을 고정한다(FR13.1).
      환불 사건이 오면 환불 금액과 취소 시각을 반영한다. 미결제 만료 사건은 원천 거래를 만들지 않는다(FR14.4).
      처리 순번(체크포인트)은 사건 반영과 같은 원자적 단위로 저장해, 중단 후 다시 시작해도 누락·중복이 없다.
      원천 사건 건수와 반영 건수의 대사 결과와, 아직 반영되지 않은 사건 여부를 제공한다(NFR7).
    responsibilities:
      - 정산 사건 수집과 멱등 반영
      - 예약 단위 원천 거래 유지
      - 결제 시점 수수료율 고정
      - 미반영 사건 감지와 대사
    depends_on:
      - component: SettlementOutbox
        interaction: 순번 이후 사건을 주기적으로 가져감
        style: async
      - component: CommissionPolicy
        interaction: 결제 완료 시각의 유효 수수료율 조회
        style: sync
    dependents:
      - component: SettlementStatement
        interaction: 정산 대상 원천 거래 조회, 확정 후 환불된 거래 조회, 미반영 사건 여부 확인
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 원천 거래, 처리 순번, 처리 사건 저장
      - name: MySQL (기존 서비스 스키마, 아웃박스 테이블 읽기 전용)
        kind: database
        purpose: 정산 사건 조회
    entities:
      - name: SourceTransaction
        identifier: reservationId
        attributes: [accommodationId, hostId, checkOutDate, paidAmount, paidAt, refundedAmount, canceledAt, appliedRateVersionId, appliedRate, lastEventSequence]
        references:
          - entity: Reservation
            owned_by: Reservation
            relationship: 각 원천 거래는 결제 완료된 예약 한 건을 나타냄 (ID 참조)
          - entity: CommissionRateVersion
            owned_by: CommissionPolicy
            relationship: 각 원천 거래는 결제 시점에 유효한 수수료율 버전 하나를 고정함
      - name: IngestionCheckpoint
        identifier: consumerName
        attributes: [lastSequence, updatedAt]
      - name: ProcessedEvent
        identifier: eventId
        attributes: [sequence, processedAt]
        references:
          - entity: SettlementEvent
            owned_by: SettlementOutbox
            relationship: 각 처리 기록은 아웃박스 사건 하나에 대응 (ID 참조)

  - name: SettlementStatement
    summary: 숙소별 월 정산서의 초안 생성·계산·확정·조정·조회 (정산의 핵심 집합체)
    behaviour: >
      매월 1일 전월분 초안을 숙소별로 만든다(FR16.1). 대상은 그 숙소에 귀속되고 체크아웃 날짜가 대상 월에 속하는 원천 거래다(FR14.2).
      초안 생성 전 취소된 거래는 결제·환불을 함께 적어 0원 항목으로 넣는다(FR14.3).
      수수료는 floor((결제 − 환불) × 적용 수수료율), 지급액은 (결제 − 환불) − 수수료다(FR15).
      같은 숙소·월의 초안 생성은 멱등이며, 초안은 확정 전까지 재생성할 수 있다(FR16.2, FR16.4).
      관리자가 확정하면 정산 항목은 바뀌지 않고, 이후 변경은 조정 항목으로만 추가한다(FR17.2).
      확정 후 환불은 지급 완료 전이면 그 정산서에, 지급 완료 후이면 같은 숙소의 다음 정산서에 지급액만큼 음수 조정으로 반영하며, 환불 한 건당 한 번만 만든다(FR18).
      합계가 음수면 회수 대상으로 표시한다(FR19.4). 상태 전이는 모두 이력으로 남긴다(FR19.3).
      호스트는 자기 숙소의 확정 이후 정산서만, 관리자는 전체를 조회한다(FR20, FR11.1).
    responsibilities:
      - 정산서 초안 생성과 금액 계산
      - 정산서 확정과 상태 전이
      - 확정 후 환불 조정과 이의 승인 조정의 반영
      - 정산서·항목·조정·근거 조회
    depends_on:
      - component: SourceTransactionIngestion
        interaction: 대상 원천 거래, 확정 후 환불 거래, 미반영 사건 여부 조회
        style: sync
      - component: IdentityAccess
        interaction: 관리자·호스트 토큰 검증과 소유 숙소 확인
        style: sync
    dependents:
      - component: PayoutRecord
        interaction: 지급 완료·회수 완료 시 정산서 상태 전이 요청
      - component: SettlementDispute
        interaction: 이의 대상 정산서 상태 확인과 승인 시 조정 항목 추가 요청
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 정산서·항목·조정·상태 이력 저장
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
            relationship: 각 정산서는 한 숙소의 한 달 치 (ID 참조)
          - entity: AdminUser
            owned_by: IdentityAccess
            relationship: 확정한 관리자 한 명을 가리킴
      - name: SettlementLineItem
        identifier: id
        attributes: [statementId, reservationId, checkOutDate, paidAmount, refundAmount, appliedRate, appliedRateVersionId, commission, payoutAmount]
        references:
          - entity: SourceTransaction
            owned_by: SourceTransactionIngestion
            relationship: 각 정산 항목은 원천 거래 한 건에서 만들어짐
      - name: SettlementAdjustment
        identifier: id
        attributes: [statementId, adjustmentType, amount, reason, sourceType, sourceId, createdAt, createdBy]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 각 조정 항목은 한 정산서에 속함
      - name: StatementStatusHistory
        identifier: id
        attributes: [statementId, fromStatus, toStatus, actorType, actorId, changedAt]
        references:
          - entity: SettlementStatement
            owned_by: SettlementStatement
            relationship: 한 정산서의 상태 변경 한 건

  - name: PayoutRecord
    summary: 정산서별 지급 완료·회수 완료 기록 (실제 송금 없음)
    behaviour: >
      관리자만 기록한다. 확정(지급 대기) 정산서에 지급 완료를, 회수 대기 정산서에 회수 완료를 기록한다(FR19.1, FR19.2).
      기록 시각, 기록자, 금액을 남기고, 정산서 상태 전이를 정산서 컴포넌트에 요청한다. 같은 정산서에 같은 종류의 기록은 한 번만 할 수 있다.
    responsibilities:
      - 지급 완료·회수 완료 기록
    depends_on:
      - component: SettlementStatement
        interaction: 기록 가능 상태 확인과 상태 전이 요청
        style: sync
      - component: IdentityAccess
        interaction: 관리자 토큰 검증
        style: sync
    dependents: []
    external_dependencies:
      - name: MySQL (정산 전용 스키마)
        kind: database
        purpose: 지급·회수 기록 저장
    entities:
      - name: PayoutRecord
        identifier: id
        attributes: [statementId, recordType, amount, recordedAt, recordedBy, memo]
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
      호스트는 자기 숙소의, 확정 이후 지급 완료 전인 정산서에만 이의를 제기할 수 있다(FR21.1).
      관리자는 승인하거나 반려하고, 반려 시 사유를 남긴다(FR21.2).
      승인 시 관리자가 입력한 금액과 사유로 그 정산서에 조정 항목을 추가하도록 정산서 컴포넌트에 요청한다(FR21.3).
      승인 시점에 이미 지급 완료되었다면 조정 항목을 추가하지 않고 승인을 거부한다(정산서 상태로 판단).
      제기·처리 과정은 모두 기록한다(FR21.4).
    responsibilities:
      - 이의 제기 접수
      - 이의 승인·반려와 조정 요청
    depends_on:
      - component: SettlementStatement
        interaction: 정산서 상태 확인과 승인 시 조정 항목 추가
        style: sync
      - component: IdentityAccess
        interaction: 호스트 본인 확인과 관리자 권한 확인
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
    end
    subgraph Py["신규 Python 정산 서비스"]
        CP["CommissionPolicy"]
        STI["SourceTransactionIngestion"]
        SS["SettlementStatement"]
        PR["PayoutRecord"]
        SD["SettlementDispute"]
    end
    IA -->|"호스트-숙소 연결 조회"| AC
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
    STI -->|"사건 수집 (async)"| OB
    STI -->|"유효 수수료율"| CP
    CP -->|"관리자 검증"| IA
    SS -->|"원천 거래 조회"| STI
    SS -->|"토큰 검증"| IA
    PR -->|"상태 전이 요청"| SS
    PR -->|"관리자 검증"| IA
    SD -->|"조정 요청"| SS
    SD -->|"토큰 검증"| IA
```

<!-- Text fallback: 기존 Spring 쪽에서는 Reservation, Payment, ReservationExpiry가 Inventory와 SettlementOutbox를 사용하고, Reservation과 IdentityAccess가 AccommodationCatalog를 참조한다. Python 정산 서비스에서는 SourceTransactionIngestion이 SettlementOutbox에서 사건을 비동기로 가져가고 CommissionPolicy에서 수수료율을 조회한다. SettlementStatement는 SourceTransactionIngestion을 조회하고, PayoutRecord와 SettlementDispute는 SettlementStatement에 상태 전이와 조정을 요청한다. 정산 컴포넌트들은 IdentityAccess가 정한 토큰 규칙으로 권한을 검증한다. 순환 의존은 없다. -->

## 컴포넌트 요약

| Component | Purpose | Depends On | Dependents | Entities Owned |
|---|---|---|---|---|
| AccommodationCatalog | 호스트·숙소·객실타입 소유 관계 | - | Reservation, IdentityAccess | Host, Accommodation, RoomType, ActualRoom |
| Inventory | 날짜별 객실·재고 점유·복구 | - | Reservation, Payment, ReservationExpiry | Room, RoomTypeStock |
| IdentityAccess | 고객·호스트·관리자 인증, 공통 JWT | AccommodationCatalog | Reservation, Payment, CommissionPolicy, SettlementStatement, PayoutRecord, SettlementDispute | User, HostCredential, AdminUser |
| Reservation | 예약 상태, 취소 유형, 귀속 고정 | Inventory, AccommodationCatalog, IdentityAccess, SettlementOutbox | Payment, ReservationExpiry | Reservation |
| Payment | 결제 시도·확정 결제·환불 기록 | Reservation, Inventory, IdentityAccess, SettlementOutbox | - | Payment, PaymentAttempt, PaymentCancel |
| ReservationExpiry | 5분 주기 미결제 만료 | Reservation, Inventory, SettlementOutbox | - | - |
| SettlementOutbox | 정산 사건 기록·상태 이력 | - | Reservation, Payment, ReservationExpiry, SourceTransactionIngestion | SettlementEvent |
| CommissionPolicy | 수수료율 버전 관리 | IdentityAccess | SourceTransactionIngestion | CommissionRateVersion |
| SourceTransactionIngestion | 사건 수집, 원천 거래, 대사 | SettlementOutbox, CommissionPolicy | SettlementStatement | SourceTransaction, IngestionCheckpoint, ProcessedEvent |
| SettlementStatement | 정산서 생성·계산·확정·조정·조회 | SourceTransactionIngestion, IdentityAccess | PayoutRecord, SettlementDispute | SettlementStatement, SettlementLineItem, SettlementAdjustment, StatementStatusHistory |
| PayoutRecord | 지급·회수 완료 기록 | SettlementStatement, IdentityAccess | - | PayoutRecord |
| SettlementDispute | 이의 제기·처리 | SettlementStatement, IdentityAccess | - | Dispute |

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
| HostCredential (신규) | IdentityAccess | id | loginId, passwordHash, hostId | Host |
| AdminUser (신규) | IdentityAccess | id | loginId, passwordHash, name | - |
| Reservation | Reservation | id | checkIn, checkOut, guestCount, totalPrice, status, cancelType(신규), accommodationId(신규), hostId(신규), userId, roomTypeId, version, createdAt, updatedAt | User, RoomType, Accommodation, Host |
| Payment | Payment | id | amount, status, paidAt, reservationId, createdAt(신규), updatedAt(신규) | Reservation |
| PaymentAttempt (신규) | Payment | id | requestedAmount, result, failureReason, attemptedAt, reservationId | Reservation |
| PaymentCancel | Payment | id | refundAmount, canceledAt, reason, cancelType(신규), paymentId | Payment |
| SettlementEvent (신규) | SettlementOutbox | eventId | sequence, eventType, aggregateType, aggregateId, previousStatus, newStatus, cause, occurredAt, payload | - |
| CommissionRateVersion (신규) | CommissionPolicy | id | rate, effectiveFrom, createdBy, createdAt | AdminUser |
| SourceTransaction (신규) | SourceTransactionIngestion | reservationId | accommodationId, hostId, checkOutDate, paidAmount, paidAt, refundedAmount, canceledAt, appliedRateVersionId, appliedRate, lastEventSequence | Reservation, CommissionRateVersion |
| IngestionCheckpoint (신규) | SourceTransactionIngestion | consumerName | lastSequence, updatedAt | - |
| ProcessedEvent (신규) | SourceTransactionIngestion | eventId | sequence, processedAt | SettlementEvent |
| SettlementStatement (신규) | SettlementStatement | id | accommodationId, hostId, targetMonth, status, lineTotal, adjustmentTotal, totalAmount, payoutDueDate, confirmedAt, confirmedBy, version | Accommodation, AdminUser |
| SettlementLineItem (신규) | SettlementStatement | id | statementId, reservationId, checkOutDate, paidAmount, refundAmount, appliedRate, appliedRateVersionId, commission, payoutAmount | SourceTransaction |
| SettlementAdjustment (신규) | SettlementStatement | id | statementId, adjustmentType, amount, reason, sourceType, sourceId, createdAt, createdBy | SettlementStatement |
| StatementStatusHistory (신규) | SettlementStatement | id | statementId, fromStatus, toStatus, actorType, actorId, changedAt | SettlementStatement |
| PayoutRecord (신규) | PayoutRecord | id | statementId, recordType, amount, recordedAt, recordedBy, memo | SettlementStatement, AdminUser |
| Dispute (신규) | SettlementDispute | id | statementId, hostId, content, status, submittedAt, decidedBy, decidedAt, decisionReason, adjustmentId | SettlementStatement, SettlementAdjustment, Host, AdminUser |

## 외부 의존성

| Component | Dependency | Kind | Purpose |
|---|---|---|---|
| AccommodationCatalog, Inventory, IdentityAccess, Reservation, Payment, SettlementOutbox | MySQL (기존 서비스 스키마) | database | 기존 도메인 데이터와 아웃박스 저장 |
| Inventory | Redis (Redisson) | cache | 객실 단위 분산 잠금 |
| IdentityAccess | Redis | cache | 토큰 블랙리스트 |
| ReservationExpiry | Spring Batch 스케줄러 | other | 5분 주기 실행 |
| CommissionPolicy, SourceTransactionIngestion, SettlementStatement, PayoutRecord, SettlementDispute | MySQL (정산 전용 스키마) | database | 정산 데이터 저장 |
| SourceTransactionIngestion | MySQL (기존 서비스 스키마, 아웃박스 테이블 읽기 전용) | database | 정산 사건 조회 |
| SettlementStatement | 스케줄러 (정산 서비스 내부) | other | 월 초안 생성, 확정 후 환불 조정 반영 |

## 근거 (Rationale)

| Component | 별도 컴포넌트인 이유 |
|---|---|
| AccommodationCatalog | 숙소 소유 관계를 정하는 원천입니다. 이번 작업에서 등록 로직은 바꾸지 않고, 바뀌는 속도가 다른 컴포넌트와 다릅니다. |
| Inventory | 객실·재고 점유는 예약과 별도의 동시성 규칙(잠금, 음수 방지)을 가집니다. 예약·취소·만료 세 곳에서 함께 씁니다. |
| IdentityAccess | 인증·권한은 고객·호스트·관리자, Spring과 Python에 걸친 공통 관심사입니다. 토큰 규칙을 한 곳이 정의해야 합니다. |
| Reservation | 예약 상태 전이와 귀속 고정은 정산 대상 판단의 원천 규칙입니다. |
| Payment | 결제·환불은 금액의 원천이며, 원자성 규칙(FR1)이 예약과 다른 변경 이유를 가집니다. |
| ReservationExpiry | 시간에 의해 실행되는 배치로, 생명주기와 실패 처리가 요청 기반 흐름과 다릅니다. |
| SettlementOutbox | Spring과 Python 사이의 유일한 데이터 경계입니다. 기록 형식이 서비스 간 계약이라 따로 관리합니다. |
| CommissionPolicy | 수수료율은 관리자가 바꾸는 정책 데이터입니다. 버전 불변성 규칙을 가지며 정산 계산보다 변경 빈도가 낮습니다. |
| SourceTransactionIngestion | 외부 사건을 내부 모델로 옮기는 변환 경계(Anti-Corruption Layer)입니다. 멱등 수집과 대사를 책임지므로, 정산 계산 규칙이 원천 형식 변화에 흔들리지 않습니다. |
| SettlementStatement | 정산서와 항목·조정은 "확정 후 불변, 조정만 추가"라는 불변식을 함께 지켜야 하는 하나의 집합체입니다. |
| PayoutRecord | 지급 기록은 관리자의 외부 업무 결과를 남기는 행위입니다. 계산 규칙과 독립적으로 바뀌고, 나중에 실제 송금 연동으로 대체될 수 있는 경계입니다. |
| SettlementDispute | 이의 처리는 운영자와 관리자 사이의 별도 워크플로이고, 우선순위(Should)와 구현 시점이 다릅니다. |

### 검토한 분해 대안 (Alternatives Rejected)

- **선택안 (Q10 A): 정산 서비스를 책임별 5개 컴포넌트로 분해**
  - 장점: 정산서 집합체가 계산과 불변식에만 집중합니다. 지급·이의는 나중에 따로 확장하거나 대체할 수 있습니다.
  - 단점: 컴포넌트 사이의 호출이 늘어납니다.
  - 되돌리기: 쉽습니다. 같은 서비스 안의 모듈 경계입니다.
- **거절안 (Q10 B): 3개로 단순화(수수료율, 수집, 정산)**
  - 거절 이유: 정산 컴포넌트가 계산, 확정, 지급, 이의를 모두 떠안아 변경 이유가 섞입니다. Should인 이의 기능을 Must 흐름과 떼어 일정을 잡기도 어렵습니다.
- 서비스 형태, 저장소, 연동 방식에 대한 대안은 `decisions.md`의 ADR-001~ADR-003에 있습니다.

## 요구사항 리뷰에서 넘어온 위험 처리 (참고)

Requirements Analysis 승인 때 위험으로 받아들인 지적 사항 중 컴포넌트 경계에 영향을 주는 것은 아래처럼 반영했습니다. 세부 규칙은 Functional Design에서 정합니다.

- 확정 후 늦게 발견된 정산 대상 거래(요구사항 리뷰 R-02): 원천 거래 수집이 "미반영 사건 여부"를 정산서 컴포넌트에 제공하도록 책임을 두었습니다. 확정 후 발견된 거래를 다음 정산서의 조정으로 넣을지, 별도 항목으로 넣을지는 정하지 않았습니다.
- 지급 완료 후 이의 승인 경합(요구사항 리뷰 R-01 일부): 정산서 상태를 보고 승인을 거부하도록 SettlementDispute의 동작에 적었습니다. 회수 대기·회수 완료 상태의 조정 규칙은 정하지 않았습니다.
