## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 2
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/reliability-requirements.md > NFR7.55 (V7 마이그레이션 검증) | 사람이 Q1에 붙인 조건 중 "재결제 멱등성 검증"이 NFR7.55에 없습니다. 이 요구사항은 행 수, 복사 수, 연결 해제, `created_at = paid_at`만 확인합니다. FD BR4.3의 "연결이 끊긴 예약을 정확한 금액으로 결제하면 확정 결제 1건, 다시 보내면 409"와 BR4.1의 "다시 실행해도 같은 행을 두 번 복사하지 않음"을 요구하는 NFR이 없습니다. 또 기존 `payment` 표의 `paid_at`은 NULL이 허용됩니다(V1__baseline.sql). 실패·대기 행에서 `created_at = paid_at`은 NULL이 되고, 새 열이 NOT NULL이면 V7이 실패합니다. 기존 `payment_cancel`에는 생성 시각이 없는데 그 행의 새 열 처리도 정해지지 않았습니다. 이 상태로는 마이그레이션 시험이 실제 데이터에서 통과한다는 보장이 없습니다. | NFR7.55에 다음을 추가합니다. (1) 마이그레이션 뒤 FAILED였던 예약의 정확한 금액 재결제가 확정 결제 1건이고 재전송은 409입니다. (2) 같은 복사 절차를 두 번 돌려도 시도 표 행 수가 같습니다. (3) 기존 PENDING 연결 예약의 결제는 409 p0003이고 시도 행이 늘지 않습니다. (4) `paid_at`이 NULL인 FAILED·PENDING 행과 기존 `payment_cancel` 행의 새 열 값(대체값 또는 NULL 허용)을 정하고 시험 데이터에 넣습니다. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/scalability-requirements.md > NFR3.16 (결제 대 만료 배치) | 검증 범위가 한쪽 방향뿐입니다. 기존 만료 배치(`ReservationExpireJobConfig`)는 만료 대상을 먼저 읽어 두고(행 잠금 없음) 재고를 더한 뒤 `@Version`으로 예약을 저장합니다. 결제가 배치의 읽기와 쓰기 사이에 커밋하면 배치가 져야 하는데, 지는 쪽이 재고를 돌려주면 RESERVED 예약이 재고를 이중으로 풀게 됩니다(초과 예약). NFR3.16은 "결제가 지면 409"와 상태 전이만 보고, 배치가 질 때 예약이 RESERVED로 남고 재고·객실이 그대로인지를 요구하지 않습니다. "겹치게 실행"하는 방법(결정적 재현)도 정해지지 않아 시험이 흔들립니다. 또 이 시험이 성립하려면 결제 경로가 예약의 `@Version`을 올려야 하는데 NFR에 없습니다. | NFR3.16을 두 방향으로 나눕니다. (a) 배치가 먼저 커밋하면 결제는 409이고 확정 결제가 없습니다. (b) 결제가 먼저 커밋한 뒤 오래된 읽기로 배치가 쓰면, 배치 쪽 변경(재고·객실·상태) 전부가 롤백되고 예약은 RESERVED, 재고는 결제 전 값입니다. 결제 성공이 예약 `@Version`을 올린다는 요구와, 래치·훅으로 배치의 읽기와 쓰기 사이에 결제를 끼우는 결정적 시험 방법을 명시합니다. 배치 수정은 U6 범위이므로 U5는 이 동작을 시험으로만 고정합니다. | Resolved (reviewer) |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/reliability-requirements.md > NFR7.52 및 scalability-requirements.md > NFR3.15 (취소의 교착 처리) | 취소는 예약 행을 잠근 뒤 재고 행을 숙박일 순서로 잠급니다. U4 NFR8.8은 "기존 만료 배치·결제 취소는 잠금 순서가 보장되지 않는다"는 이유로 예약 생성의 교착 시험을 요구했습니다. 그런데 U5는 취소에 같은 교착 처리 요구가 없습니다. 만료 배치와 재고 행을 반대 순서로 잡으면 교착이 나고, 처리 방식이 정해지지 않은 채 환불 기록 트랜잭션이 500이나 부분 상태로 끝날 수 있습니다. 환불은 금액이 걸린 흐름이라 "교착에서 졌을 때 환불 기록·사건·재고가 하나도 남지 않는다"를 시험으로 고정해야 합니다. 같은 이유로 NFR8.13도 대기 한도를 "예약 행"만 말하지만 취소는 재고 행 대기까지 포함해 최악 약 3초 × (N+1)입니다(U4 NFR8.4는 이를 적었음). | 취소에 U4 NFR8.8과 같은 요구를 추가합니다. 교착에서 진 취소는 409 l0001이고 결제·환불 기록·예약·재고·사건이 모두 취소 전 상태이며, 이긴 쪽은 정상 커밋합니다. NFR8.13에 취소의 최악 대기(약 3초 × (숙박일 수 + 1))와 한도가 재고 행에도 적용된다는 점을 적습니다. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/observability-requirements.md > NFR7.59 | 사건 건수가 FD와 맞지 않습니다. "결제 → 취소 뒤 사건 3건(+생성 1건)"이라고 했지만, 결제는 상태 변경 사건과 PAYMENT_COMPLETED(NFR7.51), 취소는 상태 변경 사건과 PAYMENT_REFUNDED(NFR7.52)를 남기므로 4건(+생성 1건, 총 5건)입니다. 그대로 시험을 쓰면 실패합니다. | 건수를 4건(+생성 1건)으로 고치고 사건 유형별로 적습니다. | Resolved (reviewer) |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/tech-stack-decisions.md > 인증 행, security-requirements.md > NFR7.46 | 인증 행의 "U3 고객 토큰 필터(`/api/**`)"는 현재 코드와 다릅니다. `JwtAuthenticationFilter`는 `/api/users`와 `/api/reservation`에만 적용되고(주석에도 결제·취소는 U5 범위라고 있음), `SecurityConfig`는 `/api/**`를 `permitAll`로 둡니다. 결제(POST)와 취소(DELETE) 경로를 두 곳에 더해야 401이 나는데, NFR에는 이 변경이 없고 메서드별(POST, DELETE) 401 시험도 요구하지 않습니다. | 기술 결정의 서술을 현재 코드에 맞게 고치고, 필터 적용 범위와 보안 설정에 `/api/payment`의 POST·DELETE를 더하는 것을 요구사항으로 적습니다. NFR7.46의 시험에 두 메서드 모두를 넣습니다. | Resolved (reviewer) |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u5-payment-integrity/nfr-requirements/reliability-requirements.md > NFR8.14 | 회귀 안전망(NFR8)은 "오류·경합 2건 이상"을 요구하는데, 특성 시험은 오류 2건 이상만 적었고 경합은 NFR3.14~16에만 있습니다. 또 "변경 전 커밋 상태에서 실행한 결과를 code-summary에 기록"은 구현 계획과 어긋나지 않게 순서(특성 시험 → 구현)를 확인할 방법이 없습니다. | NFR8.14에 NFR3.14~16이 NFR8의 경합 시험을 겸한다고 적고, 특성 시험 커밋이 구현 커밋보다 앞서는지를 확인 방법에 넣습니다. | Resolved (reviewer) |

> R-01 Reviewer note: reliability-requirements.md NFR7.55에 (1)~(8)이 들어 있습니다. 재결제 멱등(409 r0002), 복사 SQL 2회 실행 시 행 불변, PENDING 연결 예약 409 p0003, paid_at NULL 행과 기존 payment_cancel 행의 새 열 값이 모두 명시되고 시험 방법도 있습니다.

> R-02 Reviewer note: scalability-requirements.md NFR3.16에 두 방향이 모두 있습니다. 배치가 지는 경우(RESERVED 유지, 재고 이중 반환 없음), 결제의 `@Version` 증가, 배치와 같은 방식의 트랜잭션으로 순서를 고정하는 시험 방법이 적혀 있습니다.

> R-03 Reviewer note: scalability-requirements.md NFR3.18이 취소의 잠금 순서와 교착 패배 시 409 l0001·변경 0건을 요구하고(U4 NFR8.8과 같은 방식의 시험), performance-requirements.md NFR8.13이 취소의 최악 대기 약 3초 × (숙박일 + 1)을 명시합니다.

> R-04 Reviewer note: observability-requirements.md NFR7.59가 결제·취소 사건 4건에 생성 1건을 더해 5건으로 적습니다.

> R-05 Reviewer note: security-requirements.md NFR7.46과 tech-stack-decisions.md 인증 행이 `JwtAuthenticationFilter`와 `SecurityConfig` 양쪽에 `/api/payment`를 더하고, POST·DELETE 각각을 시험하도록 합니다.

> R-06 Reviewer note: reliability-requirements.md NFR8.14가 NFR3.14~NFR3.16·NFR3.18을 NFR8 경합 시험으로 지정하고, 특성 테스트 커밋이 구현 커밋보다 먼저임을 커밋 해시로 확인하게 합니다.

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (이번 재검토에서 실행하지 않음) | - | 열린 지적 6건의 수정 여부만 산출물 본문으로 대조했습니다. |

### Summary

열린 지적 6건(Major 3, Minor 3)이 모두 반영됐고, 수정 때문에 새로 생긴 결함은 찾지 못했습니다. 마이그레이션 조건, 결제와 만료 배치의 양방향 경합, 취소 교착과 대기 한도, 인증 필터 범위, 사건 건수, 특성 테스트 순서가 모두 측정 가능한 요구사항으로 적혀 있어 구현자가 추가 질문 없이 진행할 수 있습니다.
