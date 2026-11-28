# U6 신뢰성 요구사항: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.63 | 한 건의 만료는 원자적입니다. 예약 상태·취소 유형·객실·재고·상태 변경 사건·만료 사건 중 하나라도 실패하면 그 건은 모두 만료 전 상태입니다 | yeogi-batch 실패 주입 통합 테스트: 재고 반환, 상태 변경 사건, 만료 사건 기록을 각각 실패시킴 | BR2.1, BR3.1, 계약 C3 |
| NFR7.64 | 한 건의 실패가 같은 실행의 다른 건을 되돌리지 않고, 실패한 건은 다음 실행에서 만료됩니다 | 통합 테스트: 세 건 중 가운데 한 건만 실패시키고, 다음 실행에서 실패 해제 | FR9.3, BR2.5 |
| NFR7.65 | 만료 판단은 생성 시각 기준이고 15분 경계가 정확합니다(정확히 15분 전 생성은 남김). 생성 시각이 없으면 수정 시각으로 판단합니다. JVM 시간대가 KST여도 같습니다 | 통합 테스트(Clock 고정, KST JVM) | FR9.2, BR1.2, ADR-015 |
| NFR7.66 | 만료 사건을 U9가 받아 원천 거래 없이 만료 기록이 생기고, 정산 대상에 들어가지 않습니다 | 끝단 간 검증(`scripts/e2e/run-e2e.sh`) 확장. Spring 생산자(`SettlementE2eProducerTest`)가 실제 예약 API로 R6을 만들고 생성 시각을 20분 당긴 뒤, 건별 만료 기능(배치와 같은 구성 요소, yeogi-common에 둠)으로 만료합니다. Python 통과 조건: R6의 만료 기록(`unpaid_expiry`) 1건, R6의 원천 거래 0건, R6이 어느 정산서 항목에도 없음, 만료 사건 격리 0건. 새 Python 시험 1건 | FR14.4, BR3.1, NFR 리뷰 1차 Major |
| NFR7.67 | 이전 PENDING 결제가 연결된 예약은 만료되고, 결제 행은 바뀌지 않으며 환불 기록이 생기지 않습니다. 그 뒤 결제 요청은 409 r0002입니다 | yeogi-batch 통합 테스트(만료) + yeogi-customer API 시험(만료 뒤 결제 409 r0002) | 사람 결정 Q1 A, BR2.4 |
| NFR7.68 | 확정 결제가 연결된 PENDING 예약은 만료되지 않고 아무것도 바뀌지 않습니다 | 통합 테스트 | BR2.3 |
| NFR8.19 | 코드를 바꾸기 전에 기존 만료 배치의 동작을 고정하는 특성 테스트를 먼저 만듭니다. 정상 1건, 오류·경합 2건 이상입니다. 바꾼 뒤에는 의도한 변경(생성 시각 기준, 사건, 건별 트랜잭션, 주기)만 달라집니다 | 특성 테스트만 담은 커밋을 구현 커밋보다 먼저 두고, 그 커밋 상태의 실행 결과와 해시를 code-summary에 기록 | NFR8, BR4.1 |
| NFR8.20 | 기준선 키트 BA1(기동 직후 만료)은 계속 PASS이고 다른 항목의 회귀는 0건입니다 | 기준선 키트와 `compare.sh` | NFR8, BR1.1 |
| NFR8.21 | 만료 작업은 기동 직후 한 번, 그 뒤 직전 실행이 끝나고 5분마다 실행됩니다. 기동 시 중복 실행이 없고, 실행마다 새 작업 실행 기록이 생깁니다(실행마다 고유한 작업 파라미터) | 통합 테스트(주기 설정 속성을 짧게 바꿔 실행 횟수·작업 실행 수 확인) | FR9.1, BR1.1 |
