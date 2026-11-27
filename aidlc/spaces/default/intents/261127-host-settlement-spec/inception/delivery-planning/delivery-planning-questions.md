# Delivery Planning 질문과 결정

이 단계는 프로젝트 원칙(project.md, Domain Design 단계에서 사람이 지시)에 따라 새로 질문하지 않았습니다. 이미 확정한 답변(Scope Definition Q3·Q5, Approval & Handoff Q1)과 설계 결과를 바탕으로 기본값을 정했습니다. 각 답변에 근거를 적었으니, 바꾸고 싶은 항목은 승인 시 말씀해 주시면 됩니다.

## Q1. [전달 책임자] 무엇부터 만들까요?

A. 위험한 부분부터
B. 가치 있는 부분부터
C. 전체가 연결되는지 증명하는 얇은 끝단 간 흐름부터
D. 혼합
X. Other (please specify)

[Answer]: D. 의존성 순서를 먼저 지키고, 같은 의존성 수준에서는 위험이 큰 작업을 앞에 둡니다. Spring 쪽 기반(U1·U2)이 끝나면 곧바로 Python 쪽 수집(U8·U9)을 만들어, 서비스 사이 연동이라는 가장 큰 기술 위험을 먼저 검증합니다. 관리자 기능을 먼저 만들고 운영자 기능으로 넓힙니다. (근거: Scope Definition Q3·Q5, Approval & Handoff Q1의 위험 R1~R3)

## Q2. [전달 책임자] 정식 점수 모델(WSJF: 가치·긴급도·위험 감소를 작업 크기로 나눈 점수)로 순서를 정할까요?

A. 예
B. 아니요, 의존성 + 위험 원칙으로 충분
X. Other (please specify)

[Answer]: B. 작업 단위가 11개이고 혼자 진행하므로 점수 모델은 과합니다. (근거: project.md의 사이드 프로젝트 원칙)

## Q3. [전달 책임자] Bolt(작업 단위를 묶어 한 번에 만들고 실행해 보는 단위) 하나의 크기는 어느 정도로 할까요?

A. 작업 단위 1개
B. 관련된 작업 단위 여러 개
C. 여러 단위를 얇게 가로지르는 조각
X. Other (please specify)

[Answer]: B. 함께 바뀌어야 의미가 있는 단위끼리 1~2개씩 묶습니다. 단, 가장 큰 U10과 금전 위험이 큰 U5는 따로 둡니다.

## Q4. [전달 책임자] 여러 Bolt를 동시에 만들 수 있나요?

A. 예, 의존 관계가 없으면 동시에
B. 아니요, 하나씩
X. Other (please specify)

[Answer]: B. 혼자 진행하므로 하나씩 만드는 것을 기본으로 합니다. 다만 Python 쪽 Bolt는 Spring 쪽 Bolt와 의존이 없으므로, 필요하면 순서를 바꿀 수 있습니다(unit-of-work-dependency.md의 병렬 묶음).

## Q5. [전달 책임자] 외부 요인으로 막힐 수 있는 것이 있나요?

[Answer]: 외부 팀이나 외부 API는 없습니다. 내부 준비 사항은 external-dependency-map.md에 정리했습니다(운영 시작 월 결정, 키 쌍, DB 계정, 기존 빌드 확인).

## Q6. [전달 책임자] 가장 걱정되는 부분은 무엇인가요?

[Answer]: 이미 확정한 위험 R1~R4입니다(Approval & Handoff Q1). 그중 금전 정합성(R2)과 연동(R3)을 앞쪽 Bolt에서 먼저 검증합니다.
