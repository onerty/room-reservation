# U4 엔티티 모델: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서:
> - `inception/units-generation/unit-of-work.md`(U4)
> - `inception/requirements-analysis/requirements.md`(FR3.1, FR3.2, FR4.1, FR5.1, FR8.1, FR8.2, NFR8)
> - `inception/domain-design/decisions.md`(ADR-006, ADR-009, ADR-010, ADR-013, ADR-015)
> - `inception/contract-design/contract-summary.md`(C1~C3, ReservationStatusChanged)
> - `verification/baseline-existing-features.md`(RS1~RS4, 6절)
>
> 이 단계에 배정된 결정은 두 가지입니다(github-tracking.md 구현 단계 실행 기준, 이슈 #5).
> - 예약 컬럼의 타입·제약·인덱스: 이 문서에서 정합니다.
> - 동시 예약 잠금 방식: rules.md BR5에서 정합니다.
>
> 기존 표(`reservation`, `room`, `room_type_stock`, `accommodation`, `host`)는 V1 기준선 그대로입니다. U4는 `reservation`에 열 세 개를 더하는 마이그레이션만 추가합니다(ADR-009). 다른 표의 구조는 바꾸지 않습니다.
> 이 단계는 현 단계에서 정한 도메인 정책과, 후속 단계에서 정할 구현 사항(값, 이름, 클래스 배치)을 나눠 적습니다(project.md Corrections).

```yaml
entities:
  - name: Reservation
    description: 고객의 객실 유형 예약입니다. 숙박일마다 실제 객실(Room) 하나와 날짜별 재고 1을 차지합니다.
    storage: 기존 표 reservation. U4 마이그레이션이 열 3개를 추가합니다.
    attributes:
      - { name: id, logical_type: 64비트 정수, required: true, unique: true, note: 기존 }
      - { name: checkIn, logical_type: 날짜(KST), required: true, note: "기존. 숙박 첫날" }
      - { name: checkOut, logical_type: 날짜(KST), required: true, note: "기존. 퇴실일. 숙박일은 [checkIn, checkOut)" }
      - { name: status, logical_type: 열거, allowed_values: [PENDING, RESERVED, CANCELED], required: true, note: "기존. RESERVED는 결제 완료입니다" }
      - { name: roomType, logical_type: 참조, references: RoomType.id, required: true, note: 기존 }
      - { name: user, logical_type: 참조, references: User.userId, required: true, note: 기존 }
      - { name: totalPrice, logical_type: 32비트 정수(원), required: true, note: "기존. 숙박일 수 × 1박 요금" }
      - { name: guestCount, logical_type: 32비트 정수, required: true, note: "기존(NOT NULL)" }
      - { name: createdAt, logical_type: 시각(UTC, 마이크로초), required: false, note: "기존. 저장 시 자동 기록(ADR-015, 세션 UTC)" }
      - { name: updatedAt, logical_type: 시각(UTC, 마이크로초), required: false, note: "기존. 변경 시 자동 기록" }
      - { name: version, logical_type: 64비트 정수, note: "기존 낙관적 잠금. U6 만료와 결제의 경합 판단에 씁니다(ADR-010)" }
      - name: accommodationId
        logical_type: 참조
        references: Accommodation.id
        required: false
        note: "신규. 예약 시점 숙소 스냅샷(FR5.1). 새 예약에는 항상 있고, 이후 바꾸지 않습니다. U4 이전 행은 비어 있습니다(BR1.3)"
      - name: hostId
        logical_type: 참조
        references: Host.hostId
        required: false
        note: "신규. 예약 시점 숙소 소유 호스트 스냅샷(FR5.1). 새 예약에는 항상 있고, 숙소의 호스트가 바뀌어도 바꾸지 않습니다"
      - name: cancelType
        logical_type: 열거
        allowed_values: [CUSTOMER_CANCEL, UNPAID_EXPIRED]
        required: false
        note: "신규. 취소 원인(FR3.1). status가 CANCELED로 바뀔 때만 함께 정해집니다(BR2.1). U4 이전에 취소된 행은 비어 있습니다(BR2.2)"
    entity_constraints:
      - "새 예약은 accommodationId·hostId가 모두 있다(BR1.1). DB는 기존 행 때문에 빈 값을 허용한다"
      - "cancelType이 있으면 status는 CANCELED다(BR2.1). 모든 쓰기가 상태 전이 기능을 거치므로 도메인에서 지킨다"
      - "status가 PENDING·RESERVED인 예약은 숙박일마다 Room 하나가 연결되어 있다(BR5.2)"
    indexes:
      - { name: accommodationId 외래 키 인덱스, columns: [accommodationId], purpose: 참조 무결성 }
      - { name: hostId 외래 키 인덱스, columns: [hostId], purpose: 참조 무결성 }
    relationships:
      - { target: Accommodation, cardinality: "Accommodation 1 : Reservation 0..*", direction: "Reservation → Accommodation (스냅샷, 외래 키)" }
      - { target: Host, cardinality: "Host 1 : Reservation 0..*", direction: "Reservation → Host (스냅샷, 외래 키)" }
      - { target: Room, cardinality: "Reservation 1 : Room 0..* (숙박일 수만큼)", direction: "Room → Reservation (기존)" }

  - name: RoomTypeStock
    description: 객실 유형의 날짜별 남은 재고입니다. 구조는 기존 그대로입니다.
    storage: 기존 표 room_type_stock (기본 키 date, room_type_id)
    attributes:
      - { name: roomTypeId, logical_type: 참조, required: true, note: 기존 }
      - { name: date, logical_type: 날짜(KST), required: true, note: 기존 }
      - { name: stock, logical_type: 32비트 정수, required: true, min: 0, note: "기존. U4부터 0 미만이 되는 차감을 거부합니다(BR5.3)" }
    entity_constraints:
      - "차감은 stock ≥ 1일 때만 한다(FR8.2). DB 검사 제약은 두지 않는다(BR5.3 근거)"
    relationships:
      - { target: RoomType, cardinality: "RoomType 1 : RoomTypeStock 0..*", direction: "기존" }

  - name: Room
    description: 객실 유형의 날짜별 실제 객실 행입니다. 한 행은 한 날짜의 객실 하나이고, 예약 하나에만 배정됩니다. 구조는 기존 그대로입니다.
    storage: 기존 표 room
    attributes:
      - { name: id, logical_type: 문자열, required: true, unique: true, note: 기존 }
      - { name: roomType, logical_type: 참조, required: true, note: 기존 }
      - { name: date, logical_type: 날짜(KST), required: true, note: 기존 }
      - { name: status, logical_type: 열거, allowed_values: [AVAILABLE, RESERVED], required: true, note: 기존 }
      - { name: reservation, logical_type: 참조, references: Reservation.id, required: false, note: "기존. RESERVED일 때만 있음" }
    entity_constraints:
      - "AVAILABLE이고 reservation이 비어 있는 행만 배정한다(FR8.1, BR5.3)"
      - "해제하면 AVAILABLE, reservation 비움(BR4.3)"
```

## 요약

- 새 표는 없습니다. `reservation`에 세 열을 더합니다:
  - `accommodationId`·`hostId`: 예약 시점 귀속 스냅샷(FR5.1)
  - `cancelType`: 취소 원인(FR3.1)
- 숙박 완료는 저장하지 않습니다. 결제 완료 상태와 체크아웃 날짜로 판단합니다(ADR-006, rules.md BR3).
- 재고와 객실 표는 구조를 바꾸지 않습니다. 대신 배정·차감 방식을 바로잡아 이중 배정과 음수 재고를 막습니다(rules.md BR5).

## 물리 타입 (Code Generation이 따름)

| 열 | 타입 | 빈 값 | 제약 | 근거 |
|---|---|---|---|---|
| `reservation.accommodation_id` | `bigint` | 허용 | 외래 키 → `accommodation(id)`, 외래 키 인덱스 | 기존 행은 비어 있음(BR1.3) |
| `reservation.host_id` | `bigint` | 허용 | 외래 키 → `host(host_id)`, 외래 키 인덱스 | 같음 |
| `reservation.cancel_type` | `enum('CUSTOMER_CANCEL','UNPAID_EXPIRED')` | 허용 | 없음 | 기존 `status` 열과 같은 열거 표현(Hibernate 기준 스키마와 일치) |

- 마이그레이션은 열과 외래 키 추가만 합니다(생성·추가만, 기존 행 값 변경 없음). 외래 키·인덱스 이름은 Code Generation에서 엔티티 매핑과 같게 정합니다(U3와 같은 방식).
- 기존 예약 행의 스냅샷과 취소 유형은 채우지 않습니다. 기존 데이터 보정은 사람이 결정할 일이고, 귀속은 초기 반영(U7, ADR-013)이 "확인 필요" 표시와 함께 정합니다.
