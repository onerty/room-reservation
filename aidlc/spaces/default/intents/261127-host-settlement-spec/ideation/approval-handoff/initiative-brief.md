# 이니셔티브 요약서 (Initiative Brief): 숙소 운영자 정산 기능

> 근거 문서: `ideation/intent-capture/intent-statement.md` (intent-statement), `ideation/intent-capture/stakeholder-map.md` (stakeholder-map), `ideation/scope-definition/scope-document.md` (scope-document), `ideation/scope-definition/intent-backlog.md` (intent-backlog), `approval-handoff-questions.md`

## 1. 의도와 문제

기존 숙박 예약 서비스에 숙소 운영자를 위한 정산 기능을 추가합니다. 고객의 예약·결제 내역을 바탕으로 플랫폼 수수료를 계산하고, 운영자에게 지급할 금액과 정산 내역을 관리합니다. 핵심 목표는 두 가지입니다. 첫째, 지급액을 정확하게 계산합니다. 둘째, 거래 단위로 정산 근거를 검증할 수 있게 합니다. 이를 위해 산출 근거를 설명할 수 있어야 하고, 과거 정산을 재현할 수 있어야 하며, 중복·누락을 막고 장애가 나도 안전하게 재처리할 수 있어야 합니다. 학습·포트폴리오가 우선 목적이고, 기능적 완결성도 함께 추구합니다. (intent-statement)

- **사용자**: 숙소 운영자와 플랫폼 관리자입니다. 고객은 간접 이해관계자이고, 기존 예약·결제 모듈은 데이터를 제공하는 쪽입니다. (intent-statement, stakeholder-map)
- **결정권**: 본인이 혼자 진행하고 최종 결정합니다. 명세가 완성되면 GitHub PR로 공유합니다. (stakeholder-map)
- **확정 제약**: 신규 정산 기능은 Python을 사용합니다. 프레임워크, 서비스 분리 구조, 연동 방식은 대안을 비교해 결정합니다. (intent-statement)

## 2. 시장 검증

해당 없음. 기존 서비스 내부의 정산 기능이라 시장 조사 단계는 이번 계획에서 건너뛰었습니다.

## 3. 실현 가능성과 위험

별도의 실현 가능성 검토 단계는 건너뛰었습니다. 기술 대안은 Domain Design에서 비교합니다. (approval-handoff-questions Q2)

| ID | 위험 | 영향 | 대응 | 다루는 단계 |
|----|------|------|------|-------------|
| R1 | 기존 예약·결제·취소 데이터가 정산에 필요한 정보를 충분히 담고 있는지 확인되지 않았습니다. | 높음 | 코드 분석으로 확인하고, 부족한 부분은 선행 보완(IB-01)으로 정의합니다. | Reverse Engineering, Requirements Analysis |
| R2 | 계산 오류, 중복·누락, 재처리 실패가 지급액 오류로 이어질 수 있습니다. | 높음 | 계산 규칙과 재처리 원칙을 요구사항·도메인 설계 초기에 확정합니다. | Requirements Analysis, Domain Design |
| R3 | Python 정산 기능과 기존 Spring Boot 서비스 사이의 분리·연동 방식이 미정입니다. | 중간 | 대안을 비교해 결정합니다. | Domain Design, Contract Design |
| R4 | 정산 정책 여섯 가지(주기, 대상 기준 시점, 수수료 적용 기준, 확정·지급 시점, 취소·환불 반영 시점, 이의 제기·조정 기간)가 미정입니다. | 중간 | 질의응답으로 확정합니다. | Requirements Analysis |

(approval-handoff-questions Q1)

## 4. 범위 경계

- **작업 범위**: INCEPTION까지 진행하며, 결과물은 개발 명세입니다. 신규 코드는 구현하지 않습니다. (scope-document, approval-handoff-questions Q3)
- **Must**: 정산 계산·확정, 지급 상태·이력, 기본 수수료율 설정·변경과 이력, 확정 후 취소·환불 조정, 운영자 정산 내역 조회, 정산을 위한 기존 기능 보완 (scope-document)
- **Should**: 운영자 이의 제기와 관리자 검토·수동 조정 (scope-document)
- **제외**: 실제 송금·외부 지급 API, 세무 처리, 차등·프로모션 수수료, 독립 수익 분석, 정산과 무관한 기존 기능 개선 (scope-document)
- **순서 원칙**: 의존성을 먼저 따르고, 금전 정합성 위험은 설계 초기에 검토합니다. 같은 의존성 수준에서는 위험이 큰 항목이 먼저입니다. 관리자 기능을 먼저 구현하고 운영자 기능으로 확장합니다. (scope-document)

백로그 순서는 다음과 같습니다. (intent-backlog)

IB-01 기존 기능 보완 → IB-02 수수료율 정책 → IB-03 정산 계산·확정 → IB-05 확정 후 조정 → IB-04 지급 상태·이력 → IB-06 운영자 조회 → IB-07 이의 제기·수동 조정

## 5. 콘셉트 시각 자료

해당 없음. 결과물이 화면이 아닌 명세라 시안 단계는 건너뛰었습니다. 가치 흐름 지도는 scope-document 5절에 있습니다.

## 6. 팀 계획

본인 혼자 진행합니다. 각 단계는 AI-DLC의 단계별 전문가 역할과 함께 진행합니다. 별도의 팀 편성은 없습니다. (stakeholder-map)

## 7. 진행 판단 (Go / No-go)

**Go.** 확정한 범위와 위험 대응 방향을 유지하며 INCEPTION으로 진행합니다. 신규 코드 구현은 하지 않습니다. (approval-handoff-questions Q3)

다음 단계는 Reverse Engineering입니다. 정산이 의존하는 기존 도메인, 데이터의 존재 여부와 신뢰성, 비즈니스 규칙의 완성도를 코드에서 확인합니다.
