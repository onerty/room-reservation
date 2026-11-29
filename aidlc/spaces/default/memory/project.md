# Project-Level Rules

> Project-specific specialisation and corrections. Loaded after `org.md` and
> `team.md` as strict-additive guidance.
> Populated by practices-discovery and the self-learning loop.
>
> Use sparingly: most teams don't need a project layer. Reach for it
> only when this specific project needs stable, durable guidance beyond the
> team practice (for example, package-specific release checks or an additional
> regression suite for a legacy component).

## Way of Working

<!-- Project-specific specialisation. Example: -->
<!-- This monorepo requires package-scoped branch names and a package owner -->
<!-- review in addition to the team's normal merge policy. -->
<!-- A project that merges into another branch than team.md names says so on its own line, read before team.md's: -->
<!-- - **Integration branch**: develop -->

- **Integration branch**: feature-try-ai-dlc

구현 단계의 GitHub 협업 규칙입니다(사람이 지시, 2026-11-28).

- 저장소는 `onerty/room-reservation`(fork)입니다. 모든 `gh` 명령에 `--repo onerty/room-reservation`을 붙이고, upstream(`f-lab-edu/room-reservation`)에는 이슈나 PR을 만들지 않습니다.
- `bolt-plan.md`를 기반으로 단위(Unit)마다 GitHub 이슈를 하나씩 만들고, 전체를 묶는 추적 이슈를 하나 둡니다. 이슈 본문에는 구현 범위, 선행 의존성(이슈 번호), 관련 명세(경로), 완료 조건을 간단히 적습니다.
- 단위마다 통합 브랜치의 최신 상태에서 `feature-<이슈번호>/<단위 이름>` 브랜치를 만들어 구현합니다. 통합 브랜치에 직접 커밋하지 않습니다.
- 구현과 검증(`./scripts/verify.sh`)이 끝나면 단위 브랜치를 push하고, 통합 브랜치를 대상으로 PR을 만듭니다. PR 본문에는 관련 이슈(`Closes #n`), 변경 사항, 주요 기술적 결정과 근거, 테스트 결과, AI-DLC 기록 경로를 넣습니다.
- PR 머지는 2026-11-29부터 Main이 아래 "자율 실행과 병합"의 조건을 확인한 뒤 통합 브랜치 `feature-try-ai-dlc`에 한해 합니다(사람이 지시, 2026-11-29). 그 전에는 사람이 직접 머지했습니다. Feature·Bugfix Worker는 머지하지 않습니다.
- 앞 단위의 PR이 머지되기 전에는 다음 단위를 시작하지 않습니다. 의존 관계가 없는 단위도 같습니다. 진행 상태 파일과 감사 로그가 PR마다 바뀌어 충돌하기 때문입니다. Worker는 PR 링크를 Main에 보고하고, Main이 머지한 뒤 다음 단위를 배정합니다.
- 이슈·브랜치·PR 링크와 상태는 진행 중인 기록의 `construction/github-tracking.md`에 남기고, 단위 진행이 바뀔 때마다 갱신합니다. 세션을 바꾸면 이 파일과 `aidlc-state.md`로 진행 상태를 복구합니다.
- 통합 브랜치 `feature-try-ai-dlc`는 `dev`에서 파생했습니다. 단위 브랜치는 앞 PR이 머지된 `origin/feature-try-ai-dlc`의 최신 상태에서 만들고, push는 `git push origin <단위 브랜치>`로만 합니다.
- `main`, `dev`, upstream에는 직접 push하거나 병합하지 않습니다. 이 PC에서는 upstream push 주소를 막아 두었습니다(`git remote set-url --push upstream DISABLED`, `gh repo set-default onerty/room-reservation`). (사람이 지시, 2026-11-28)
- 정산 기능을 모두 마친 뒤 `dev`에 병합할지는 사람이 따로 정합니다.
- 정산 범위 밖 기존 오류(bugfix 이슈 #13~#21)는 `feature-try-ai-dlc`에서 `bugfix-<이슈번호>/<이름>` 브랜치를 만들어 정산 Unit과 병렬로 진행하고, `feature-try-ai-dlc`로 PR을 엽니다. bugfix 브랜치에서는 정산 작업 기록(`aidlc/spaces/default/intents/261127-host-settlement-spec/`)을 바꾸지 않습니다. 정산 Unit과 겹치는 bugfix는 추적 이슈 #12의 병합 순서를 따릅니다. (사람이 지시, 2026-11-28)
- 모든 PR(정산·bugfix)은 기준선 검증 키트(`scripts/baseline/`)를 실행해 결과를 본문에 붙입니다. 해당 이슈의 대상 항목이 FAIL에서 PASS로 바뀌었는지, 이전에 PASS였던 항목이 FAIL로 바뀌지 않았는지(회귀 0건) 확인하고, 바뀐 결과는 README의 "기존 서비스 기능 검증 현황"과 `verification/baseline-existing-features.md`에 반영합니다. (사람이 지시, 2026-11-28)
- 구현 단계의 단위별 실행 단계, 설계 결정 배정, 진행 설정은 `construction/github-tracking.md`의 "구현 단계 실행 기준" 절을 따릅니다. 결정을 배정한 조건부 단계는 그 단위에서 건너뛰지 않습니다. `scripts/verify.sh`는 단위마다 자기 검증 단계를 추가하는 방식으로 넓힙니다. 문서·워크플로우 상태만 바꾸는 변경은 단위 브랜치와 분리해 `docs-<이슈번호>/<이름>` 브랜치의 문서 PR로 올립니다. (사람이 지시, 2026-11-28)
- 여러 브랜치를 동시에 검증할 때는 격리 스키마, 앱 포트, Redis 키를 브랜치마다 분리합니다(#13). Redis 설정 bugfix(#14) 전에는 앱이 `localhost:6379`를 고정으로 쓰므로 동시 실행 시 테스트 키가 겹칠 수 있습니다.

다중 모델 운영(사람이 지시, 2026-11-28)

- 하나의 모델이 현재 Unit의 구현, 검증, 리뷰를 AI-DLC 절차에 따라 수행한다.
- 사용량 제한 등으로 작업이 중단될 경우에만 다른 모델로 전환한다.
- 작업 재개 시 `aidlc-state.md`와 `github-tracking.md`, Git 상태를 대조하여 중단 지점부터 이어서 진행한다.
- 리뷰와 검증은 현재 Unit의 변경 코드, 승인된 명세, 관련 테스트를 중심으로 한다.
- 이미 완료된 검증은 반복하지 않되, 이후 변경으로 영향받은 항목은 재검증한다.
- 승인된 설계와 완료 단계를 불필요하게 반복 검토하지 않는다.
- 기존 상태 문서를 활용하고 중복된 인수인계 문서를 만들지 않는다.

다중 에이전트 운영(사람이 지시, 2026-11-29)

- Herdr에서 세 세션을 씁니다. Main(저장소 루트, `feature-try-ai-dlc`)은 오케스트레이터로 작업을 배정하고 확인하며, 정산 Unit을 직접 구현하거나 정산 기록의 AI-DLC 단계를 진행하지 않습니다. Feature(`build/worktrees/feature`)는 정산 Unit을 AI-DLC 절차로 진행하고, Bugfix(`build/worktrees/bugfix`)는 범위 밖 bugfix와 회귀 테스트를 맡습니다.
- Main은 `hc send --if idle <터미널> "<지시>"`로 작업을 보냅니다. 지시에는 범위, 선행 조건, 완료 조건, 검증 방법, 검증 격리 값을 넣습니다. 일하고 있는 Worker에게는 지시를 보내지 않습니다. 터미널 번호는 이 PC에서만 의미가 있으므로 세션마다 `hc ls`로 다시 확인합니다.
- Worker는 PR을 열었을 때, 사람의 승인을 기다릴 때, 차단되거나 오류가 났을 때 `hc send <Main 터미널> "[Feature|Bugfix] ..."`로 보고합니다. Main은 짧은 주기로 조회하지 않고 이 보고와 `hc wait`로 완료를 확인합니다.
- Main은 보고를 실제 PR, 브랜치, 검증 결과와 대조합니다. 머지는 아래 "자율 실행과 병합"을 따릅니다. 머지가 끝난 뒤에만 선행 조건이 풀린 다음 작업을 배정합니다.
- 대기열, Worker 배정, 차단 상태는 추적 이슈 #12의 "작업자 배정 현황" 댓글(`<!-- orchestration-board -->`) 하나에 Main이 갱신합니다. Unit·PR 진행은 지금처럼 각 단위 브랜치의 `construction/github-tracking.md`에 남깁니다.
- 동시에 검증할 때는 Worker마다 `VERIFY_DB_NAME`, `BASELINE_PORT_OFFSET`, `VERIFY_REDIS_DB`(=`BASELINE_REDIS_DB`)를 다르게 줍니다(Feature: `yeogi_verify_u<n>`, 10, 1 / Bugfix: `yeogi_verify_b<n>`, 20, 2). Redis DB 0은 개발용이라 쓰지 않습니다(#51).
- Main 세션 전용 수행 방법(권한 범위, 패널, 병합 확인 절차, 재개 절차)은 정산 기록의 `construction/main-orchestrator.md`에 둡니다. 이 파일의 공통 규칙이 우선합니다.
- bugfix PR이 바꾼 기준선 결과 중 정산 기록 안의 `verification/baseline-existing-features.md` 반영은, 머지 뒤 Main이 `docs-12/...` 문서 PR로 합니다.

자율 실행과 병합(사람이 지시, 2026-11-29)

- Main은 승인된 명세와 Unit 의존성(#12 병합 순서)에 따라 Feature와 Bugfix에 작업을 계속 배정합니다. 한 Worker가 차단돼도 다른 Worker의 독립 작업은 계속합니다. 할 수 있는 작업이 모두 끝나거나 차단되면 멈추고 결과를 보고합니다.
- Feature의 AI-DLC 구현 단계는 `Construction Autonomy Mode: autonomous`로 진행합니다. 승인된 명세와 Unit 범위 안의 상세 설계, 구현, 테스트, 리뷰, 수정의 단계별 승인은 사전 승인으로 처리합니다. AI-DLC 단계와 산출물, 필수 검증과 리뷰는 생략하지 않습니다. U8부터 적용합니다.
- 사람의 승인을 기다리는 경우: 명세 변경, 새 비즈니스 정책, 중대한 데이터 정합성 결정, 아키텍처 변경, 작업 범위 확대, 권한 변경, 파괴적 작업, U9 워킹 스켈레톤 승인, B7 운영 시작 월. 도구가 사람에게만 맡기는 확인(코드 생성 계획 승인 등)도 그대로 둡니다.
- 병합 조건(Main이 확인): 대상이 `feature-try-ai-dlc`이고 충돌이 없음. 정산 Unit은 `./scripts/verify.sh` 종료 코드 0, 요구사항별 개별 테스트 결과 기록, 리뷰어 READY, 기준선 키트 회귀 0건, 단위 기록과 `github-tracking.md` 갱신. bugfix는 단위 테스트와 `verify.sh` 통과, 기준선 대상 항목 FAIL→PASS, 회귀 0건, 정산 기록 변경 없음. 문서 PR은 변경이 문서에 한정됨. 공통으로 PR 본문에 관련 이슈, 변경 사항, 결정과 근거, 테스트 결과가 있어야 합니다. Main은 Worker 보고를 결과 파일과 diff로 대조하고, 같은 검증을 다시 돌리지 않습니다.
- 머지는 기존 방식대로 merge commit(`gh pr merge --merge`)으로 하고, 기준이 기본 브랜치가 아니라 이슈가 자동으로 닫히지 않으므로 Main이 닫습니다. `main`, `dev`, upstream에는 머지하지 않습니다.
- 일시적인 오류는 두 번까지 다시 시도합니다. 같은 오류가 반복되면 그 작업을 #12 배정 현황에 차단으로 기록하고 다른 작업을 계속합니다.
- 진행 상태와 주요 결정은 #12 배정 현황 댓글과 `github-tracking.md`에 남깁니다.

## Walking Skeleton

<!-- Project-specific specialisation. Example: -->
<!-- The walking skeleton must exercise the legacy service adapter as well -->
<!-- as the new service boundary. -->

- 이 프로젝트는 구현 단계 도구의 워킹 스켈레톤 검사(첫 단위를 스켈레톤으로 검사하는 절차)를 쓰지 않습니다(we don't run the skeleton ceremony). 도구는 첫 단위 U1만 검사할 수 있는데, U1만으로는 끝단 간 연결을 보여 줄 수 없기 때문입니다. (사람이 지시, 2026-11-28, delivery-planning Q11·Q13 대안 A1)
- 대신 정산 기능의 끝단 간 스켈레톤(Spring 트랜잭션 → 아웃박스 → Python 수집 → 원천 거래)은 U9를 만들 때 가장 먼저 끝내고, U9 단위 확인 때 사람이 승인합니다. U1에서는 마이그레이션 자체가 정상 동작하는지만 검증합니다.

## Testing Posture

<!-- Project-specific specialisation. -->

## Guard Policy

<!-- Project-specific. Mode: strict, relaxed, or off. Strict here holds for every intent, whatever one person asks in chat; relaxed or off here applies to every intent whose policy came from its scope, unless the person sets another; changing this line changes it. A section under the retired Change Control heading, written by an earlier release, is still read. -->

## Deployment

<!-- Project-specific specialisation. -->

## Code Style

<!-- Project-specific specialisation. -->

## Tech Stack

<!-- Technology choices locked for this project. -->

## Decided

<!-- Decisions made in earlier stages that should not be re-asked. -->
<!-- Format: DECIDED: [decision] (Stage [slug], [date]) -->

## Scope Overrides

<!-- Custom scope rules for this project. -->

## Forbidden

<!-- Populated by practices-discovery affirmation gate. -->
<!-- Format: - NEVER [behavior] (affirmed [date]) -->
<!-- Example: - NEVER throw exceptions across service layer boundaries (affirmed 2026-05-17) -->

## Mandated

<!-- Populated by practices-discovery affirmation gate. -->
<!-- Format: - ALWAYS [behavior] (affirmed [date]) -->
<!-- Example: - ALWAYS use Result<T,E> for fallible operations in service layer (affirmed 2026-05-17) -->

## Corrections

<!-- Project-specific corrections from human feedback. -->
<!-- Format: NEVER/ALWAYS [behavior] (learned [date]) -->
- 설계 문서에는 현 단계에서 확정한 도메인 정책과 후속 단계(Contract/Functional Design 등)에서 정할 구현 사항을 구분해 적는다. (learned 2026-11-27) <!-- cid:261127-host-settlement-spec:domain-design:e98e9ed2f9e71f470a9a329518601b86d9f8bd98edd9080c2bb4f849d0fc37b0 -->
- 사이드 프로젝트 규모에 맞춰 진행한다: 기존 요구사항과 범위를 유지하고, 데이터 정합성이나 금전적 손실에 직접 영향을 주는 중대한 정책만 질문한다. 바꾸기 쉬운 정책과 세부 구현은 합리적 기본값으로 정하고 근거만 남기며, 범위 밖 예외를 가정해 요구사항을 늘리지 않는다. 문서 작성과 반복 검토·승인은 최소화하고, 구현하며 검증할 수 있는 사항은 개발 단계로 넘긴다. 구현을 막는 중대한 문제가 없으면 추가 질문 없이 다음 단계로 진행한다. (learned 2026-11-27) <!-- cid:261127-host-settlement-spec:domain-design:7d1812315f30024a7d656b51236b4f6263521b0fbb5ac9e3632e4e0e2fff8a72 -->
