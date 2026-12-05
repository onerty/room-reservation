# 결정 기록 (Decision Log) — Ideation

> 입력: `intent-statement.md`, `stakeholder-map.md`, `scope-document.md`, `intent-backlog.md`, `competitive-analysis.md`, `feasibility-assessment.md`, `constraint-register.md`, `wireframes.md`

## Sources

- 각 단계의 질문 파일: `intent-capture-questions.md`, `market-research-questions.md`, `feasibility-questions.md`, `scope-definition-questions.md`, `rough-mockups-questions.md`, `approval-handoff-questions.md`

## 결정 목록

| ID | 단계 | 결정 | 근거 질문 | 반영 산출물 |
|----|------|------|-----------|-------------|
| DL-01 | 의도 파악 | 핵심 문제는 고객 셀프 취소 수단 부족과 취소 시 데이터 불일치. 두 문제는 똑같이 중요 | 의도 Q1 | `intent-statement.md` |
| DL-02 | 의도 파악 | 대상: 숙박 예약 고객 + 호스트. 결정권자: 본인(1인 개발자) | 의도 Q2, Q5, Q6 | `intent-statement.md`, `stakeholder-map.md` |
| DL-03 | 의도 파악 | 성공 지표: 불일치 0건, 인프라·외부 연결 문제 제외 100% 취소 성공, 회귀 테스트 전부 통과, 호스트 취소 내역 조회 | 의도 Q3, Q9, Q12, Q13 | `intent-statement.md` |
| DL-04 | 의도 파악 | 첫 버전 제외: 부분 취소, 실제 PG 환불 연동, 운영 관리자 대리 취소 | 의도 Q8, Q14 | `intent-statement.md` |
| DL-05 | 의도 파악 | 호스트 대리 취소: 자기 숙소 예약만, 고객 셀프 취소 조건과 상관없이 언제든 가능. 같은 지표 적용 | 의도 Q11, Q15, Q16 | `intent-statement.md` |
| DL-06 | 시장 조사 | 외부 비교·동향·시장 규모 추정은 생략. 단계별 환불 모델을 참고. 국내 소비자 보호 기준은 조사 범위 밖 | 시장 Q1, Q2, Q3, Q6, Q7 | `competitive-analysis.md`, `market-trends.md` |
| DL-07 | 시장 조사 | 기성 솔루션 없이 직접 구현 | 시장 Q5 | `build-vs-buy.md` |
| DL-08 | 실현 가능성 | 결제 대기 예약도 고객이 즉시 취소 가능 (환불 없음) | 실현 Q1 | `feasibility-assessment.md` |
| DL-09 | 실현 가능성 | 새 셀프 취소가 기존 결제 취소를 대체 | 실현 Q2 | `constraint-register.md` C-T3 |
| DL-10 | 실현 가능성 | 고객은 로그인으로 본인 확인. 호스트는 호스트 번호로만 확인하고, 이 위험은 수용. 호스트 로그인은 별도 과제 | 실현 Q3, Q9 | `constraint-register.md` C-S1·C-S2 |
| DL-11 | 실현 가능성 | 테스트는 변경이 닿는 예약·결제 부분만 작성 | 실현 Q4 | `constraint-register.md` C-T2 |
| DL-12 | 실현 가능성 | 자동 만료는 거의 그대로 두고, 고객 취소와 겹칠 때 한쪽만 반영되도록 보호만 추가 | 실현 Q5, Q8 | `constraint-register.md` C-T4 |
| DL-13 | 실현 가능성 | 알림은 실제로 보내지 않고 조회 가능한 기록만 남김. 마감 없음, 로컬 환경에서만 검증 | 실현 Q6, Q7 | `constraint-register.md` C-T6·C-E1 |
| DL-14 | 범위 정의 | 기본 기능 후보 4개(미리보기, 사유, 알림 기록, 고객 취소 내역)를 Should로 첫 버전에 포함 | 범위 Q1 | `scope-document.md` |
| DL-15 | 범위 정의 | 단계별 환불 규칙을 첫 버전에 포함 | 범위 Q2 | `scope-document.md`, `intent-backlog.md` IB-02 |
| DL-16 | 범위 정의 | 최소 동작 묶음은 결제 완료 예약의 고객 셀프 취소. 순서는 위험 우선. 항목 하나 = 이슈 하나 = PR 하나 | 범위 Q3, Q4, Q5 | `intent-backlog.md` |
| DL-17 | 팀 구성 | 1인 개발 프로젝트라 단계 생략 | 실행 조건 | — |
| DL-18 | 상호작용 흐름 | 화면이 없으므로 와이어프레임 대신 API 상호작용 흐름도로 진행 | 사용자 선택 (2026-12-05) | `wireframes.md`, `user-flow.md` |
| DL-19 | 상호작용 흐름 | 취소는 1단계. 고객이 확인한 예상 환불액을 반드시 함께 보내고, 확정 시점 금액이 다르면 취소하지 않고 다시 확인 | 흐름 Q1, Q2, Q7 | `wireframes.md` I-2 |
| DL-20 | 상호작용 흐름 | 같은 주체의 반복 요청은 성공(처음 결과 반환), 다른 주체가 이미 취소했으면 "이미 취소됨" | 흐름 Q3 | `wireframes.md` |
| DL-21 | 상호작용 흐름 | 취소 불가 사유를 구분해서 알려주고, 그에 따른 정보 노출은 수용 (재확인 D-7) | 흐름 Q4 | `wireframes.md` |
| DL-22 | 상호작용 흐름 | 취소 주체는 호스트 취소 내역에만 표시. 자동 만료는 취소 내역에 나타나지 않음 | 흐름 Q5, Q6 | `wireframes.md`, `user-flow.md` |
| DL-23 | 상호작용 흐름 | 미리보기(IB-08)를 Must로 올리고 IB-03의 선행 항목으로 둠. 백로그 반영은 요구사항 분석에서 | 검토 반영 (수정 요청) | `wireframes.md` D-1 |
| DL-24 | 승인·인계 | Inception으로 진행. 위험 R-1~R-5 대응 수용. 미결 항목은 모두 요구사항 분석으로 넘김. 호스트 로그인은 후속 과제로만 기록 | 승인 Q1~Q4 | `initiative-brief.md` |

## 미결 결정 (요구사항 분석으로 넘김)

- 환불 구간·비율 (`intent-statement.md`)
- D-2~D-8 (`wireframes.md`)

## Assumptions & Open Questions

None.
