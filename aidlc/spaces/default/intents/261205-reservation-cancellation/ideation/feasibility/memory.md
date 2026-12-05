<!-- INVARIANT: examples are single-line HTML comments so a fresh template parses to total=0 (MEMORY_EMPTY). Do NOT un-comment or split across lines. t100 guards this. -->
> This file is kept up to date automatically while the stage runs.

## Interpretations
<!-- example: 2026-05-29T10:14:32Z — chose REST over GraphQL; the consuming team only needs CRUD, revisit if subscriptions land -->

## Deviations
<!-- example: 2026-05-29T10:14:32Z — skipped the optional caching layer the stage prose suggested; the dataset is small enough that it adds risk -->

## Tradeoffs
<!-- example: 2026-05-29T10:14:32Z — picked TDD over BDD this run; the team is unit-first and the domain is well-understood -->

## Open questions
- 2026-12-05 — Q1(결제 대기 예약 고객 취소 포함)과 Q5(자동 만료 미변경)가 충돌: 동시 처리 시 재고 이중 복구 위험 → Q8로 확인
- 2026-12-05 — Q3(호스트는 요청의 호스트 번호로만 확인)은 "자기 숙소만" 조건을 형식적으로만 보장 → Q9로 위험 수용 여부 확인
<!-- example: 2026-05-29T10:14:32Z — confirm the retention window with compliance before the next stage hardens the schema -->
