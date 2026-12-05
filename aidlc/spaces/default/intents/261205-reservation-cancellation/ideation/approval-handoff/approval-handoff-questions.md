# 승인·인계 질문 (Approval & Handoff)

## Sources

- [desc] Initial description: "docs/reservation-cancellation-spec.md 기반으로 기존 숙박 예약 시스템의 예약 취소 기능을 개선하고싶어"
- [scope] Workflow-selected scope: `feature`.
- Ideation 산출물 전체: `intent-statement.md`, `stakeholder-map.md`, `competitive-analysis.md`, `market-trends.md`, `build-vs-buy.md`, `feasibility-assessment.md`, `constraint-register.md`, `raid-log.md`, `scope-document.md`, `intent-backlog.md`, `wireframes.md`, `user-flow.md`
- 팀 구성 단계는 1인 개발 프로젝트라 생략했습니다.

## 질문 범위 안내

단계 지침의 질문 중 "모든 이해관계자의 합의", "예산·인력 확보", "몹 편성·일정"은 1인 개발·학습 목적 프로젝트(결정권자 본인, 마감 없음, 외부 비용 없음)라 해당 없음으로 기록하고 묻지 않습니다. "시장 조사가 투자를 뒷받침하는가"도 시장 조사를 생략 위주로 진행했으므로 묻지 않습니다.

## Q1. [제품 책임자] 다음 단계(Inception — 기존 코드 분석과 요구사항 분석부터)로 넘어갈까요?

Ideation에서 문제, 대상, 성공 지표, 실현 가능성, 범위, 백로그 11개 항목, 상호작용 흐름을 정했습니다. 남은 결정은 요구사항 분석으로 넘깁니다.

A. 진행 (Go)
B. 조건부 진행 — 조건을 적어 주세요
C. 보류 (No-go) — 이유를 적어 주세요
X. Other (please specify)

[Answer]: A

## Q2. [제품 책임자] 실현 가능성 분석의 위험과 대응을 이대로 받아들이나요?

- R-1 취소 처리 중 일부만 반영 → 하나의 처리 단위로 묶고 중간 실패 시나리오를 테스트 (IB-01)
- R-2 동시 처리로 재고 이중 복구 → 한 번만 반영, 자동 만료 겹침 보호, 동시 요청 테스트 (IB-01, IB-05)
- R-3 호스트 번호만으로 호스트를 확인 → 알려진 위험으로 수용, 호스트 로그인은 별도 과제
- R-4 기존 결제 취소 대체로 기존 흐름이 깨짐 → 변경이 닿는 부분의 테스트를 먼저 작성
- R-5 변경이 닿지 않는 부분의 회귀는 테스트 없이 남음 → 범위를 한정한 결정으로 기록

A. 모두 받아들인다
B. 일부 대응을 바꾸고 싶다 — 어떤 위험인지와 바꿀 내용을 적어 주세요
X. Other (please specify)

[Answer]: A

## Q3. [제품 책임자] 요구사항 분석으로 넘기는 결정 항목을 이대로 넘길까요?

- 의도 정의서에서 넘긴 것: 환불 구간·비율, 호스트 대리 취소의 최소 상태 조건과 환불 정책
- 상호작용 흐름에서 넘긴 것(D-1~D-8): 미리보기(IB-08)를 Must로 올리고 IB-03의 선행 항목으로 두는 백로그 조정(방향은 결정됨), 호스트 취소의 최소 상태 조건·환불 규칙·금액 확인 여부, 자동 만료가 먼저 처리한 예약의 고객 응답, 고객 취소 내역의 환불액 표시, 사유 구분에 따른 노출 수용, 금액 변경 응답의 성공률 분모 처리

A. 이대로 모두 요구사항 분석으로 넘긴다
B. 일부는 지금 정한다 — 어떤 항목을 어떻게 정할지 적어 주세요
X. Other (please specify)

[Answer]: A

## Q4. [제품 책임자] 범위 밖으로 둔 "호스트 로그인" 별도 과제는 어떻게 남길까요?

실현 가능성 분석에서 호스트 로그인은 범위 밖 별도 과제로 기록하기로 했습니다. 기능을 이슈로 관리하시므로, 어디에 남길지 정합니다.

A. 이 인계 문서의 "후속 과제"에만 기록한다 (이슈는 직접 만드실 때 참고)
B. 인계 문서에 기록하고, 이슈 본문으로 쓸 수 있는 초안 문구도 함께 남긴다
X. Other (please specify)

[Answer]: A

## Consolidated Summary Confirmation

- 진행 여부 (Q1): Inception으로 진행 (Go)
- 위험과 대응 (Q2): R-1~R-5의 대응을 모두 받아들임 (R-3 호스트 확인 방식은 알려진 위험으로 수용)
- 넘기는 결정 항목 (Q3): 환불 구간·비율, 호스트 대리 취소의 최소 상태 조건·환불 정책, D-1~D-8을 모두 요구사항 분석으로 넘김 (D-1 미리보기 Must 상향은 방향 결정 완료, 백로그 반영만 남음)
- 호스트 로그인 별도 과제 (Q4): 인계 문서의 "후속 과제"에만 기록
- 해당 없음으로 기록: 이해관계자 합의, 예산·인력, 몹 편성·일정, 시장 조사의 투자 뒷받침 (1인 학습 프로젝트)

Does this all look correct before I generate the artifact?

- Looks correct
- Request changes

[Answer]: Looks correct
