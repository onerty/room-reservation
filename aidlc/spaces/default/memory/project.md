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

## Mandated

<!-- Populated by practices-discovery affirmation gate. -->
<!-- Format: - ALWAYS [behavior] (affirmed [date]) -->
<!-- Example: - ALWAYS use Result<T,E> for fallible operations in service layer (affirmed 2026-05-17) -->

## Corrections

<!-- Project-specific corrections from human feedback. -->
<!-- Format: NEVER/ALWAYS [behavior] (learned [date]) -->
- 설계 문서에는 현 단계에서 확정한 도메인 정책과 후속 단계(Contract/Functional Design 등)에서 정할 구현 사항을 구분해 적는다. (learned 2026-11-27) <!-- cid:261127-host-settlement-spec:domain-design:e98e9ed2f9e71f470a9a329518601b86d9f8bd98edd9080c2bb4f849d0fc37b0 -->
- 사이드 프로젝트 규모에 맞춰 진행한다: 기존 요구사항과 범위를 유지하고, 데이터 정합성이나 금전적 손실에 직접 영향을 주는 중대한 정책만 질문한다. 바꾸기 쉬운 정책과 세부 구현은 합리적 기본값으로 정하고 근거만 남기며, 범위 밖 예외를 가정해 요구사항을 늘리지 않는다. 문서 작성과 반복 검토·승인은 최소화하고, 구현하며 검증할 수 있는 사항은 개발 단계로 넘긴다. 구현을 막는 중대한 문제가 없으면 추가 질문 없이 다음 단계로 진행한다. (learned 2026-11-27) <!-- cid:261127-host-settlement-spec:domain-design:7d1812315f30024a7d656b51236b4f6263521b0fbb5ac9e3632e4e0e2fff8a72 -->
