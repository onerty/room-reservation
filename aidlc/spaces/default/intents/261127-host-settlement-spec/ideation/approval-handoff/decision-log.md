# 결정 기록 (Decision Log): IDEATION 단계

> 근거 문서: intent-statement, stakeholder-map, scope-document, intent-backlog, 각 단계의 questions 파일

| ID | 결정 | 근거 | 단계 |
|----|------|------|------|
| D-01 | 작업은 INCEPTION까지 진행하고, 결과물은 개발 명세입니다. 신규 코드는 구현하지 않습니다. | 초기 요청, approval-handoff Q3 | Intent Capture, Approval & Handoff |
| D-02 | 핵심 목표는 지급액의 정확한 계산과 거래 단위 정산 근거의 투명성입니다. 수수료 수익 집계는 부차적인 목표입니다. | intent-capture Q1 | Intent Capture |
| D-03 | 주 사용자는 숙소 운영자와 플랫폼 관리자이고, 고객은 간접 이해관계자입니다. | intent-capture Q2, R-03 반영 | Intent Capture |
| D-04 | 신규 정산 기능은 Python을 사용합니다(확정 제약). 프레임워크, 분리 구조, 연동 방식은 대안을 비교해 결정합니다. | 초기 요청, intent-capture Q4, R-02 반영 | Intent Capture |
| D-05 | 본인이 혼자 진행하고 최종 결정합니다. 명세가 완성되면 GitHub PR로 공유합니다. | intent-capture Q5~Q7 | Intent Capture |
| D-06 | 첫 버전에서 실제 송금·외부 지급 API, 세무 처리, 차등·프로모션 수수료, 독립 수익 분석은 제외합니다. | intent-capture Q8 | Intent Capture |
| D-07 | 첫 버전에 정산 확정·지급 상태·이력, 기본 수수료율 설정·변경과 이력, 이의 제기·수동 조정, 확정 후 취소·환불 조정을 포함합니다. | intent-capture Q8 | Intent Capture |
| D-08 | 정산 정책 여섯 가지는 열린 질문으로 두고 Requirements Analysis에서 확정합니다. | R-04 반영, Assumption Confirmation | Intent Capture |
| D-09 | Must는 정산 계산·확정, 지급 상태·이력, 수수료율 정책, 확정 후 조정, 운영자 조회입니다. 이의 제기·수동 조정은 Should입니다. | scope-definition Q1 | Scope Definition |
| D-10 | 선행 보완 범위는 정산 오류·추적 불가를 일으키는 결함·데이터 부족, 그리고 정산의 안정적인 데이터 수신에 필요한 변경까지입니다. | scope-definition Q2 | Scope Definition |
| D-11 | 순서는 의존성을 먼저 따르고, 금전 정합성 위험은 설계 초기에 검토합니다. 같은 수준에서는 위험이 큰 작업이 먼저입니다. | scope-definition Q3 | Scope Definition |
| D-12 | 마감은 없습니다. | scope-definition Q4 | Scope Definition |
| D-13 | 관리자 기능을 먼저 구현하고 운영자 기능으로 확장합니다. 요구사항·도메인 설계는 두 사용자를 함께 다룹니다. | scope-definition Q5 | Scope Definition |
| D-14 | 핵심 위험 네 가지(R1~R4)와 그 대응 방향을 수용합니다. | approval-handoff Q1 | Approval & Handoff |
| D-15 | 별도의 실현 가능성 검토 단계 없이 진행하고, 기술 대안은 Domain Design에서 비교합니다. | approval-handoff Q2 | Approval & Handoff |
| D-16 | Go: INCEPTION으로 진행합니다. | approval-handoff Q3 | Approval & Handoff |

## 미뤄 둔 결정

- 정산 정책 여섯 가지 → Requirements Analysis
- 선행 보완의 구체 항목 → Reverse Engineering 분석 후 Requirements Analysis
- 서비스 분리 여부, Python 프레임워크, 데이터 저장·연동 방식 → Domain Design, Contract Design
