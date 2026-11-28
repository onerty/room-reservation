# U10 관찰성 요구사항: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.42 | 초안 생성 실행마다 INFO 한 줄을 남깁니다. 대상 월, 만든·갱신한 정산서 수, 붙인 이월 조정 수, 전역 경고 건수, 걸린 시간을 담습니다 | 로그 시험 | BR3.1, BR8.1, functional-spec 3.1 |
| NFR7.43 | 확정 후 반영 작업마다 INFO 한 줄을 남깁니다. 환불 조정 수, 늦은 거래 조정 수, 이월 대기 수, 갱신한 초안 수, 걸린 시간을 담습니다 | 로그 시험 | BR5.5 |
| NFR7.44 | 기한 초과 초안이 있으면 반영 작업마다 WARN 한 줄로 그 건수를 남깁니다(사람 결정 Q3). 실패는 ERROR이고 정산서 ID와 예외 종류만 담습니다 | 로그 시험 | BR9.1 |
| NFR7.45 | 관리자 상세는 상태 이력, 지급 기록, 대사 경고, 기한 초과 여부를 보여 줍니다. 이것이 정산서 상태의 기준 화면입니다 | API 시험 | BR7.5, FR19.3 |
| NFR8.10 | 기존 서비스 기능의 기준선 결과에 회귀가 없습니다(U10은 기존 서비스 코드를 바꾸지 않음) | 기준선 키트와 compare.sh | NFR8 |
| NFR8.11 | U10 Python 코드의 줄 커버리지는 80% 이상이고 CI 검증 스크립트(`verify.sh` 단계 2)에서 확인합니다 | `verify-settlement.sh` 커버리지 하한 | org.md 시험 기준(feature 범위 80%) |
