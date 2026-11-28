# 확장성 요구사항: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1, WF4), `construction/u8-commission-policy/functional-design/rules.md`(BR2.5), `inception/requirements-analysis/requirements.md`(NFR1, NFR3), `inception/contract-design/contract-summary.md`(C7), 같은 폴더의 `tech-stack-decisions.md`

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR3.1 | 등록 직렬화(BR2.5)는 프로세스 안의 잠금이 아니라 DB의 잠금이나 제약으로 보장합니다. 정산 서비스를 여러 프로세스로 띄워도 첫 버전이 둘 생기거나 과거 시각 버전이 들어가지 않습니다 | 동시성 테스트: 버전 없는 상태에서 서로 다른 과거 시각으로 등록 요청 2개를 별도 DB 연결로 동시에 보내면 1개만 201, 나머지 409 | BR2.5, NFR3(중복 없음) |
| NFR3.2 | 같은 등록 요청을 다시 보내도 버전이 늘지 않습니다(두 번째는 409) | API 테스트: 같은 본문 2회 → 201, 409, 저장 건수 1 | NFR3, BR2.4 |
| NFR1.3 | API 프로세스는 요청 사이에 상태를 갖지 않습니다. 공개 키와 설정만 시작 시 읽습니다 | 코드 리뷰(모듈 수준의 변경 가능한 상태 없음) | 수평 확장 가능성 유지, NFR1 |

## 규모 가정

| 항목 | 가정 | 근거 |
|---|---|---|
| 수수료율 버전 수 | 10년 동안 수십 개, 시험 기준 1,000개 | 관리자가 가끔 바꾸는 정책 데이터(components.md CommissionPolicy Rationale) |
| 유효 수수료율 조회 | 월 10만 회(결제 1건당 1회) | NFR1 규모, C9 |

## 해당 없음

- 자동 확장, 샤딩, 읽기 복제: 사이드 프로젝트 규모이고 배포는 범위 밖입니다.
