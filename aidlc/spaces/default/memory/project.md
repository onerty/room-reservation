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

## Walking Skeleton

<!-- Project-specific specialisation. Example: -->
<!-- The walking skeleton must exercise the legacy service adapter as well -->
<!-- as the new service boundary. -->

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

- NEVER `main`, `dev`, upstream(`f-lab-edu/room-reservation`)에 직접 push하거나 병합하는 일 — 이 브랜치들로 가는 변경은 사람이 따로 결정한다. (affirmed 2026-12-05)

- NEVER AI가 PR을 병합하는 일 — PR 승인과 병합은 사람이 직접 한다. (affirmed 2026-12-05)

- NEVER 앞 백로그 항목의 PR이 통합 브랜치에 병합되기 전에 다음 백로그 항목을 시작하는 일. (affirmed 2026-12-05)

## Mandated

<!-- Populated by practices-discovery affirmation gate. -->
<!-- Format: - ALWAYS [behavior] (affirmed [date]) -->
<!-- Example: - ALWAYS use Result<T,E> for fallible operations in service layer (affirmed 2026-05-17) -->

## Corrections

<!-- Project-specific corrections from human feedback. -->
<!-- Format: NEVER/ALWAYS [behavior] (learned [date]) -->
- 코드 분석(Reverse Engineering) 결과에서 이번 작업 범위 밖의 지적(CI, 빌드 환경, 작업과 무관한 보안·기술 부채)은 지우지 말고 code-quality-assessment.md의 별도 절로 모아 두고, 요약에는 작업 관련 핵심을 먼저 둔다 (learned 2026-12-05) <!-- cid:261205-reservation-cancellation:reverse-engineering:4865c0abe981943351d790058a0613afc8fdab57c3f9d48715718653286fdb86 -->
