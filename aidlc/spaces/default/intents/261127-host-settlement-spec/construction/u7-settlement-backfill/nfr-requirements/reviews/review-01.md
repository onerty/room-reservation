## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/reliability-requirements.md > NFR7.89 (관련: observability-requirements.md NFR7.91) | 기능 설계 리뷰의 Major(옛 취소는 저장되지 않아 확정 사실)를 NFR7.89가 "운영 절차에 확인 단계를 둔다"로만 받습니다. 검증 방법이 "README의 절차와 조회문, 조회문 실행 시험"이라, 확인을 실제로 했는지 확인할 수 없고 작업은 확인 없이도 켜집니다. 과다 지급이라는 금전 위험을 문서 한 줄에만 맡긴 셈입니다. 또 조회문이 무엇을 뽑는지(CONFIRMED로 갈 예약 전체인지, 취소 의사 가능성이 있는 부분집합인지), 담당자·통과 기준의 내용, 취소 의사가 확인된 예약을 어떻게 처리하는지(실행 전 상태 정정 또는 실행 뒤 귀속 확인에서 제외)가 요구사항에 없습니다. 관측 요구사항(NFR7.91)에도 확정 사건의 CONFIRMED 예약 ID 목록이나 조회문 출력 요구가 없습니다. 기능 명세 4절 CANCEL_UNCERTAIN 행의 오해 소지(옛 취소를 걸러 준다는 인상)를 바로잡을 곳도 어느 산출물에도 지정돼 있지 않습니다. | NFR7.89에 다음을 명시합니다. (1) 조회문의 대상 정의와 출력 항목(예약 ID, 결제 시각, 상태 조합), (2) 담당자와 통과 기준을 적은 확인 기록을 실행 전 필수 단계로 두고 그 기록을 운영 절차 완료 조건에 포함, (3) 취소 의사가 확인된 예약의 처리 방법 두 가지, (4) 가능하면 작업이 확인 완료 설정값 없이는 실행되지 않게 하는 요구(또는 이를 두지 않는 근거). 기능 명세 4절 설명 정정은 코드 생성 단계의 문서 반영 항목으로 이 단계 산출물에 적습니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/observability-requirements.md > NFR7.91, NFR7.93 | 기능 설계 리뷰 R-02(T 전 환불 충돌은 항상 생기는 예상 잔여물)를 NFR7.93이 "반영 제외로 닫는다"로 받았지만, 사람이 충돌 건수가 정상인지 판단할 비교 기준이 없습니다. NFR7.91의 요약 로그에는 `canceled=true` 사건 수가 없어 충돌 건수와 대조할 수 없습니다. NFR7.93의 검증 방법은 "문서 확인"뿐이고 "확인 방법"의 내용도 정해져 있지 않습니다. | NFR7.91 요약에 `canceled=true` 건수를 추가하고, NFR7.93에 "충돌 건수 ≤ canceled=true 건수이며 사유가 REFUND_BEFORE_OPERATION_START뿐"이라는 판정 기준과 확인에 쓰는 조회를 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/reliability-requirements.md > NFR7.83, NFR7.84 | 기능 설계 R-06 대응이 반쪽입니다. NFR7.84는 "잠금 실패 시 순번 증가 없음"만 시험하고, 사건 기록이나 커밋 실패로 순번 빈틈이 생기는 경로를 기대값으로 두는 시험은 없습니다. 재실행 뒤 대사의 빈틈 수를 확인하는 운영 단계도 요구사항에 없습니다. 또 "마지막 쓰기" 주장의 검증이 코드 리뷰에만 기대고 있습니다(기록 기능은 호출 트랜잭션 필수라 이 작업의 쓰기는 사건뿐이므로 실제로는 자명하게 성립). | NFR7.83의 실패 주입 시험에 "기록 단계 실패 시 빈틈이 생길 수 있음이 기대값"을 넣고, 재실행 뒤 순번 빈틈 수를 대사에서 확인하는 단계를 NFR7.89가 말한 운영 절차에 포함합니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/performance-requirements.md > NFR8.23, NFR8.24 | 1,000건·60초 목표의 근거가 없습니다. 기존 운영 데이터 규모(대상 건수)가 어디에도 인용되지 않았고, NFR1의 월 예약 10만 건과 관계도 적혀 있지 않습니다. 실행 중에도 서비스가 운영되므로 예약 행 배타 잠금이 고객 결제·취소 요청에 주는 영향(잠금 유지 시간 상한)도 요구사항에 없습니다. | 예상 대상 건수의 출처를 적고 그 규모에서의 시간(또는 건당 처리 시간 상한)으로 목표를 환산합니다. 건별 트랜잭션의 잠금 유지 시간 상한을 한 줄 요구사항으로 추가합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/security-requirements.md > NFR7.77 (관련: tech-stack-decisions.md 실행 행) | 작업이 `ApplicationReadyEvent`에서 켜진 동안 기동할 때마다 실행되는데(실행마다 고유 파라미터), 실행을 끝낸 뒤 설정을 끄는 요구가 없습니다. 멱등이라 데이터는 안전하지만 재기동마다 전체 대상을 다시 읽고 T 설정이 어긋난 채 남을 수 있으며, 배치 앱 인스턴스가 여럿이면 동시 실행도 됩니다. | 실행 완료 뒤 설정을 끄는 단계를 운영 절차 요구에 넣고, 단일 인스턴스에서만 켠다는 조건을 적습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u7-settlement-backfill/nfr-requirements/traceability.json > NFR2 항목 | NFR2(정수 원 단위, 부동소수점 금지)를 "다른 단위 소유, 동작을 바꾸지 않음"으로 N/A 처리했지만 이 작업은 환불 합을 직접 계산합니다(BR3.4의 64비트 합, 사건 금액 형식 0 이상·int 범위). 또 NFR5.8은 표 밖 문장으로만 있어 근거 열과 ID 표 형식이 다른 요구사항과 맞지 않습니다. | NFR2를 OK로 바꾸고 "환불 합은 정수 64비트 합이며 사건 형식 범위를 넘으면 AMOUNT_MISMATCH" 요구사항과 시험을 하나 추가합니다. NFR5.8을 표 행으로 옮깁니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 검증 도구 | 이 단계 정의가 지정한 도구 없음. 직접 대조 | 기능 설계 리뷰의 열린 지적 6건과 NFR 항목을 하나씩 대조했고, `SettlementEventRecorder`(호출 트랜잭션 필수), `LockWaitScope`(yeogi-common에 존재), 배치 설정(`spring.batch.job.enabled=false`)을 코드로 확인했습니다. 빌드와 DB는 건드리지 않았습니다. |

**기능 설계 지적 대응 확인**

- R-01(Major) → NFR7.89: 부분 대응(위 Major 지적).
- R-02 → NFR7.93: 부분 대응(위 Minor 1).
- R-03 → NFR7.90: 충분합니다. T(UTC)와 운영 시작 월(KST)을 시작 로그에 남기며 사람이 설정값과 대조합니다. 대조 시점을 운영 절차에 넣는 정도만 구현 때 확인하면 됩니다.
- R-05 → tech-stack-decisions 행: 충분합니다. 페이지 조회는 사건 조건 없이 ID만 읽고 건별 확인에서 세는 방식으로 고정되어 요약의 합계 식과 맞습니다. U9 대사의 같은 조건(BR6.1)과의 일치는 NFR7.87의 DB 시험과 끝단 간 시험이 수치로 잡습니다.
- R-06 → NFR7.84: 부분 대응(위 Minor 2).
- Q1 A, Q2 A 결정은 NFR7.80~7.88에 반영되어 있어 다시 따지지 않았습니다.

### Summary

보안·성능·확장성·관측 요구사항은 기능 규칙과 U9 코드에 모순 없이 이어지고 Critical은 없습니다. 다만 가장 큰 금전 위험(U5 이전 취소 유실)을 NFR7.89가 문서 절차로만 받고 있어 이를 구체화하는 것을 권하며, Major 1건이라 READY를 막지는 않습니다.
