# 코드 구조

## 저장소 최상위

```
./
├── build.gradle            # 루트: subprojects 공통 플러그인·의존성
├── settings.gradle         # rootProject 'yeogi', 5개 모듈 include
├── compose.yaml            # mysql:latest, redis:latest (개발용, docker compose 지원은 각 앱에서 disabled)
├── .env.sample             # DB_URL, DB_USERNAME, DB_PASSWORD
├── .github/workflows/      # main.yml(CI), sonarcloud-analyze.yml
├── gradle/wrapper/         # Gradle 8.12.1
├── yeogi-common/
├── yeogi-customer/
├── yeogi-host/
├── yeogi-admin/
└── yeogi-batch/
```

모든 모듈의 Java 루트 패키지는 `com.onerty.yeogi.<module>`이다. 모듈 내부는 **기능(feature) 단위 패키지** 안에 Controller/Service/Repository/dto를 같이 두는 방식이다.

## 모듈별 패키지

### yeogi-common (`com.onerty.yeogi.common`)
| 패키지 | 파일 | 분류 |
|---|---|---|
| (root) | `YeogiCommonApplication` (`@EnableJpaAuditing`) | Configuration |
| `room` | `Accommodation`, `ActualRoom`, `Room`, `RoomType`, `RoomTypeStock`, `RoomTypeDateId`, `Reservation`, `Payment`, `PaymentCancel` | Model/Entity |
| `room.enums` | `PaymentStatus`, `ReservationStatus`, `RoomStatus` | Model/Entity |
| `user` | `Host`, `User` | Model/Entity |
| `term` | `Term`, `TermTitle` | Model/Entity |
| `exception` | `ErrorType`, `YeogiException`, `GlobalExceptionHandler` | Middleware(에러 처리) |
| `util` | `BaseEntity`(createdAt/updatedAt), `BaseResponse`, `MessageResponse`, `Checkable` | Utility |
| `util.validation` | `ValidationPatterns` | Utility |
| `aop` | `Timed`, `TimeLoggingAspect`, `AopTimedSample`, `AopTimedSampleRunner`(비활성) | Middleware/Utility |

### yeogi-customer (`com.onerty.yeogi.customer`)
| 패키지 | 주요 파일 | 분류 |
|---|---|---|
| `reservation` | `ReservationController`, `ReservationService`, `ReservationRepository`, `dto/*` | Controller/Service/Repository |
| `payment` | `PaymentController`, `PaymentService`, `PaymentRepository`, `dto/*` | Controller/Service/Repository |
| `room` | `RoomController`, `RoomService`(QueryDSL), `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `dto/*` | Controller/Service/Repository |
| `auth` | `AuthController`, `AuthService`, `JwtTokenProvider`, `JwtUtil`, `dto/*` | Controller/Service/Utility |
| `security` | `SecurityConfig`, `JwtAuthenticationFilter`, `CustomerUserDetails(Service)` | Middleware/Configuration |
| `user` | `UserController`, `UserService`, `UserRepository`, `UserMapper`, `Nickname*`, `dto/*` | Controller/Service/Repository/Entity |
| `term` | `Agreement`, `AgreementId`, `AgreementRepository`, `TermRepository`, `dto/*` | Entity/Repository |
| `config` | `RedissonConfig`, `QuerydslConfig` | Configuration |
| `utils` | `DistributedLockExecutor` | Utility |

### yeogi-host (`com.onerty.yeogi.host`)
| 패키지 | 주요 파일 | 분류 |
|---|---|---|
| `room` | `RoomController`, `RoomService`, `AccommodationRepository`, `ActualRoomRepository`, `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `RoomTypeCountProjection`, `dto/*` | Controller/Service/Repository |
| `user` | `HostRepository` | Repository |

### yeogi-admin (`com.onerty.yeogi.admin`)
| 패키지 | 주요 파일 | 분류 |
|---|---|---|
| `term` | `TermController`, `TermService`, `TermRepository`, `dto/*` | Controller/Service/Repository |
| (test) `term` | `TermServiceTest` | Test |

### yeogi-batch (`com.onerty.yeogi.batch`)
| 패키지 | 주요 파일 | 분류 |
|---|---|---|
| `reservation` | `ReservationExpireJobConfig`, `ReservationExpireJobRunner`, `ReservationRepository` | Configuration(Job)/Repository |
| `room` | `RoomGenerationJobConfig`, `RoomGenerationJobRunner`, `dto/RoomInsertItem`(미사용) | Configuration(Job) |
| `room.repository` | `RoomRepository`, `RoomTypeRepository`, `RoomTypeStockRepository`, `ActualRoomRepository`, projections | Repository |
| `room.test` | `RoomQueryTestRunner`(비활성, 성능 측정용) | Test 성격의 main 코드 |

## 코드 패턴

- **응답 포맷**: 성공은 `BaseResponse.success<T>(data)` → `{data, meta:{message:null, code:null}}`. 실패는 `GlobalExceptionHandler`가 `BaseResponse.error` → `{url, statusCode, statusMessage, message, stack:"", meta:{message, code}}`. 단, `yeogi-customer` `RoomController`는 `Page`/`List`를 감싸지 않고 그대로 반환한다.
- **예외**: 모든 도메인 오류는 `YeogiException(ErrorType)`. `ErrorType`이 코드·HTTP 상태·한국어 메시지를 보유. 로그 레벨은 생성자의 `Consumer<String>`으로 지정(기본 warn).
- **입력 검증**: DTO record가 `Checkable.check()`를 구현하고 컨트롤러가 직접 호출(`UserSignupRequest`, `RegisterTermRequest`, `UpdateTermRequest`). 예약·결제 DTO는 검증 없음. `spring-boot-starter-validation` 의존성은 있으나 `@Valid` 사용처 없음.
- **엔티티 스타일**: Lombok `@Getter @Setter @Builder @AllArgsConstructor @NoArgsConstructor`, 상태 변경은 setter 직접 호출(도메인 메서드는 `Reservation.addRoom` 정도).
- **감사 필드**: `BaseEntity`(createdAt/updatedAt)를 `Reservation`, `User`, `Term`, `Agreement`만 상속. `Payment`, `PaymentCancel`, `Accommodation`, `RoomType`, `Room`, `Host`는 미상속.
- **트랜잭션**: 서비스 메서드에 `@Transactional` 없음. Spring Data 리포지토리 메서드 단위 트랜잭션 + 기본 OSIV에 의존.
- **리포지토리 중복**: 같은 엔티티의 리포지토리를 앱마다 별도 정의(예: `RoomTypeStockRepository` 3곳, `RoomRepository` 3곳, `ReservationRepository` 2곳, `TermRepository` 2곳).
- **QueryDSL**: `yeogi-common`에서 Q타입 생성(`annotationProcessor querydsl-apt`, `src/main/generated`는 `clean` 시 삭제), `yeogi-customer` `RoomService`가 사용.
- **배치**: Spring Batch 5 스타일(`JobBuilder`, `StepBuilder`, chunk 100). Reader는 익명 클래스로 직접 구현, `spring.batch.job.enabled: false` 후 Runner(CommandLineRunner/ApplicationRunner)로 기동 시 실행.
