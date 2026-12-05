# Team-Level Rules

> This team's affirmed practices and corrections. Loaded after `org.md` as
> strict-additive guidance.
> Populated by the practices-discovery affirmation gate. Edit at the gate,
> not directly.

## Way of Working

- **Integration branch**: feature-try-ai-dlc-v2

- 우리는 개인 fork `onerty/room-reservation`에서 작업합니다. upstream(`f-lab-edu/room-reservation`)에는 push하거나 이슈·PR을 만들지 않습니다.
- 이번 작업의 통합 브랜치는 `dev`에서 파생한 `feature-try-ai-dlc-v2`입니다. 모든 기능 작업은 이 브랜치로 모입니다(Q1). fork의 `main`은 실제 코드 줄기가 아니며, 기능을 모두 마친 뒤 `dev`에 병합할지는 사람이 따로 정합니다.
- 기능은 GitHub 이슈로 관리합니다. 백로그 항목 하나 = 이슈 하나 = PR 하나입니다.
- 이슈마다 통합 브랜치의 최신 상태에서 `feature-<이슈번호>/<이름>` 브랜치를 만들고, 통합 브랜치를 대상으로 PR을 엽니다. PR은 사람이 직접 검토하고 병합합니다(Q2). AI는 PR을 병합하지 않습니다.
- 앞 항목의 PR이 통합 브랜치에 병합되기 전에는 다음 백로그 항목을 시작하지 않습니다.
- 구현 단계의 작업 브랜치(Q16): AI는 백로그 항목마다 통합 브랜치(`feature-try-ai-dlc-v2`)의 최신 상태에서 `feature-<이슈번호>/<이름>` 브랜치를 만들어 그 브랜치에서 작업·커밋하고, 그 브랜치를 fork(`origin`)에 push한 뒤 통합 브랜치를 대상으로 PR을 엽니다. 검토와 병합은 사람이 합니다. AI-DLC 기본값인 작업 브랜치(`bolt-<id8>_<slug>`)를 PR 없이 통합 브랜치에 바로 병합하는 방식은 쓰지 않습니다.
- AI의 push는 `origin`의 `feature-*` 브랜치로만 합니다. `main`·`dev`·upstream(`f-lab-edu/room-reservation`)에는 push하지 않습니다.
- PR은 병합 커밋(merge commit)으로 병합합니다. squash 병합은 쓰지 않습니다(Q3).
- PR 본문은 `.github/pull_request_template.md`(관련 이슈, 변경 사항, 기술적 결정, 검증, 참고)를 따라 간결하게 쓰고, 이슈는 `Closes #n`으로 연결하며, 로컬 검증 명령의 실행 결과를 붙입니다.
- AI-DLC 기록(단계 산출물·상태·감사 로그)은 통합 브랜치에 단계마다 바로 커밋하고 push하지 않습니다(Q5). Q16의 구현 작업 브랜치 흐름은 이 기록 커밋 방식을 바꾸지 않습니다.
- 커밋 메시지는 Conventional Commits 접두어(`feat`, `fix`, `docs`, `chore`, `test`, `refactor`, `ci`)에 선택적 범위(예: `fix(customer):`)를 붙이고 제목은 한국어로 씁니다. 이슈 번호는 커밋 메시지에 넣지 않고 PR 본문(`Closes #n`)에만 적습니다(Q6).

## Walking Skeleton

- 우리는 얇은 끝단 간 묶음(워킹 스켈레톤)을 먼저 만듭니다(Q7).
- 첫 단위는 **결제 완료 예약의 고객 셀프 취소** 최소 동작 묶음입니다. 취소 처리 기반, 환불 계산·기록, 재고 복구, 동시 요청을 포함한 불일치 0건 검증까지 처음부터 끝까지 관통합니다.
- 이 첫 단위는 정해진 로컬 검증 명령으로 끝단 간 동작을 확인한 뒤, 사람이 직접 승인해야 다음 단위로 넘어갑니다.

## Testing Posture

- **Methodology**: test-after
- **Methodology evidence**: 인터뷰 Q9에서 "계층을 구현한 뒤 그 계층의 테스트를 쓰고 실행"을 택했습니다. 이력에서도 테스트는 기능 커밋 뒤 별도 `test:` 커밋으로 들어왔고, 테스트를 먼저 쓴 흔적(TDD/BDD 시나리오 파일 등)은 없습니다.
- **Ordering**: 각 테스트 가능한 계층(도메인 규칙·서비스·API)을 구현한 뒤, 그 계층의 테스트를 작성하고 실행한다.
- 품질 기준(팀이 확정한 목표, Q10): JaCoCo를 도입하되 커버리지는 보고만 하고 수치 하한은 두지 않습니다. 대신 **취소 시나리오·동시성·정합성 테스트 목록이 모두 통과하는 것**을 기준으로 삼습니다. 이 기준이 `feature` 범위의 프레임워크 기본값인 80% 라인 커버리지 하한을 대신하는 우리 팀의 확정 품질 목표이며, 빌드·테스트 단계에서 이 목록을 줄이거나 통과 조건을 낮추지 않습니다.
- 병합 조건(Q11): 정해진 로컬 검증 명령(전체 테스트) 통과가 병합 조건입니다. 이것이 "병합 전 CI 실행"을 대신하며, 실행 결과를 PR 본문에 붙입니다. 기존 CI 워크플로는 이번 범위에서 고치지 않습니다.
- 실행 환경(Q12): DB·Redis가 필요한 테스트는 `compose.yaml`로 띄운 로컬 MySQL 8.4·Redis 7.4에 붙여 실행합니다. Testcontainers는 도입하지 않습니다.
- 도구: JUnit 5, spring-boot-starter-test(Mockito, AssertJ), 커버리지 보고용 JaCoCo.
- 범위: 변경이 닿는 예약·결제·취소 부분의 테스트, 동시 요청을 포함한 취소 시나리오 통합 테스트, 정합성 점검으로 회귀·정합성을 증명합니다. 변경이 닿지 않는 부분의 회귀 테스트는 범위 밖이며, 기존 테스트는 계속 통과해야 합니다.

## Guard Policy

<!-- Affirmed by the team. Mode: strict, relaxed, or off. Strict here holds for every intent, whatever one person asks in chat; relaxed or off here applies to every intent whose policy came from its scope, unless project.md or the person sets another; changing this line changes it. A section under the retired Change Control heading, written by an earlier release, is still read. -->

## Deployment

- 배포하지 않습니다(Q13). 이번 작업은 로컬 환경(컨테이너로 띄운 MySQL·Redis)에서만 실행·검증하고, 클라우드 배포와 운영 모니터링은 범위 밖입니다.
- "완료"는 해당 PR이 통합 브랜치에 병합되고 로컬 검증 명령이 통과한 상태를 뜻합니다.
- 운영 단계 산출물은 로컬 실행 절차와 되돌리기 절차 수준으로 줄여 다룹니다.
- 스키마는 지금처럼 `ddl-auto: update` 자동 갱신에 맡기고 마이그레이션 도구는 들이지 않습니다(Q14).
- 되돌리기는 통합 브랜치에서 해당 PR 병합을 되돌리는(revert) 방식입니다. 자동 갱신된 스키마 변경은 revert로 되돌아가지 않으므로, 되돌리기 절차에 수동 스키마 정리(추가된 컬럼·테이블·제약을 지우는 SQL)를 적습니다.

## Code Style

- 이번 작업에서 Spotless(google-java-format)와 `.editorconfig`를 도입합니다(Q8, Q15).
- 포매터는 이번 작업에서 새로 만들거나 고친 파일에만 적용합니다. 기존 코드 전체를 정렬하지 않으며, 변경이 닿지 않는 파일은 손대지 않습니다.
- 그 밖에는 기존 관례를 따릅니다. Java 17(Gradle toolchain), Spring Boot 3.4.3, Groovy DSL 멀티모듈이며, 이름은 Java 관례(클래스 PascalCase, 메서드·필드 camelCase, 상수 UPPER_SNAKE_CASE)입니다.
- 패키지는 기능(도메인) 단위로 나누고, 기능 패키지 안에 Controller/Service/Repository와 `dto` 하위 패키지를 둡니다(`com.onerty.yeogi.<module>.<feature>`).
- 계층은 `controller → service → repository(Spring Data JPA)`입니다. 공유 엔티티·예외·응답은 `yeogi-common`에 둡니다.
- 요청·응답 DTO는 Java `record`를 씁니다. 컨트롤러는 `BaseResponse`로 응답을 감싸고, 도메인 오류는 `throw new YeogiException(ErrorType.X)` → `GlobalExceptionHandler`로 변환합니다. 새 오류 코드는 기존 코드와 겹치지 않게 붙입니다.
- Lombok을 씁니다. 코드 주석은 짧은 한국어 설명이며 Javadoc은 쓰지 않습니다.
- 엔티티 setter 대신 도메인 메서드, 선언적 트랜잭션(`@Transactional`), Bean Validation 같은 새 관례를 들일지는 설계 단계에서 정합니다.
## Forbidden

<!-- Team-specific forbidden patterns -->

## Mandated

<!-- Team-specific mandates -->

## Corrections

<!-- Self-learning loop appends here. -->
