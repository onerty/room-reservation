# 성능 요구사항: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1~WF3), `construction/u8-commission-policy/functional-design/rules.md`(BR3.1), `inception/requirements-analysis/requirements.md`(NFR1), `inception/contract-design/contract-summary.md`(C9), 같은 폴더의 `tech-stack-decisions.md`
>
> 요구사항의 성능 목표(NFR1: 월 정산서 초안 생성 10분 이내)는 U10의 처리 경로입니다. U8에는 그 경로가 없으므로, U9 수집과 U10 초안 생성이 U8 조회 때문에 느려지지 않도록 하는 목표만 둡니다.

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR1.1 | 유효 수수료율 조회(`effective_rate_at`)는 DB 질의 1회로 끝나고, effectiveFrom 인덱스를 씁니다. 버전 1,000개가 있을 때 조회 1,000회가 로컬 MySQL에서 2초 안에 끝납니다(1회 평균 2ms 이하) | 성능 테스트 1건(버전 1,000개 생성 후 무작위 시각 1,000회 조회). 실행 계획에 effectiveFrom 인덱스 사용 | NFR1(월 예약 10만 건 규모에서 U9가 결제마다 1회 조회), BR3.1 |
| NFR1.2 | 수수료율 등록·목록 API는 버전 1,000개 기준 로컬에서 요청 1건당 300ms 안에 응답합니다 | API 테스트에서 응답 시간 측정(목록 1회, 등록 1회) | 관리자가 가끔 쓰는 기능이라 느슨한 목표로 둡니다 |

## 해당 없음

- 처리량 목표: 관리자 API는 동시 사용자가 거의 없습니다.
- 캐시: 버전 데이터가 작고 조회가 단순해 캐시를 두지 않습니다. 캐시를 두면 새 버전 적용 시점이 어긋날 수 있습니다(BR2.2의 보장 약화).
- 정산서 초안 생성 시간(NFR1 본문)은 U10에서 측정합니다.
