# 의도 백로그 (Intent Backlog)

> 입력: `intent-statement.md` (ideation/intent-capture/), `feasibility-assessment.md`, `constraint-register.md` (ideation/feasibility/), 범위 정의서 `scope-document.md`

## Sources

- 의도 정의서 `intent-statement.md`
- 실현 가능성 `feasibility-assessment.md`, `constraint-register.md`, `raid-log.md`
- 시장 조사 `competitive-analysis.md`
- 범위 정의 질문 `scope-definition-questions.md` (Q1~Q5)

## 우선순위 방식

- **MoSCoW**로 분류합니다. 1인 개발·마감 없음이라 점수 기반 방식(RICE·WSJF)의 근거 데이터가 없고, 포함·제외 경계를 분명히 하는 데는 MoSCoW가 맞습니다. (`constraint-register.md` C-O1·C-O3)
- 순서는 **위험 우선**입니다. 위험을 줄이는 항목과 다른 항목이 기대는 항목을 앞에 둡니다. [Q4]
- 항목 하나가 이슈 하나, PR 하나가 됩니다. [Q5]

## 백로그

| 순서 | ID | 항목 | MoSCoW | 행위자 | 줄이는 위험 | 선행 항목 | 완료 기준 (요약) | Source |
|------|----|------|--------|--------|-------------|-----------|------------------|--------|
| 1 | IB-01 | 취소 처리 기반 — 예약·결제·재고 변경을 한 번에 반영하거나 모두 되돌림, 중복·동시 처리 1회 반영, 취소 시각 기록, 정합성 점검 쿼리 | Must | 시스템 | R-1, R-2 | — | 중간 실패·동시 요청 시나리오에서 불일치 0건. 기존 결제 취소의 실제 동작(가설 A-1) 확인 | `feasibility-assessment.md`, [Q4] |
| 2 | IB-02 | 단계별 환불 규칙 — 체크인까지 남은 일수별 환불 비율 계산, 내부 환불 처리 기록 | Must | 시스템 | — | — | 확정된 구간·비율의 경계값마다 기대 환불액과 일치 | [Q2], `competitive-analysis.md` |
| 3 | IB-03 | 고객 셀프 취소 — 결제 완료 예약 (기존 결제 취소 대체, 로그인 본인 확인) | Must | 고객 | R-4 | IB-01, IB-02 | **최소 동작 묶음 완성**: 본인 예약만 취소, 환불 기록·재고 복구, 불일치 0건, 변경이 닿는 기존 흐름 테스트 통과 | [Q3], `constraint-register.md` C-T3·C-S1 |
| 4 | IB-04 | 고객 셀프 취소 — 결제 대기 예약 (환불 없음) | Must | 고객 | — | IB-01 | 결제 대기 예약이 즉시 취소되고 재고 복구, 불일치 0건 | 실현 가능성 Q1 |
| 5 | IB-05 | 자동 만료 겹침 보호 | Must | 시스템 | R-2 | IB-01, IB-04 | 고객 취소와 자동 만료가 동시에 일어나도 한쪽만 반영, 재고 이중 복구 0건 | `constraint-register.md` C-T4 |
| 6 | IB-06 | 호스트 대리 취소 — 자기 숙소 예약만, 언제든 | Must | 호스트 | — | IB-01, IB-02 | 다른 숙소 예약은 거절, 자기 숙소 예약은 취소·환불 기록·재고 복구, 불일치 0건 | `intent-statement.md`, `constraint-register.md` C-S2 |
| 7 | IB-07 | 호스트 취소 내역 조회 | Must | 호스트 | — | IB-01 | 자기 숙소의 취소된 예약이 취소 시각과 함께 빠짐없이 조회됨 | `intent-statement.md` 성공 지표 |
| 8 | IB-08 | 예상 환불액 미리보기 | Should | 고객 | — | IB-02 | 미리보기 금액이 실제 취소 시 환불액과 같음 | [Q1] |
| 9 | IB-09 | 취소 사유 선택·입력 | Should | 고객, 호스트 | — | IB-03, IB-06 | 취소 사유가 취소 기록과 함께 남음 | [Q1] |
| 10 | IB-10 | 알림 기록 (실제 발송 없음) | Should | 고객, 호스트 | — | IB-03, IB-06 | 취소 완료 시 고객·호스트가 조회할 수 있는 알림 기록이 남음 | [Q1], `constraint-register.md` C-T6 |
| 11 | IB-11 | 고객 취소 내역 조회 | Should | 고객 | — | IB-03 | 고객이 본인 취소 내역을 취소 시각·환불 상태와 함께 조회 | [Q1] |

- Must 7개(IB-01~IB-07), Should 4개(IB-08~IB-11), Could 0개입니다. Must 비중이 높지만 마감이 없어 일정 위험은 없습니다. (`constraint-register.md` C-O3)
- 완료 기준은 요약이며, 구체적인 검증 조건은 요구사항 분석·사용자 스토리 단계에서 확정합니다.

## Won't have this time

| 항목 | Source |
|------|--------|
| 여러 박 중 일부만 취소하는 부분 취소 | `intent-statement.md` |
| 실제 PG사 환불 연동 | `intent-statement.md` |
| 서비스 운영 관리자의 대리 취소 | `intent-statement.md` |
| 호스트 로그인 (별도 과제) | `constraint-register.md` C-S2 |
| 메일·문자 등 실제 알림 발송 | `constraint-register.md` C-T6 |

## 의존 관계

```mermaid
flowchart LR
    IB01[IB-01 취소 처리 기반] --> IB03[IB-03 고객 취소 결제 완료]
    IB02[IB-02 단계별 환불 규칙] --> IB03
    IB01 --> IB04[IB-04 고객 취소 결제 대기]
    IB04 --> IB05[IB-05 자동 만료 겹침 보호]
    IB01 --> IB05
    IB01 --> IB06[IB-06 호스트 대리 취소]
    IB02 --> IB06
    IB01 --> IB07[IB-07 호스트 취소 내역 조회]
    IB02 --> IB08[IB-08 예상 환불액 미리보기]
    IB03 --> IB09[IB-09 취소 사유]
    IB06 --> IB09
    IB03 --> IB10[IB-10 알림 기록]
    IB06 --> IB10
    IB03 --> IB11[IB-11 고객 취소 내역 조회]
```

텍스트 대체: IB-01은 IB-03·IB-04·IB-05·IB-06·IB-07의 선행 항목입니다. IB-02는 IB-03·IB-06·IB-08의 선행 항목입니다. IB-04는 IB-05의 선행 항목입니다. IB-03과 IB-06은 IB-09·IB-10의 선행 항목이고, IB-03은 IB-11의 선행 항목입니다.

## Assumptions & Open Questions

None.
