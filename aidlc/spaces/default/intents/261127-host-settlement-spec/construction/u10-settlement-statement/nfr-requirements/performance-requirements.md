# U10 성능 요구사항: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR1.4 | 월 초안 생성 한 번은 호스트 1,000명, 원천 거래 10만 건(그중 1만 건 환불) 규모에서 10분 안에 끝납니다 | 성능 시험(표시 `perf`): 시험 데이터를 SQL로 넣고 생성 한 번의 시간을 재서 `[perf]` 줄로 출력합니다. 10분을 넘으면 실패합니다. 측정값은 code-summary에 남깁니다 | NFR1, BR3.1, functional-spec 7절 |
| NFR1.5 | 같은 달을 다시 생성(바뀐 것 없음)하면 정산서 version과 항목이 바뀌지 않고, 시간은 첫 생성 시간 × 1.5 + 1초 안입니다 | NFR1.4 시험에서 version·항목 불변을 필수로 판정하고, 시간은 허용 오차를 두고 비교합니다 | BR3.2 멱등 |
| NFR1.6 | 확정 후 반영 작업 한 번은 미반영 환불 1,000건을 1분 안에 처리합니다 | 성능 시험(`perf`) | BR5.5. 주기(기본 5분) 안에 끝나야 함 |
| NFR1.7 | 관리자·운영자 조회 API는 항목 1,000건인 정산서 상세를 로컬 1초 안에, 목록(정산서 1,000건)을 1초 안에 응답합니다 | 성능 시험(`perf`), 실패 상한은 목표의 10배(U8과 같은 방식) | BR7, FR22.2 |
| NFR2.2 | 모든 금액 계산은 정수 연산이고 부동소수점을 쓰지 않습니다. 수수료율은 basis points 정수입니다 | 단위 시험: FR15 예시, 경계값(결제 0원·1원, 수수료율 0%·99.99%, 결제 2^31−1), 코드에 float·Decimal 나눗셈이 없음을 검사합니다 | NFR2, BR2.1 |
