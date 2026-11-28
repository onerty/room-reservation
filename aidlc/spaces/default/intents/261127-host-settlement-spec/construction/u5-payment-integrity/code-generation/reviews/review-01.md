## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### 검토 범위

`source-manifest.json`의 소스 변경 38건을 `git diff origin/feature-try-ai-dlc..HEAD`로 읽고, 승인된 설계(functional-design, Q1·Q2 사람 결정)와 `code-summary.md`의 "계획과 다른 점"을 대조했습니다. 전체 검증은 이미 통과했다는 전제로 다시 돌리지 않았습니다. 코드·시험·SQL을 읽어서 판단했습니다.

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | yeogi-customer/src/test/java/com/onerty/yeogi/customer/payment/PaymentLockTimeoutTest.java > deadlockDuringCancelLeavesAllOrNothing | 1. 교착 시험이 교착 발생을 단정하지 않습니다. `status`가 200 또는 409이면 통과하고, 409일 때도 l0001만 확인합니다. 타이밍에 따라 교착 없이 200으로 끝나거나 3초 대기 초과로 409가 나도 통과합니다. code-summary는 NFR3.18을 "이번 실행은 취소가 희생자"로 적었지만, 그 사실이 시험으로 고정되어 있지 않습니다. 결과가 없는 상태(전부 되돌림 또는 전부 반영)만 보장합니다. | 교착 경로(MySQL 1213)가 실제로 났는지 단정하거나(`otherLost`가 false이고 409일 때 교착 판정을 로그·상태로 확인), 확정적인 대기 초과(l0001) 시험과 따로 나눠 시험 이름을 "전부 아니면 전무"로 정직하게 고치세요. 결정적 1205 경로는 `cancelBlockedOnStockRowIs409L0001...`가 이미 증명합니다. | New |
| R-02 | Minor | settlement-service/src/settlement/source_ingestion/source.py > STATEMENTS["source_backfill_targets"] | 2. 추가한 결제 상태 조건(COMPLETED·CANCELED)이 직접 시험되지 않습니다. 이 질의는 BR5.1이 명시적으로 고치라고 한 대상입니다(연결을 유지한 PENDING 행에 `paid_at`이 있으면 잘못 셈). 그러나 `tests/`에 이 질의를 부르는 시험이 없고(`backfill_targets`는 `reconciliation.py`에서만 호출), 끝단 간 시험도 PENDING 행을 만들지 않습니다. 코드는 맞아 보이지만 회귀를 막는 시험이 없습니다. | PENDING(`paid_at` 있음)·COMPLETED·CANCELED·FAILED(연결 끊김) 행을 두고 `backfill_targets`가 앞의 둘만 세는지 보는 단위 시험을 더하거나, MigrationTest류 통합 시험에 한 건을 추가하세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/functional-design/entities.md > PaymentCancel.cancelType, infrastructure-design/infrastructure-specification.md 1.1절 | 3. `payment_cancel.cancel_type`을 `enum('CUSTOMER_CANCEL','UNPAID_EXPIRED')`로 만든 편차는 타당합니다. 엔티티가 U4의 `CancelType`을 공유하고, Hibernate 기준 스키마와 `verify.sh` 스키마 비교가 한 값 스키마를 허용하지 않기 때문입니다. U5가 쓰는 값과 C2 계약은 그대로입니다. 다만 승인된 설계 문서(`allowed_values: [CUSTOMER_CANCEL]`)와 실제 DDL이 어긋난 채 남아 있습니다. U6이 이 열에 UNPAID_EXPIRED를 쓸 때 근거가 설계 문서에서 보이지 않습니다. | entities.md와 infrastructure-specification 1.1절에 실제 열 정의(두 값, U6가 두 번째 값을 씀)를 반영하세요. 코드 변경은 필요 없습니다. | New |
| R-04 | Minor | yeogi-customer/src/main/java/com/onerty/yeogi/customer/payment/PaymentService.java > entityTime(Instant) | 4. 엔티티 시각을 `LocalDateTime.ofInstant(now, ZoneId.systemDefault())`로 만들고 Hibernate가 `jdbc.time_zone: UTC`로 바꿔 저장하는 방식은 KST 시험(`testKst`, 9시간 이중 변환 실제 발견·수정)으로 검증되어 정확합니다. 그러나 서머타임이 있는 JVM 시간대에서는 전환 시각에 겹치는 지역 시각이 모호하게 해석될 수 있습니다. 운영 시간대가 KST·UTC이면 영향이 없습니다. | 운영 JVM 시간대를 문서화(또는 `user.timezone`을 고정)하고, 서머타임 있는 시간대를 지원 범위 밖으로 기록하세요. 코드 변경은 선택입니다. | New |

### 점검 결과 요약

1. **결제·취소 원자성(PaymentService)**: 올바릅니다.
   - 예약 행만 `findForUpdate`(JPQL `PESSIMISTIC_WRITE`)로 잠급니다. `paymentLocksOnlyTheReservationRow`가 재고·숙소·호스트·회원 행을 다른 연결에서 잡아도 200으로 끝남을 보입니다.
   - 대기 3초는 `finally`에서 `DEFAULT`로 복원합니다. 복원 실패 시 연결을 풀에서 빼고, 1차 예외에 suppressed로 붙입니다. 시험이 풀의 모든 연결의 세션 값을 전역값과 비교합니다.
   - 오류 변환은 `try` 안 flush 뒤 한 곳에서 합니다. 대기 초과·교착은 l0001, `@Version` 충돌은 l0003이고, 원인 사슬을 순환 방지와 함께 훑습니다.
   - 금액 불일치는 `PayResult`로 돌려줘 시도를 커밋한 뒤 컨트롤러가 400 r0003을 던집니다. 컨트롤러가 비트랜잭션이라 커밋이 먼저 일어납니다. REQUIRES_NEW 회피 근거(자기 대기)도 맞습니다.
   - 순서(소유자 확인 → 상태 → 연결된 결제 → 귀속 스냅샷 → 금액)가 설계와 같고, PENDING 연결은 p0003, 스냅샷 없음은 r0006(Q2 A)입니다.
   - 사건 본문 키 집합은 C2와 같고(`PaymentEventPayloadTest`), 개인정보 필드가 없습니다.
   - 시각은 `Clock` 한 번, 마이크로초로 잘라 행·시도·사건·응답에 같은 순간을 씁니다.
2. **V7 SQL과 Q1**: 올바릅니다.
   - FAILED·PENDING을 구분합니다. 둘 다 `payment_attempt`로 복사하고(`NOT EXISTS`로 멱등), 연결은 FAILED만 끊고 PENDING은 유지해 p0003으로 막습니다.
   - DELETE·DROP·MODIFY가 없고 원래 결제 ID·예약 ID·상태·금액·시각을 보존합니다. 새 열은 NULL 허용이고 `AFTER`로 Hibernate 열 순서와 맞춥니다.
   - `LegacyPaymentCheck`는 `afterMigrate` 콜백이고 실패해도 마이그레이션을 막지 않습니다. 시험이 WARN 출력을 직접 확인합니다.
   - 시험: 복사 값, 연결 해제 대상, 시각 채움, 멱등(복사 구간 재실행), 열 순서·키 이름 모두 단정이 구체적입니다.
3. **인증**: `/api/payment` POST·DELETE가 `SecurityConfig`에서 `authenticated()`이고 `JwtAuthenticationFilter`의 보호 경로에도 들어가 토큰이 없으면 401, 남의 예약이면 403 p0002입니다. 요청 본문의 userId는 무시하고 토큰의 회원만 씁니다(`PaymentAuthorizationTest` 6건, 기준선 PY4).
4. **시험이 요구사항을 증명하는가**: 대부분 그렇습니다.
   - 동시 결제 10건은 200 한 건·409 r0002 아홉 건·결제·사건 각 1건을 단정합니다.
   - 실패 주입은 결제 3곳·취소 3곳에서 상태·재고·사건 수까지 되돌림을 확인합니다.
   - 버전 충돌은 flush 시점 l0003을 확정적으로 만듭니다.
   - 끝단 간 시험은 실제 결제·취소 API의 사건이 원천 거래·환불이 되고(refundId 일치), 확정 정산서에 −45,000원 환불 조정이 붙고, 재수집해도 환불이 한 건임을 보입니다.
   - 공허한 시험은 발견하지 못했습니다. 약한 곳은 위 1·2번입니다.
5. **계획과 다른 점**: 허용할 수 있습니다.
   - cancel_type 두 값은 3번에 적은 대로입니다.
   - 시각 시험을 비교 방식으로 한 것은 공용 고정 Clock이 토큰 검증까지 바꾸기 때문이라 합리적이고, `testKst`가 실제 결함을 잡았습니다.
   - l0003이 운영에서 거의 나지 않음은 잠금 때문이라 설명이 맞고, 만료 배치 쪽 실패는 `PaymentConcurrencyTest`로 확인합니다.
   - 응답 필드 `id` 유지는 NFR8.16(기존 형식 유지)에 맞습니다.
   - U9 질의 수정은 BR5.1과 계획 항목에 있는 승인된 범위입니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| verify.sh / 기준선 키트 (실행하지 않음, 전달된 결과) | 종료 코드 0, 36 PASS, 회귀 0건 | 호출자가 이미 실행·통과를 보고했습니다. code-summary의 기록과 일치하며 다시 돌리지 않았습니다. |

### Summary

결제·취소의 잠금, 오류 변환, 금액 불일치 커밋 경로, V7의 Q1 구분 처리, 인증 변경은 설계와 맞고 구현 가능 상태입니다. 막는 결함은 없고, 교착 시험의 비결정성, U9 질의 조건의 직접 시험 부재, 설계 문서와 DDL의 enum 불일치, 서머타임 시간대 가정은 후속으로 다룰 Minor입니다. 판정은 문서 맨 위의 `**Verdict:** READY`입니다(엔진 형식상 `## Review`는 한 번만 둡니다).
