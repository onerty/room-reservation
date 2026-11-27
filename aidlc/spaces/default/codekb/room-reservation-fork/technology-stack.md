# 기술 스택

## 언어·런타임

| 항목 | 버전 | 근거 |
|---|---|---|
| Java | 17 (Gradle toolchain) | `build.gradle` `JavaLanguageVersion.of(17)`, CI `temurin 17` |
| Python | 미사용 | 현재 저장소에 Python 코드 없음. 인텐트상 신규 정산 기능은 Python 사용이 확정됨 |

참고: `RoomGenerationJobConfig`가 `List.removeFirst()`(Java 21 `SequencedCollection` API)를 호출한다. Java 17 툴체인에서는 컴파일되지 않을 것으로 보이며 빌드로 확인되지 않았다(빌드 미실행).

## 빌드

| 항목 | 버전 |
|---|---|
| Gradle (Wrapper) | 8.12.1 |
| Spring Boot Gradle Plugin | 3.4.3 |
| io.spring.dependency-management | 1.1.7 |

## 프레임워크·라이브러리

| 이름 | 버전 | 사용 모듈 | 용도 |
|---|---|---|---|
| Spring Boot Starter Web | 3.4.3 관리 | 전체 | REST API |
| Spring Boot Starter Data JPA (Hibernate 6.x) | 3.4.3 관리 | 전체 | ORM, 리포지토리 |
| Spring Boot Starter Batch (Spring Batch 5.x) | 3.4.3 관리 | batch | Job/Step |
| Spring Boot Starter Security | 3.4.3 관리 | customer | 필터 체인 |
| Spring Boot Starter Data Redis | 3.4.3 관리 | customer | 블랙리스트, 인증코드 |
| Spring Boot Starter Validation | 3.4.3 관리 | customer | 의존성만 존재(미사용) |
| Spring Boot Starter AOP | 3.4.3 관리 | common | `@Timed` |
| Spring Boot Docker Compose | 3.4.3 관리 (developmentOnly) | 전체 | 각 앱에서 `spring.docker.compose.enabled: false` |
| Redisson Spring Boot Starter | 3.23.2 | customer | 분산락 |
| jjwt | 0.9.1 | customer | JWT |
| javax.xml.bind:jaxb-api | 2.3.0 | customer | jjwt 0.9.x 호환용 |
| QueryDSL JPA (jakarta) | 5.0.0 | common, customer | 동적 쿼리 |
| QueryDSL APT | Boot 관리 `querydsl.version` | common | Q타입 생성 |
| Lombok | Boot 관리 | 전체 | 보일러플레이트 |
| p6spy | 3.9.1 | 전체(batch에서 드라이버로 사용) | SQL 로깅 |
| MySQL Connector/J | Boot 관리 | 전체(runtime) | JDBC 드라이버 |

## 데이터 저장소

| 저장소 | 버전 | 비고 |
|---|---|---|
| MySQL | 개발 `mysql:latest`, CI `mysql:8.0` | Hibernate dialect `MySQL8Dialect`. 스키마 관리 `ddl-auto: update` |
| Redis | `redis:latest` | customer 전용 |

## 테스트

| 이름 | 용도 |
|---|---|
| JUnit 5 (JUnit Platform) | 테스트 러너 |
| Mockito (`spring-boot-starter-test` 포함) | `TermServiceTest` |
| spring-batch-test | 의존성만 존재, 테스트 없음 |
| spring-security-test | 의존성만 존재, 테스트 없음 |

## CI/CD·품질 도구

| 도구 | 위치 | 비고 |
|---|---|---|
| GitHub Actions | `.github/workflows/main.yml` | push/PR(main, dev) 빌드·테스트 |
| SonarCloud | `.github/workflows/sonarcloud-analyze.yml` | 실패해도 통과 |
| 린터/포매터 | 없음 | Checkstyle, Spotless 등 미설정 |
| 커버리지 | 없음 | JaCoCo 미설정 |
| 배포 | 없음 | Dockerfile, 배포 워크플로 없음 |

## 정산 기능과의 기술 접점 (관찰)

- 기존 시스템은 JVM/Spring 단일 스택이며 Python 런타임·패키지 관리 파일이 없다.
- 공유 엔티티(`yeogi-common`)는 Java 전용이므로 Python 정산 코드는 이를 재사용할 수 없다. 접점은 MySQL 스키마(자동 생성) 또는 새로 만들 API/이벤트이다(연동 방식은 미정).
