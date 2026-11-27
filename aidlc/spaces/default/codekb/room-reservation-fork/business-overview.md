# 비즈니스 개요

## 도메인과 목적

`yeogi`는 숙박(숙소) 예약 플랫폼이다. 코드에서 확인되는 참여자는 세 가지다.

| 참여자 | 코드상 표현 | 사용하는 앱 |
|---|---|---|
| 고객(투숙객) | `User` (`users` 테이블) | `yeogi-customer` |
| 숙소 운영자(호스트) | `Host` (`host` 테이블) | `yeogi-host` |
| 플랫폼 관리자 | 별도 엔티티 없음 | `yeogi-admin` (약관 관리만) |

플랫폼 수수료, 정산, 지급(payout) 개념은 현재 코드에 **존재하지 않는다**. 이번 인텐트(호스트 정산 기능 추가)가 새로 도입하는 영역이다.

## 핵심 기능 (구현 상태 기준)

| 기능 | 구현 위치 | 상태 |
|---|---|---|
| 숙소·객실타입·실객실 등록 | `yeogi-host/.../room/RoomService.java` | 구현됨. 등록 시 오늘~다음 달 말까지 날짜별 `Room`·`RoomTypeStock` 생성 |
| 숙소 검색(페이지/커서), 숙소별 가용 객실타입 조회 | `yeogi-customer/.../room/RoomService.java` | 구현됨 (QueryDSL) |
| 예약 생성 | `yeogi-customer/.../reservation/ReservationService.java` | 구현됨. 상태 `PENDING`, Redisson 분산락 |
| 결제 | `yeogi-customer/.../payment/PaymentService.java#pay` | 부분 구현. 외부 PG 연동 없음, 요청 금액과 `totalPrice` 비교만 수행 |
| 결제 취소(환불) | `PaymentService.java#cancelPayment` | 부분 구현. 상태만 바꾸고 환불 이력(`PaymentCancel`) 미기록, 트랜잭션 없음 |
| 미결제 예약 자동 만료 | `yeogi-batch/.../reservation/ReservationExpireJobConfig.java` | 구현됨. 15분 경과 `PENDING` 예약을 `CANCELED` 처리 |
| 다음 달 객실/재고 생성 | `yeogi-batch/.../room/RoomGenerationJobConfig.java` | 구현됨(결함 의심, code-quality-assessment.md 참조) |
| 회원가입·로그인·토큰 갱신·로그아웃 | `yeogi-customer/.../user`, `auth` | 구현됨 (보안 약점 다수) |
| 약관 등록/버전 갱신, 가입 시 동의 | `yeogi-admin/.../term`, `yeogi-customer/.../user/UserService.java` | 구현됨 |

## 비즈니스 규칙 (코드에서 관찰된 사실)

### 가격과 금액
- 예약 총액 = 숙박일수 × `RoomType.pricePerNight` (`ReservationService.java:72-73`). 할인·세금·수수료·인원 추가요금 없음.
- 총액은 예약 시점에 `Reservation.totalPrice`로 저장되므로, 이후 객실타입 가격이 바뀌어도 예약 금액은 보존된다(스냅샷 역할).
- 모든 금액은 `int`(원 단위로 추정, 통화 필드 없음).
- 한 예약은 날짜별 `Room` 1개씩을 점유한다. 즉 "1 예약 = 1 객실 × N박"이며 다객실 예약은 없다.

### 상태
- `ReservationStatus`: `PENDING`(예약 생성) → `RESERVED`(결제 완료) → `CANCELED`(결제 취소 또는 배치 만료)
- `PaymentStatus`: `COMPLETED`, `FAILED`, `CANCELED`가 쓰이고 `PENDING`은 정의만 있음
- `RoomStatus`: `AVAILABLE` ↔ `RESERVED`
- 숙박 완료(체크아웃), 노쇼, 부분 환불 상태는 없다.

### 결제 규칙
- `PENDING` 예약만 결제 가능, 아니면 `RESERVATION_ALREADY_PAID` (`PaymentService.java:34-36`)
- 요청 금액 ≠ `totalPrice`이면 `FAILED` 결제 행을 저장하고 `RESERVATION_AMOUNT_MISMATCH` (`PaymentService.java:38-48`)
- 성공 시 예약을 `RESERVED`로 바꾸고(낙관적 락), `COMPLETED` 결제를 저장

### 취소 규칙
- `RESERVED` 예약이면서 결제가 `COMPLETED`일 때만 취소 가능 (`PaymentService.java:78-85`)
- 취소 시 결제·예약을 `CANCELED`로, 날짜별 재고 +1, Room을 `AVAILABLE`로 되돌리고 예약 연결 해제
- 환불 금액 계산, 취소 수수료, 취소 가능 기한(체크인 이전 여부 등), 요청자 본인 확인 규칙은 없다. 사실상 "전액 환불 + 언제든 취소"로 동작하도록 작성되어 있으나 환불 금액 자체는 어디에도 저장되지 않는다.

### 만료 규칙
- `PENDING` 상태이고 `updatedAt`이 현재보다 15분 이전인 예약을 `CANCELED`로 바꾸고 재고/Room을 복구 (`ReservationExpireJobConfig.java:63-64`)
- 배치 앱 기동 시 1회 실행. 스케줄러(`@Scheduled`, cron)는 없다.

## 정산 관점 요약

정산은 "어떤 호스트의, 어떤 기간의, 확정된 매출과 환불"을 신뢰성 있게 뽑을 수 있어야 한다. 현재 코드 기준 판단:

| 정산에 필요한 정보 | 존재 여부 | 근거 |
|---|---|---|
| 예약 → 호스트 연결 | 있음(간접) | `Reservation.roomType` → `RoomType.accommodation` → `Accommodation.host` |
| 결제 금액 | 있음 | `Payment.amount` (`int`) |
| 결제 시각 | 있음 | `Payment.paidAt` (FAILED에도 기록됨) |
| 결제 취소 시각 | 없음(정의만) | `PaymentCancel.canceledAt` 미기록 |
| 환불 금액 | 없음(정의만) | `PaymentCancel.refundAmount` 미기록 |
| 취소 원인 구분(고객 취소 vs 미결제 만료) | 없음 | 둘 다 `ReservationStatus.CANCELED` |
| 숙박 완료/정산 확정 시점 | 없음 | 체크아웃 상태 없음, `checkOut` 날짜만 존재 |
| 상태 변경 이력 | 없음 | 상태는 덮어쓰기, 이력 테이블 없음. `Reservation.updatedAt`만 존재 |
| 호스트 지급 정보(계좌, 사업자, 수수료율) | 없음 | `Host`는 `businessName`, `businessContact`만 보유 |
| 플랫폼 수수료 정책 | 없음 | 관련 코드 없음 |
| 결제·취소 데이터의 영속 신뢰성 | 낮음 | 트랜잭션 경계 부재 (code-quality-assessment.md 참조) |

세부 위험과 보완 후보는 `code-quality-assessment.md`의 "정산 관련 갭과 위험" 절에 파일 근거와 함께 정리했다. 이 문서는 관찰된 사실만 기록하며 정산 요구사항을 정의하지 않는다.
