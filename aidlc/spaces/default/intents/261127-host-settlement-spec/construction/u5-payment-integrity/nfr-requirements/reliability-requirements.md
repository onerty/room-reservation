# U5 신뢰성 요구사항: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR1, FR2, FR4, FR6, FR7, NFR2, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3, C6, 5절), U4 NFR(같은 예약 행 잠금·사건 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.51 | 결제 성공 처리는 원자적입니다. 확정 결제·성공 시도·예약 상태·상태 변경 사건·결제 완료 사건 중 하나라도 저장에 실패하면 모두 남지 않고 예약은 PENDING입니다 | 실패 주입 통합 테스트: 결제 저장, 시도 저장, 결제 완료 사건 기록을 각각 실패시킴 | FR1.2, BR1.7, 이슈 #8 완료 조건 |
| NFR7.52 | 취소는 원자적입니다. 결제 상태·환불 기록·예약 상태·객실·재고·사건 두 건 중 하나라도 실패하면 모두 취소 전 상태입니다 | 실패 주입 통합 테스트: 환불 기록 저장, 재고 반환, 환불 사건 기록을 각각 실패시킴 | FR1.1, BR2.3 |
| NFR7.53 | 금액 불일치 시도는 커밋되고 응답은 400 r0003입니다. 예약·확정 결제·사건은 바뀌지 않고, 같은 예약은 정확한 금액으로 다시 결제할 수 있습니다 | 통합 테스트: 불일치 뒤 시도 1건 커밋 확인, 재결제 성공(기준선 PY3) | FR6.1, BR1.6 |
| NFR7.54 | 결제 완료·환불 시각은 UTC로 저장되고, 사건 메시지의 시각과 같은 값(마이크로초)입니다. JVM 시간대가 KST여도 같습니다 | 통합 테스트(Clock 고정, `testKst` 실행) | ADR-015, BR3.1, 이슈 #8 시각 기준 |
| NFR7.55 | V7 마이그레이션 뒤 결제 데이터가 맞습니다(사람 결정 Q1 조건). (1) payment 행 수 불변 (2) FAILED·PENDING 복사 수 일치, 원래 결제 ID·예약 ID·상태·금액·시각이 같음 (3) 복사 SQL을 두 번 실행해도 시도 행이 늘지 않음 (4) FAILED만 reservation_id가 NULL, COMPLETED·CANCELED·PENDING은 그대로 (5) 새 열은 NULL 허용이고, 기존 payment 행의 created_at·updated_at = paid_at(paid_at이 NULL이면 NULL), 기존 payment_cancel 행의 created_at = canceled_at(NULL이면 NULL), cancel_type은 NULL (6) 연결이 끊긴 예약은 정확한 금액으로 한 번 결제되고 다시 보내면 409 r0002(재결제 멱등) (7) PENDING이 연결된 예약의 결제는 409 p0003이고 아무것도 바뀌지 않음 (8) 연결된 PENDING이 남으면 마이그레이션 실행기가 WARN 로그 | 마이그레이션 시험(V6 상태에 FAILED·PENDING·COMPLETED·CANCELED 행과 paid_at NULL 행, 환불 행을 넣고 V7 적용), 이어지는 API 시험, 로그 캡처 | 사람 결정 Q1, BR1.4, BR4.1~BR4.3, NFR 리뷰 1차 |
| NFR7.56 | 실제 결제·취소 API로 만든 사건을 U9가 받아 원천 거래·원천 환불이 생기고, U10 정산서·환불 조정까지 이어집니다 | 끝단 간 검증 확장(정산 흐름 재확인) | BR5.2, 이슈 #8 완료 조건, bolt-plan B6 |
| NFR8.14 | 코드를 바꾸기 전에 결제·취소의 현재 동작을 고정하는 특성 테스트를 먼저 만듭니다. 정상 결제 1건, 오류 2건 이상(금액 불일치, 이미 결제, 결제 전 취소)입니다. NFR3.14~NFR3.16·NFR3.18이 NFR8의 경합 시험입니다. 바꾼 뒤에는 의도한 변경(인증, 재결제, 원자성)만 달라집니다 | 특성 테스트만 담은 커밋을 구현 커밋보다 먼저 두고, 그 커밋 상태에서 실행한 결과와 커밋 해시를 code-summary에 기록 | NFR8, BR6.1, NFR 리뷰 1차 |
| NFR8.15 | 기준선 키트를 토큰을 쓰도록 갱신한 뒤 PY2·PY3·PY4가 FAIL에서 PASS로 바뀌고, 다른 항목의 회귀는 0건입니다 | 기준선 키트와 `compare.sh` | NFR8, 이슈 #8, FD 리뷰 1차 Major |
| NFR8.16 | 결제·취소의 경로, 성공 상태 코드, 성공 응답 형식(`CreatePaymentResponse`, `CancelPaymentResponse`)은 바뀌지 않습니다 | 특성 테스트 | 계약 C6 호환성 |
