# U4 신뢰성 요구사항: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/functional-design/`(BR4, BR5, functional-spec 2·5·6절), `inception/requirements-analysis/requirements.md`(NFR7, NFR8), `inception/contract-design/contract-summary.md`(C1~C3), `inception/domain-design/decisions.md`(ADR-003, ADR-010), `verification/baseline-existing-features.md`(6절)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.19 | 예약 생성과 상태 전이는 원자적입니다. 예약·재고·객실·상태 변경 사건 중 하나라도 저장에 실패하면 모두 남지 않습니다 | 통합 테스트: 사건 기록을 실패시키면 예약 0건, 재고·객실 그대로. 전이 기능도 같음 | BR4.2, NFR7(사건 누락 없음), ADR-003 |
| NFR7.20 | 상태가 바뀐 예약에는 사건이 정확히 한 건 있습니다. 생성 1건, 전이마다 1건입니다. 실패한 요청은 사건을 남기지 않습니다 | 통합 테스트: 생성·전이 뒤 `settlement_event`의 해당 예약 행 수와 본문 | BR4.2, C2 |
| NFR7.21 | 상태 전이 기능은 진행 중인 트랜잭션이 없으면 실패합니다(U2 기록 기능과 같음). 허용되지 않은 전이는 아무것도 바꾸지 않습니다 | 단위·통합 테스트 | BR4.1, U2 BR1.1 |
| NFR7.22 | 취소 전이는 숙박일마다 재고를 정확히 1 돌려주고 객실을 해제합니다. 같은 예약을 두 번 취소해도 두 번째는 거부되어 재고가 두 번 돌아오지 않습니다 | 통합 테스트 | BR4.1, BR4.3, ADR-010 |
| NFR8.5 | 코드를 바꾸기 전에 예약 생성의 현재 동작을 고정하는 특성 테스트를 먼저 만들고 통과시킵니다. 정상 1건(RS1)과 오류 2건(r0001, r0002)입니다. 바꾼 뒤에도 같은 테스트가 통과합니다 | 변경 전 커밋 상태에서 실행한 결과를 code-summary에 기록하고, 변경 후 다시 실행 | NFR8, functional-spec 5절 |
| NFR8.6 | 경합 결함(RS2·RS3)은 변경 전에 재현 테스트로 실패를 기록하고, 변경 후 10회 반복 모두 통과합니다. 기준선 키트 RS2·RS3이 FAIL에서 PASS로 바뀌고, 다른 항목의 회귀는 0건입니다 | 재현 테스트 실행 기록, 기준선 키트 `compare.sh` | NFR8, Main 완료 조건 |
| NFR8.7 | 기존 응답 형식(`CreateReservationResponse`), 경로, 성공 시 상태 코드는 바뀌지 않습니다 | 특성 테스트, 기준선 RS1·RS4 | NFR8 |
