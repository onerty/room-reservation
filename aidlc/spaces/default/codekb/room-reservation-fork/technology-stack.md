# 기술 스택 — room-reservation-fork (yeogi)

## 언어와 런타임

| 항목 | 버전 | 근거 |
|------|------|------|
| Java | 17 (Gradle toolchain) | `build.gradle` `languageVersion = JavaLanguageVersion.of(17)` |
| Gradle | 8.12.1 | `gradle/wrapper/gradle-wrapper.properties` |
| 빌드 스크립트 | Groovy DSL | `build.gradle`, `yeogi-*/build.gradle` |

`yeogi-batch/.../RoomGenerationJobConfig.java`는 Java 21 API `List.removeFirst()`를 사용합니다(→ [code-quality-assessment.md](code-quality-assessment.md)의 "이번 의도(예약 취소 개선) 범위 밖 지적").

## 프레임워크

| 이름 | 버전 | 용도 | 사용 모듈 |
|------|------|------|-----------|
| Spring Boot | 3.4.3 | 애플리케이션 프레임워크, 의존 버전 관리(BOM) | 전체 |
| io.spring.dependency-management | 1.1.7 | Gradle BOM 적용 | 전체 |
| Spring Web MVC | Boot BOM | REST API | 전체(루트 `subprojects`에서 일괄 적용) |
| Spring Data JPA / Hibernate ORM | Boot BOM | 영속성, `ddl-auto: update` | 전체 |
| Spring Security | Boot BOM | stateless JWT 필터 체인 | `yeogi-customer` |
| Spring Batch | Boot BOM | 청크 기반 Job | `yeogi-batch` |
| Spring Data Redis | Boot BOM | `StringRedisTemplate`(토큰 블랙리스트, SMS 코드) | `yeogi-customer` |
| Spring AOP | Boot BOM | `@Timed` 실행 시간 로깅 | `yeogi-common` |
| Spring Boot Validation | Boot BOM | 의존만 선언, `@Valid` 사용처 없음 | `yeogi-customer` |
| Spring Boot Docker Compose | Boot BOM(developmentOnly) | 로컬 컨테이너 연동. 각 `application.yaml`에서 `spring.docker.compose.enabled: false` | 전체 |

"Boot BOM"은 Spring Boot 3.4.3 의존성 관리가 정하는 버전이며 빌드 파일에 명시된 값이 없습니다.

## 라이브러리

| 이름 | 버전 | 용도 | 사용 모듈 |
|------|------|------|-----------|
| Redisson (`redisson-spring-boot-starter`) | 3.23.2 | 분산 락 `RLock` | `yeogi-customer` |
| QueryDSL JPA (`querydsl-jpa:5.0.0:jakarta`) | 5.0.0 | 동적 검색 쿼리 | `yeogi-common`, `yeogi-customer` |
| QueryDSL APT (`querydsl-apt:…:jakarta`) | Boot BOM의 `querydsl.version` | Q타입 생성(산출 경로 `src/main/generated`를 `clean`에서 삭제) | `yeogi-common` |
| jjwt | 0.9.1 | JWT 생성·검증(HS512) | `yeogi-customer` |
| javax.xml.bind:jaxb-api | 2.3.0 | jjwt 0.9.x 의존 보완 | `yeogi-customer` |
| p6spy | 3.9.1 | SQL 로깅(배치는 `P6SpyDriver`로 연결) | 전체 |
| Lombok | Boot BOM | `@Getter/@Setter/@Builder` 등 | 전체 |
| MySQL Connector/J | Boot BOM | JDBC 드라이버 | 전체(runtimeOnly) |

## 데이터 저장소

| 저장소 | 버전 | 용도 |
|--------|------|------|
| MySQL | 8.4(`compose.yaml`), 8.0(CI 서비스 컨테이너) | 전 모듈의 단일 공유 스키마. Hibernate 방언 `MySQL8Dialect` |
| Redis | 7.4(`compose.yaml`, AOF 켬) | 분산 락, 로그아웃 토큰 블랙리스트, SMS 인증 코드(TTL 5분) |

## 테스트

| 이름 | 버전 | 용도 |
|------|------|------|
| JUnit Jupiter (+ junit-platform-launcher) | Boot BOM | 테스트 실행 |
| spring-boot-starter-test (Mockito, AssertJ 포함) | Boot BOM | 단위·통합 테스트 |
| spring-security-test | Boot BOM | 선언만, 사용 테스트 없음 |
| spring-batch-test | Boot BOM | 선언만, 사용 테스트 없음 |

## 도구·인프라

| 항목 | 내용 |
|------|------|
| CI | GitHub Actions (`actions/checkout@v3`, `actions/setup-java@v3` Temurin 17) |
| 정적 분석 | SonarCloud (`SonarSource/sonarcloud-github-action@master`) |
| 로컬 실행 환경 | Docker Compose(`compose.yaml`), 환경 변수는 `.env`(`.env.sample` 참고) |
| IDE 설정 | `.vscode/settings.json`(Java null 분석 자동) |
| API 문서 도구 | 없음 |
| 마이그레이션 도구 | 없음 |

## 애플리케이션 포트·설정

| 모듈 | 포트 | datasource | 특이 설정 |
|------|------|------------|-----------|
| `yeogi-common` | 8081 | `DB_URL` | `show-sql: true` |
| `yeogi-admin` | 8082 | `DB_URL` | `show-sql: true` |
| `yeogi-customer` | 8083 | `DB_URL` | p6spy MultiLine 로그, `show-sql: true` |
| `yeogi-host` | 8084 | `DB_URL` | JDBC batch_size 100, SQL/바인딩 TRACE 로그 |
| `yeogi-batch` | 8085 | `P6SPY_DB_URL`(p6spy 드라이버) | batch_size 100, fetch_size 100000, `spring.batch.job.enabled: false`, `spring.batch.jdbc.initialize-schema: never` |

전 모듈 `spring.jpa.open-in-view`는 설정되지 않아 Spring Boot 기본값을 따릅니다.
