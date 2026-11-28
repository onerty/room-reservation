# 성능 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/performance-requirements.md`(NFR1.1, NFR1.2), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF2, WF3), `construction/u8-commission-policy/functional-design/rules.md`(BR3.1)

## 1. 유효 수수료율 조회 (NFR1.1)

- 질의 하나로 찾습니다: `effective_from <= :at` 조건, `effective_from` 내림차순, 1건.
- `effective_from` 유일 인덱스(scalability-design 1절)가 이 질의의 범위 검색과 정렬을 함께 처리합니다. 별도 인덱스는 두지 않습니다.
- 캐시는 두지 않습니다(NFR 요구사항 결정). 질의 1회가 인덱스 범위 검색 하나라 캐시 이득이 작고, 캐시가 새 버전 적용 시점을 늦출 위험이 더 큽니다.

## 2. 관리자 API (NFR1.2)

- 목록은 전체를 한 번에 돌려줍니다(functional-spec WF2). 1,000개 기준으로도 응답이 작습니다.
- 등록은 잠금 행 읽기, 시각 읽기, 개수·중복 확인, 저장으로 질의 4~5개입니다.

## 3. 측정과 판정 방법

요구사항 검토에서 "공유 CI 러너에서 절대 시간 기준이 불안정하다"는 보완점이 나와, 판정과 기록을 나눕니다.

| 항목 | 실패 조건(로컬·CI 공통) | 기록 |
|---|---|---|
| NFR1.1 조회 방식 | 조회 1회당 질의가 1개가 아니거나, 실행 계획(`EXPLAIN`)에서 `effective_from` 인덱스를 쓰지 않음 | - |
| NFR1.1 시간 | 1,000회 조회가 20초(목표의 10배)를 넘음 | 측정값을 테스트 출력에 남기고, U8 Code Generation 결과에 로컬 측정값과 목표(2초) 충족 여부를 적습니다 |
| NFR1.2 시간 | 요청 1건이 3초(목표의 10배)를 넘음 | 같은 방식으로 목표(300ms) 충족 여부를 적습니다 |

- 목표(2초, 300ms)를 넘는 측정값이 나오면 실패로 처리하지 않지만, 단위 확인 때 사람에게 그 값을 알립니다.
