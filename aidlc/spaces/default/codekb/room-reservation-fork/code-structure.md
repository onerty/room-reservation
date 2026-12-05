# 코드 구조 — room-reservation-fork (yeogi)

## 저장소 최상위 배치

```text
./
├── build.gradle, settings.gradle        # 멀티모듈 루트(공통 의존은 subprojects 블록)
├── gradle/wrapper/, gradlew, gradlew.bat # Gradle 8.12.1 래퍼
├── compose.yaml, .env.sample            # 로컬 MySQL 8.4 / Redis 7.4
├── .github/workflows/                   # CI(main.yml), SonarCloud
├── .github/pull_request_template.md
├── docs/reservation-cancellation-spec.md
├── README.md, HELP.md, .vscode/
├── yeogi-common/      # 공유 엔티티·예외·응답·AOP
├── yeogi-customer/    # 고객 API (8083)
├── yeogi-host/        # 호스트 API (8084)
├── yeogi-admin/       # 관리자 API (8082)
└── yeogi-batch/       # 배치 (8085)
```

각 모듈은 표준 Maven 레이아웃(`src/main/java`, `src/main/resources`, `src/test/java`)을 따르고, 루트 패키지는 `com.onerty.yeogi.<module>`입니다. `build/`, 모듈별 `bin/`·`build/`, `.gradle/`은 생성물이라 분석에서 제외했습니다.

## 패키지 구성

패키지는 기능(도메인) 단위로 나뉘고, 각 기능 패키지 안에 Controller/Service/Repository와 `dto` 하위 패키지가 함께 있습니다(계층별 패키지가 아님).

### yeogi-common (`com.onerty.yeogi.common`)

| 패키지 | 내용 |
|--------|------|
| `(root)` | `YeogiCommonApplication` — `@SpringBootApplication` + `@EnableJpaAuditing` |
| `aop` | `@Timed`, `TimeLoggingAspect`, 샘플 `AopTimedSample`, 비활성 `AopTimedSampleRunner` |
| `exception` | `ErrorType`(enum: 코드·HTTP 상태·메시지), `YeogiException`, `GlobalExceptionHandler` |
| `room` | 엔티티 `Accommodation`, `RoomType`, `ActualRoom`, `Room`, `RoomTypeStock`, `RoomTypeDateId`(복합키), `Reservation`, `Payment`, `PaymentCancel` |
| `room.enums` | `ReservationStatus`, `PaymentStatus`, `RoomStatus` |
| `term` | 엔티티 `Term`, enum `TermTitle` |
| `user` | 엔티티 `User`, `Host` |
| `util` | `BaseEntity`(createdAt/updatedAt 감사), `BaseResponse`(success/error), `MessageResponse`, `Checkable` |
| `util.validation` | `ValidationPatterns`(이메일·비밀번호 정규식) |

### yeogi-customer (`com.onerty.yeogi.customer`)

| 패키지 | 내용 |
|--------|------|
| `auth` | `AuthController`, `AuthService`, `JwtTokenProvider`, `JwtUtil`, `dto/*` |
| `security` | `SecurityConfig`, `JwtAuthenticationFilter`, `CustomerUserDetails`, `CustomerUserDetailsService` |
| `config` | `QuerydslConfig`(`JPAQueryFactory`), `RedissonConfig`(`RedissonClient`) |
| `user` | `UserController`, `UserService`, `UserMapper`, `UserRepository`, 엔티티 `Nickname`, `NicknameType`, `NicknameRepository`, `dto/*` |
| `term` | 엔티티 `Agreement`, `AgreementId`, `AgreementRepository`, `TermRepository`, `dto/*` |
| `room` | `RoomController`, `RoomService`(QueryDSL 검색), `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `dto/*` |
| `reservation` | `ReservationController`, `ReservationService`, `ReservationRepository`, `dto/*` |
| `payment` | `PaymentController`, `PaymentService`, `PaymentRepository`, `dto/*` |
| `utils` | `DistributedLockExecutor` |

### yeogi-host (`com.onerty.yeogi.host`)

| 패키지 | 내용 |
|--------|------|
| `room` | `RoomController`, `RoomService`, 저장소 5종(`Accommodation`, `RoomType`, `ActualRoom`, `Room`, `RoomTypeStock`), `RoomTypeCountProjection`, `dto/*` |
| `user` | `HostRepository` |

### yeogi-admin (`com.onerty.yeogi.admin`)

| 패키지 | 내용 |
|--------|------|
| `term` | `TermController`, `TermService`, `TermRepository`, `dto/*`(요청 DTO가 `Checkable` 구현) |

### yeogi-batch (`com.onerty.yeogi.batch`)

| 패키지 | 내용 |
|--------|------|
| `reservation` | `ReservationExpireJobConfig`, `ReservationExpireJobRunner`, `ReservationRepository`(fetch join 쿼리) |
| `room` | `RoomGenerationJobConfig`, `RoomGenerationJobRunner` |
| `room.repository` | 저장소 4종, `RoomTypeCountProjection`, `projections/*` |
| `room.dto` | `RoomInsertItem`(미사용) |
| `room.test` | `RoomQueryTestRunner`(main 소스 안의 실험용 러너, `@Component` 주석 처리) |

## 파일 분류

| 분류 | 개수(대략) | 대표 파일 |
|------|-----------|-----------|
| Model/Entity | 16 (엔티티 13, 임베더블 2, 매핑 상위 클래스 1) | `common/room/*`, `common/user/*`, `common/term/Term.java`, `customer/term/Agreement*.java`, `customer/user/Nickname.java` |
| Enum | 6 | `room/enums/*`, `TermTitle`, `NicknameType` |
| Controller | 8 | `customer/*/…Controller.java`(5), `host/room/RoomController.java`, `admin/term/TermController.java` |
| Service | 8 | `AuthService`, `UserService`, `RoomService`(customer·host), `ReservationService`, `PaymentService`, `TermService` |
| Repository | 21 | 모듈별 Spring Data JPA 인터페이스(중복 정의 다수) |
| DTO / Projection | 36 (DTO 32, Projection 4) | 대부분 Java `record` |
| Configuration | 9 | `SecurityConfig`, `QuerydslConfig`, `RedissonConfig`, 배치 `*JobConfig`, `application.yaml` ×5 |
| Middleware/AOP | 4 | `JwtAuthenticationFilter`, `GlobalExceptionHandler`, `TimeLoggingAspect`, `@Timed` |
| Utility | 5 | `DistributedLockExecutor`, `JwtUtil`, `UserMapper`, `ValidationPatterns`, `BaseResponse` |
| Batch Runner | 3 | `ReservationExpireJobRunner`, `RoomGenerationJobRunner`, `RoomQueryTestRunner` |
| Test | 4 | `*ApplicationTests` ×3, `TermServiceTest` |
| Migration | 0 | 없음(`ddl-auto: update`) |

## 코드 패턴

- **트랜잭션 스크립트**: 서비스 메서드가 저장소에서 엔티티를 읽고 Lombok `@Setter`로 상태를 바꿉니다. 대부분의 엔티티가 `@Setter`, `@Builder`, `@AllArgsConstructor`를 함께 열어 둡니다.
- **선언적 트랜잭션 미사용**: `@Transactional`이 붙은 서비스가 없습니다. 쓰기는 `save()`/`saveAll()` 단위 커밋입니다.
- **DTO는 record**: 요청·응답 DTO가 Java record이며, 일부 요청 DTO가 `Checkable.check()`로 수동 검증합니다(Bean Validation 미사용).
- **응답 래핑**: 컨트롤러는 주로 `new BaseResponse.success<>(...)`를 반환하고, 도메인 오류는 `throw new YeogiException(ErrorType.X)` → `GlobalExceptionHandler`가 변환합니다.
- **복합키**: `RoomTypeStock`은 `@EmbeddedId RoomTypeDateId(roomTypeId, date)`, `Agreement`는 `@EmbeddedId AgreementId(user, title, version)`.
- **분산 락 템플릿**: `DistributedLockExecutor.executeWithLock(key, wait, lease, Supplier)`.
- **배치 리더 수작업 구현**: 익명 `ItemReader`가 목록을 메모리에 미리 적재하거나 스트림을 직접 관리합니다.
- **모듈별 저장소 재정의**: 같은 엔티티에 대한 저장소를 앱 모듈마다 새로 선언합니다(목록은 [component-inventory.md](component-inventory.md)).
