# 코드 품질 평가

이 평가는 코드를 읽어서 얻은 결과이며, 빌드·테스트·애플리케이션은 실행하지 않았다. "검증 필요"로 표시한 항목은 실행으로 확인해야 하는 추론이다.

## 요약 등급

| 항목 | 등급 | 근거 |
|---|---|---|
| 명명 명확성 | 양호 | 기능 단위 패키지, 의미 있는 클래스명. 일부 DTO 필드 대문자 시작(`AccommodationId`) |
| 함수 크기 | 보통 | `ReservationService.reserveRoom` 약 70줄, `RoomService.createAccommodation` 약 50줄 |
| 오류 처리 | 보통 | `YeogiException`/`ErrorType` 일관 사용. 그러나 트랜잭션 부재로 실패 시 부분 반영, 배치 Writer 예외 삼킴, 오류코드 중복 |
| 테스트 존재 | 미흡 | 핵심 경로(예약·결제·취소·배치) 테스트 0건 |
| 중복 | 보통 | 리포지토리 인터페이스·Room/재고 생성 로직이 host와 batch에 중복 |
| 죽은 코드 | 보통 | `PaymentCancel`(미사용), `RoomInsertItem`, `ActualRoomProjection`(빈 인터페이스), 주석 처리된 Runner 2개, `ScrollResponse` 미사용, `findByStatusAndUpdatedAtBefore` 미사용 |

## 테스트 커버리지

| 모듈 | 테스트 | 내용 |
|---|---|---|
| yeogi-common | `YeogiCommonApplicationTests` | `contextLoads`만 (DB 필요) |
| yeogi-customer | `YeogiCustomerApplicationTests` | `contextLoads`만 (DB·Redis 필요) |
| yeogi-admin | `YeogiAdminApplicationTests`, `TermServiceTest` | contextLoads + Mockito 단위 테스트 3건 |
| yeogi-host | 없음 | - |
| yeogi-batch | 없음 | `spring-batch-test` 의존만 존재 |

- 커버리지 도구 미설정, 커버리지 측정 불가.
- `TermServiceTest.updateTermContent_OptimisticLocking`은 모의 객체로 예외를 강제 주입하는 구조라 실제 낙관적 락 동작을 검증하지 않는다.
- 동시성(분산락·낙관적 락) 통합 테스트 없음.

## 린트·CI/CD·문서

- 린터/포매터 없음. SonarCloud는 `continue-on-error: true`라 품질 게이트 역할을 하지 않는다.
- CI(`main.yml`): 모듈 빌드(`-x test`) 후 `./gradlew test` 실행. contextLoads 테스트는 실제 DB 연결이 필요하다. 마지막 단계 `docker-compose -f docker-compose.yml build`는 저장소에 없는 파일을 참조한다(저장소에는 `compose.yaml`만 있음).
- `ArrayList.removeFirst()`(Java 21 API)를 Java 17 툴체인에서 사용(`RoomGenerationJobConfig.java:58,113,162`) - 빌드 실패 가능, 검증 필요.
- 문서: README는 템플릿 제목 1줄, 아키텍처·API 문서 없음.

## 기술 부채 (일반)

| 위치 | 내용 |
|---|---|
| `yeogi-customer/.../auth/JwtTokenProvider.java:13` | JWT 비밀키 하드코딩 `TEMP_SECRET_KEY` |
| `yeogi-customer/.../auth/AuthService.java:32` | 평문 비밀번호 비교, 저장도 평문(`UserMapper.from`) |
| `yeogi-customer/.../security/SecurityConfig.java:28` | `/api/**` 전체 `permitAll` |
| `yeogi-customer/.../security/JwtAuthenticationFilter.java:28-30` | `/api/users`만 토큰 해석, 블랙리스트 미확인 |
| `yeogi-customer/.../auth/AuthService.java:49,67` | 로그아웃은 액세스 토큰을 블랙리스트에 넣고, 갱신 시에는 리프레시 토큰을 검사 → 로그아웃 후에도 갱신 가능 |
| `yeogi-customer/.../auth/dto/LoginResponse.java` | `User` 엔티티(비밀번호 포함)를 응답으로 노출 |
| `yeogi-customer/.../user/UserService.java:75,80,164` | `System.out.println`, 인증코드 응답 노출 |
| `yeogi-customer/.../config/RedissonConfig.java:15` | Redis 주소 하드코딩 |
| `yeogi-customer/.../room/RoomRepository.java:11` | `JpaRepository<Room, Long>`인데 `Room.id`는 `String` |
| `yeogi-common/.../exception/ErrorType.java:38-45` | 오류코드 `r0001`~`r0003` 중복 |
| `yeogi-batch/.../room/RoomGenerationJobConfig.java:87` | 같은 `Stream`에 `findFirst()` 반복 → 두 번째 호출에서 `IllegalStateException` 예상, Stream 쿼리가 트랜잭션 밖 |
| 각 `application.yaml` | `ddl-auto: update`, 마이그레이션 도구 없음 |
| 서비스 계층 전체 | `@Transactional` 0건 (main 코드 중 `RoomQueryTestRunner`의 비활성 1건 제외) |

## 정산 관련 갭과 위험

정산(플랫폼 수수료 계산, 운영자 지급액, 정산 내역 관리)의 정확성·일관성에 영향을 주는 기존 코드의 사실을 정리했다. 각 항목은 **관찰 → 정산 영향 → 보완 후보**이며, 보완 후보는 결정이 아니라 다음 단계에서 검토할 선택지다.

### A. 데이터 존재 여부

| # | 관찰 (파일 근거) | 정산 영향 | 보완 후보 |
|---|---|---|---|
| A1 | 결제취소 시 `PaymentCancel`을 생성하지 않음. 엔티티만 있고 리포지토리·생성 코드 없음 (`yeogi-common/.../room/PaymentCancel.java`, `yeogi-customer/.../payment/PaymentService.java:74-109`) | 환불 금액·취소 시각·사유가 없어 환불 차감 정산 불가 | 취소 흐름에서 `PaymentCancel` 기록 |
| A2 | 고객 결제취소와 배치 만료가 모두 `ReservationStatus.CANCELED` (`PaymentService.java:88`, `yeogi-batch/.../reservation/ReservationExpireJobConfig.java:83`) | 결제 후 취소(환불 대상)와 미결제 만료(정산 대상 아님)를 예약 상태만으로 구분 불가. `payment.status`로 간접 구분만 가능 | 취소 유형 구분 상태/필드 |
| A3 | 숙박 완료·체크아웃 상태 없음 (`yeogi-common/.../room/enums/ReservationStatus.java`) | 정산 확정 시점(예: 체크아웃 후 N일)을 상태로 판단 불가, `checkOut` 날짜로만 추정 가능 | 완료 상태 또는 확정 기준 정의 |
| A4 | `Host`에 `businessName`, `businessContact`만 있음. 계좌·사업자번호·수수료율 없음, `host_id` 수동 할당, `User`와 무관 (`yeogi-common/.../user/Host.java`) | 지급 대상·지급 수단·호스트별 수수료율 정보 없음 | 정산용 호스트 속성(별도 저장소 포함) |
| A5 | 플랫폼 수수료 개념·정책 코드 없음 | 수수료율, 적용 기준, 변경 이력을 새로 정의해야 함 | 신규 정의 대상 |
| A6 | 예약·결제 상태 변경 이력 없음. 상태는 덮어쓰기, `Reservation.updatedAt`만 존재. `Payment`는 `BaseEntity` 미상속이라 생성/수정 시각 없음 (`Payment.java`) | 특정 시점 기준 재계산·감사 불가, 취소 시각 미보존 | 상태 이력 또는 이벤트 기록 |
| A7 | 예약이 호스트/숙소를 직접 저장하지 않고 `RoomType → Accommodation → Host` 경로로만 연결. `Accommodation.host`는 `@Setter`로 변경 가능 (`Accommodation.java`, `Reservation.java`) | 숙소 소유 호스트가 바뀌면 과거 예약의 귀속 호스트가 바뀜 | 예약 시점 호스트/숙소 스냅샷 |
| A8 | 취소·만료 시 `Room.reservation`을 `null`로 해제 (`PaymentService.java:103-106`, `ReservationExpireJobConfig.java:88-91`) | 취소된 예약이 점유했던 객실 내역 소실(정산 금액엔 직접 영향 작음) | 해제 대신 이력 보존 검토 |

### B. 데이터 신뢰성

| # | 관찰 (파일 근거) | 정산 영향 | 보완 후보 |
|---|---|---|---|
| B1 | `cancelPayment()`에 `@Transactional`과 `save` 호출이 없음. 엔티티 필드만 변경 (`PaymentService.java:74-109`) | 취소가 DB에 반영되지 않을 가능성이 높음(검증 필요). 반영되지 않으면 고객은 취소 응답을 받았는데 정산은 결제 완료로 집계 | 트랜잭션 경계 + 영속 확인 테스트 |
| B2 | `pay()`에서 예약 `RESERVED` 저장과 결제 `COMPLETED` 저장이 별도 트랜잭션 (`PaymentService.java:50-64`) | 두 번째 저장 실패 시 결제 없는 `RESERVED` 예약 발생 | 단일 트랜잭션화 |
| B3 | 금액 불일치 시 같은 예약에 `FAILED` 결제 행 저장, 관계는 `@OneToOne` (`PaymentService.java:38-47`, `Payment.java`, `Reservation.java`) | 한 예약에 결제 행이 여러 개 생길 수 있으나 매핑은 1:1. Hibernate가 `reservation_id`에 유니크 제약을 만들면 재결제 실패, 아니면 `reservation.getPayment()`가 모호(검증 필요) | 결제 시도와 확정 결제 분리, 관계 재정의 |
| B4 | `FAILED` 결제에도 `paidAt = now` 기록 (`PaymentService.java:43`) | `paidAt` 기준 집계 시 실패 결제 혼입 위험(상태 필터 필수) | 시각 필드 의미 분리 |
| B5 | 외부 PG 연동 없음. 결제 성공 = 요청 금액이 `totalPrice`와 같음 (`PaymentService.java:38`) | 실제 수납 여부·PG 거래번호·수수료(PG 수수료)를 대조할 근거 없음 | PG 연동 여부는 범위 결정 사항 |
| B6 | 금액 타입 전부 `int`, 통화 필드 없음 (`Payment.amount`, `PaymentCancel.refundAmount`, `Reservation.totalPrice`, `RoomType.pricePerNight`) | 원 단위 정수로는 대개 충분하나, 수수료율(소수) 계산 시 반올림 규칙 정의 필요. 합계 집계는 21억 초과 시 오버플로(Java 측) | 금액 타입·반올림 규칙 정의 |
| B7 | 총액 = 박수 × `pricePerNight`, 결제는 전액 단건 (`ReservationService.java:72-73`) | 단순해서 정산 계산은 쉬움. 부분 환불·할인 등이 생기면 확장 필요 | 현행 유지 가능 |
| B8 | 결제·취소 API에 인증·소유자 검사 없음, `userId`를 바디로 받음 (`SecurityConfig.java:28`, `CreateReservationRequest.java`, `CancelPaymentRequest.java`) | 누구나 임의 예약을 취소할 수 있어 정산 원천 데이터의 신뢰성 저하 | 인증 적용 |

### C. 동시성·배치

| # | 관찰 (파일 근거) | 정산 영향 | 보완 후보 |
|---|---|---|---|
| C1 | `Reservation.@Version` 낙관적 락. 결제 시 충돌하면 `CONCURRENT_RESERVATION_CONFLICT` (`Reservation.java`, `PaymentService.java:51-55`) | 결제↔만료 동시 갱신 중 하나만 성공하는 보호는 있음 | 유지 |
| C2 | 예약 분산락이 Room 조회 이후에 걸리고, 락 안 변경은 락 해제 후 `save` 때 flush (`ReservationService.java:42-94`) | 이중 예약·재고 불일치 가능성 → 정산 대상 예약 수/금액과 실제 객실 판매가 어긋날 수 있음 | 락 범위와 트랜잭션 정렬 |
| C3 | 재고 차감에 음수 방지 없음 (`ReservationService.java:66`) | 초과 판매 가능 | 검사 추가 |
| C4 | 만료 배치가 `updatedAt < now - 15분` 기준, Reader는 `@StepScope` 없는 싱글턴으로 컨텍스트 초기화 시 조회 (`ReservationExpireJobConfig.java:60-76`) | 결제 직전 다른 갱신이 있으면 만료 시점이 밀림. 앱이 오래 떠 있어도 재실행되지 않음 | 기준 시각·스코프 재검토 |
| C5 | 만료 배치는 기동 시 1회 실행, 스케줄 없음 (`ReservationExpireJobRunner.java`) | 운영 중 만료가 주기적으로 일어나지 않을 수 있음 → `PENDING` 잔존 | 실행 주기 정의 |
| C6 | Writer가 예외를 `log.error`로 삼킴, 같은 chunk에서 재고 증가가 저장 전에 수행 (`ReservationExpireJobConfig.java:99-122`) | 낙관적 락 충돌 시 chunk 롤백 범위 불명확(검증 필요). 실패 건 재처리 수단 없음 | 실패 처리 정책 |
| C7 | 만료 배치는 연결된 `Payment`(예: `FAILED` 행)를 갱신하지 않음 | 결제 상태와 예약 상태 조합 해석 규칙이 필요 | 정산 집계 조건 명시 |

### D. 구조·운영

| # | 관찰 (파일 근거) | 정산 영향 | 보완 후보 |
|---|---|---|---|
| D1 | 스키마는 `ddl-auto: update`로 자동 생성, 마이그레이션 없음 (각 `application.yaml`) | Python 정산 서비스가 DB를 읽는다면 엔티티 변경이 예고 없이 계약을 바꿈 | 스키마 관리 방식 결정 |
| D2 | 앱 간 통합은 공유 DB뿐, 이벤트·조회 API 없음 (`api-documentation.md` 참조) | 연동 방식(미정)에 따라 신규 출력 지점(조회 API, 이벤트, 뷰 등)이 필요 | 연동 방식 결정 시 검토 |
| D3 | 예약·결제·취소·배치 테스트 0건 | 기존 흐름을 수정하면 회귀를 잡을 안전망이 없음. 브라운필드 테스트 베이스라인이 사실상 contextLoads뿐 | 수정 전 특성 테스트 |
| D4 | 호스트 인증·호스트 생성 API 없음 (`yeogi-host`에 보안 설정 없음) | 호스트가 정산 내역을 조회하는 기능의 전제 조건 부재 | 범위 결정 사항 |
| D5 | 오류코드 중복 `r0001`~`r0003` (`ErrorType.java:38-45`) | 정산 서비스가 기존 API 오류를 코드로 판별하면 오판 | 코드 정리 |

### 정산 원천 데이터로 현재 신뢰할 수 있는 것

- `Reservation.totalPrice`(예약 시점 스냅샷), `checkIn/checkOut`, `createdAt`
- `Payment.status = COMPLETED`인 행의 `amount`와 `paidAt` (단 B1·B2·B3 확인 전까지는 조건부)
- `RoomType → Accommodation → Host` 연결(단 A7의 변경 가능성 유의)

### 현재 신뢰할 수 없거나 존재하지 않는 것

- 환불 금액·취소 시각(A1), 취소 유형(A2), 정산 확정 시점(A3), 지급 정보·수수료율(A4, A5), 상태 이력(A6)
