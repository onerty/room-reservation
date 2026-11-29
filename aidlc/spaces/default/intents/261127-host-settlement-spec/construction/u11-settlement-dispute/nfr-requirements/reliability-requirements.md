# U11 신뢰성 요구사항: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.72 | 승인은 원자적입니다. 조정·정산서 합계·상태·상태 이력·이의 상태·이의 이력 중 하나라도 실패하면 모두 남지 않고 이의는 SUBMITTED입니다 | 실패 주입 DB 시험: 조정 추가 뒤, 이의 이력 저장에서 실패 | BR2.4 |
| NFR7.73 | 승인하면 정산서 합계가 조정 금액만큼 바뀌고 부호에 맞는 상태가 됩니다. 확정 정산서의 정산 항목은 바뀌지 않습니다 | DB 시험: 양수·음수 승인(지급 대기 → 회수 대기 포함), 항목 불변 | FR21.3, FR17.2, FR19.4 |
| NFR4.4 | 이의 정합성 점검 함수(`dispute` 패키지, U10 점검과 별개)가 다음을 확인하고 U11 DB 시험 끝마다 비어 있습니다. (1) 승인 이의마다 (DISPUTE, 이의 ID) 조정이 정확히 하나이고 금액·정산서가 같음 (2) 원인 ID가 기존 이의를 가리키는 DISPUTE 조정은 그 이의가 승인 상태 (3) 정산서당 SUBMITTED 이의는 많아야 하나 (4) 상태별 결정 필드 조합(entities.md). U10 자동 점검과 반영 작업에는 넣지 않습니다. U10 시험은 이의 행 없이 DISPUTE 조정을 직접 만들고, U10이 U11을 부르면 순환 의존이 생기기 때문입니다 | U11 시험 conftest의 자동 점검 + 일부러 어긋난 데이터 네 종류로 점검이 잡는지 확인 | BR3.2, NFR4, NFR 리뷰 1차 Major |
| NFR8.22 | 기존 서비스(Spring)와 U10 동작은 바뀌지 않습니다. 기준선 키트 회귀 0건, 기존 U10 시험 통과 | 기준선 키트와 compare.sh, verify.sh | NFR8 |
