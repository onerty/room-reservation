# 범위 정의서 (Scope Document)

> 입력: `intent-statement.md` (ideation/intent-capture/), `feasibility-assessment.md`, `constraint-register.md` (ideation/feasibility/)

## Sources

- [desc] Initial description: "docs/reservation-cancellation-spec.md 기반으로 기존 숙박 예약 시스템의 예약 취소 기능을 개선하고싶어"
- [scope] Workflow-selected scope: `feature`.
- 의도 정의서 `intent-statement.md` — 첫 버전 포함·제외 경계, 성공 지표
- 시장 조사 `competitive-analysis.md` — 단계별 환불 모델, 기본 기능 후보 4개
- 실현 가능성 `feasibility-assessment.md`, `constraint-register.md`, `raid-log.md` — 전제 조건 3가지, 제약 C-T1~C-E1, 위험 R-1~R-5
- 범위 정의 질문 `scope-definition-questions.md` (Q1~Q5, 요약 확인 완료)

## 목표

고객이 자신의 예약을 직접 취소하고, 호스트가 자기 숙소의 취소를 확인·대행할 수 있게 하면서, 어떤 취소 경로에서도 예약·결제·재고가 어긋나지 않음을 테스트로 증명합니다. (`intent-statement.md`)

## 범위 안 (In Scope) — 첫 버전

### 핵심 기능 (Must)

| 기능 | 내용 | Source |
|------|------|--------|
| 취소 처리 기반 | 취소 시 예약·결제·재고 변경이 모두 반영되거나 모두 되돌려짐. 같은 예약에 대한 중복·동시 처리는 한 번만 반영. 취소 시각 기록 | `feasibility-assessment.md` 전제 조건 1·2, [Q4] |
| 단계별 환불 규칙 | 체크인까지 남은 일수에 따라 환불 비율이 단계적으로 줄어드는 규칙 (구간·비율은 요구사항 분석에서 확정). 결과는 내부 환불 처리 기록으로 남김 | [Q2], `competitive-analysis.md` |
| 고객 셀프 취소 — 결제 완료 예약 | 로그인한 고객이 본인 예약만 취소. 기존 "결제 취소" 기능을 대체 | `intent-statement.md`, `constraint-register.md` C-T3·C-S1 |
| 고객 셀프 취소 — 결제 대기 예약 | 결제 전 예약도 고객이 즉시 취소 (환불 없음) | 실현 가능성 Q1 |
| 자동 만료 겹침 보호 | 결제 대기 예약의 자동 만료가 고객 취소와 겹칠 때 한쪽만 반영 | `constraint-register.md` C-T4 |
| 호스트 대리 취소 | 호스트가 자기 숙소 예약만, 고객 셀프 취소 조건과 상관없이 언제든 취소. 요청의 호스트 번호로 자기 숙소인지 확인 | `intent-statement.md`, `constraint-register.md` C-S2 |
| 호스트 취소 내역 조회 | 호스트가 자기 숙소의 취소된 예약을 취소 시각과 함께 빠짐없이 조회 | `intent-statement.md` 성공 지표 |
| 회귀·정합성 검증 | 변경이 닿는 예약·결제 부분의 테스트, 동시 요청 포함 취소 시나리오 통합 테스트, 정합성 점검 쿼리 | `intent-statement.md`, `constraint-register.md` C-T2 |

### 부가 기능 (Should — 첫 버전에 포함, 핵심 기능 다음 순서)

| 기능 | 내용 | Source |
|------|------|--------|
| 예상 환불액 미리보기 | 취소 전에 예상 환불 금액과 적용 정책을 보여줌 | [Q1] |
| 취소 사유 | 취소 사유를 선택·입력받아 기록 | [Q1] |
| 알림 기록 | 취소 완료 시 고객·호스트가 조회할 수 있는 알림 기록 (실제 발송 없음) | [Q1], `constraint-register.md` C-T6 |
| 고객 취소 내역 조회 | 고객이 자신의 취소 내역(취소 시각·환불 상태)을 조회 | [Q1] |

## 범위 밖 (Out of Scope) — Won't have this time

| 항목 | 이유 | Source |
|------|------|--------|
| 여러 박 중 일부만 취소하는 부분 취소 | 첫 버전 제외로 확정 | `intent-statement.md` |
| 실제 PG사 환불 연동 | 내부 환불 처리 기록으로 대체 | `intent-statement.md`, `constraint-register.md` C-T5 |
| 서비스 운영 관리자의 대리 취소 | 첫 버전 제외로 확정 | `intent-statement.md` |
| 호스트 로그인 | 별도 과제로 기록, 호스트 행세 위험(R-3)은 수용 | `constraint-register.md` C-S2 |
| 메일·문자 등 실제 알림 발송 | 조회 가능한 알림 기록만 남김 | `constraint-register.md` C-T6 |
| 자동 만료의 겹침 보호 외 개선 | 자동 만료는 거의 그대로 둠 | `constraint-register.md` C-T4 |
| 변경이 닿지 않는 부분의 회귀 테스트 | 테스트 범위를 변경 지점으로 한정 | `constraint-register.md` C-T2 |
| 국내 소비자 보호 기준에 맞춘 환불 비율 | 규제 요구 없음 | `constraint-register.md` C-R1 |
| 클라우드 배포·운영 모니터링 | 로컬 환경에서만 실행·검증 | `constraint-register.md` C-E1 |

## 최소 동작 묶음 (가장 먼저 완성)

**결제 완료 예약의 고객 셀프 취소**를 처음부터 끝까지 먼저 완성합니다. 여기에는 취소 처리 기반, 단계별 환불 계산과 환불 기록, 재고 복구, 동시 요청을 포함한 불일치 0건 검증이 함께 들어갑니다. 이 묶음이 끝나면 의도 정의서의 핵심 지표(불일치 0건, 인프라 문제 제외 100% 취소 성공)를 첫 경로에서 증명한 상태가 됩니다. [Q3] [Q4]

## 작업 순서 원칙

- **위험 우선**: 가장 큰 위험인 "취소 처리 중 일부만 반영"(R-1)과 "동시 처리로 재고 이중 복구"(R-2)를 해소하는 기반을 먼저 만들고, 그 위에 기능을 올립니다. [Q4]
- **이슈·PR 단위**: 백로그 항목 하나당 이슈 하나, PR 하나로 진행합니다. [Q5]
- **일정**: 마감이 없어 범위와 일정의 충돌은 없습니다. Should 항목도 모두 첫 버전에서 만듭니다. (`constraint-register.md` C-O3)

## 가치 흐름 (Value Stream)

| 단계 | 행위자 | 얻는 가치 | 관련 백로그 |
|------|--------|-----------|-------------|
| 1. 취소 전 확인 | 고객 | 취소하면 얼마를 돌려받는지 미리 앎 | IB-08 |
| 2. 취소 요청 | 고객 / 호스트 | 직접(또는 숙소 사정으로 대신) 예약을 취소 | IB-03, IB-04, IB-06, IB-09 |
| 3. 일관된 처리 | 시스템 | 예약·결제·재고가 함께 바뀌고 어긋나지 않음, 중복 처리 없음 | IB-01, IB-05 |
| 4. 환불 처리 | 시스템 | 정책에 맞는 환불 금액이 기록됨 | IB-02 |
| 5. 재판매 | 호스트 | 복구된 객실 재고를 다시 판매 | IB-01 |
| 6. 결과 확인 | 고객 / 호스트 | 취소 시각·환불 상태·알림을 조회 | IB-07, IB-10, IB-11 |

## Assumptions & Open Questions

- 환불 구간·비율, 호스트 대리 취소의 최소 상태 조건과 환불 정책은 요구사항 분석에서 정합니다. (`intent-statement.md`)
- [assumption] 기존 결제 취소의 변경이 저장되지 않거나 일부만 저장될 수 있다는 판단은 가설이며, IB-01에서 확인합니다. (`feasibility-assessment.md`)
