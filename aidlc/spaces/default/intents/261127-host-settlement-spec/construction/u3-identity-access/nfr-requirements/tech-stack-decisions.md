# U3 기술 스택 결정: 인증과 계정 (u3-identity-access)

> 근거 문서: `codekb/room-reservation-fork/technology-stack.md`, `construction/u3-identity-access/functional-design/`, `inception/contract-design/contract-summary.md`(C4, C5), `inception/domain-design/decisions.md`(ADR-005, ADR-009), U8의 Python 검증기(`settlement-service/src/settlement/auth.py`)

| 항목 | 결정 | 이유 | 검토한 대안 |
|---|---|---|---|
| JWT 라이브러리 | `com.nimbusds:nimbus-jose-jwt`(Spring Boot 3.4.3 의존성 관리 버전), yeogi-common에 추가 | RS256·kid·JWK를 직접 지원합니다. Spring Security OAuth2가 쓰는 구현이라 관리 버전이 있습니다. 서명·검증을 공통 모듈 한 곳에 둡니다 | jjwt 0.9.1(현재 customer): 2018년 버전이고 jaxb 호환 의존성이 필요하며 RS256 kid 처리가 번거로움. jjwt 0.12: 관리 버전 없음 |
| 기존 jjwt·jaxb 의존성 | customer에서 제거 | 공통 발급기로 옮기면 쓰지 않음 | 유지: 쓰지 않는 서명 라이브러리가 남아 실수로 HS512를 다시 쓸 위험 |
| 위치 | `yeogi-common` 패키지 `com.onerty.yeogi.common.identity`(토큰·키·계정 엔티티·로그인 서비스·시드) | U3 구현 메모("customer JWT를 공통으로"). 네 앱이 `com.onerty.yeogi`를 스캔함 | 새 모듈: 빌드 구성만 늘어남 |
| 비밀번호 해시 | #16의 공통 `PasswordEncoder`(BCrypt, 강도 10). host·admin 빌드에 `spring-security-crypto` 추가 | #16 이슈 댓글: 다른 모듈에서 타입을 쓰려면 의존성이 필요함 | 앱별 인코더: 해시 형식이 갈라질 위험 |
| 로그인 API | Spring MVC 컨트롤러(host·admin 각 앱), 공통 오류 처리(`YeogiException`·`GlobalExceptionHandler`) | 기존 앱 구조와 같음. host·admin에 Spring Security 필터는 넣지 않음(기존 API 동작 유지, 범위 밖) | host·admin에 Security 도입: 기존 permit 동작을 바꿔 기준선 회귀 위험 |
| 계정 저장 | JPA 엔티티(`HostCredential`, `AdminUser`) + Spring Data 리포지토리, Flyway 마이그레이션(U1 모듈 다음 버전) | 업무 엔티티이고 이후 단위(U10 등)가 관리자를 참조함. `ddl-auto: validate`와 `verify.sh` 기준 스키마 비교를 통과하도록 컬럼 정의를 맞춤 | JDBC(U2 방식): 추가만 하는 표가 아니고 엔티티 참조가 필요함 |
| 시각 | `java.time.Clock` 빈 주입(없으면 UTC 시스템 시계) | ADR-015, 테스트에서 iat·exp 고정 | `System.currentTimeMillis()`(현재 코드): 테스트 불가 |
| 교차 검증 테스트 | Java 테스트가 발급한 HOST·REFRESH 토큰과 공개 키를 `build/identity-token-fixture/`에 쓰고, 정산 서비스 pytest가 U8 `TokenVerifier`로 검증 | 이슈 #4 완료 조건("발급한 호스트 토큰을 정산 서비스가 검증함")을 실제 두 구현으로 확인. 세부 실행 순서는 Infrastructure Design | 한쪽 구현을 다른 언어로 흉내: 실제 호환을 증명하지 못함 |
| 테스트 | JUnit 5, Spring Boot Test, MockMvc, 실제 MySQL 격리 스키마 | 기존 방식. 시험용 RSA 키는 테스트 실행 중 생성(NFR6.2) | - |
