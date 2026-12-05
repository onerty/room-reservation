# 사용자 스토리 필요성 평가

> 입력: `requirements.md` (inception/requirements-analysis/), `business-overview.md`·`component-inventory.md` (codekb/room-reservation-fork/), `team-practices.md` (inception/practices-discovery/)

## 결정

**진행(Execute)** 합니다.

## 근거

- **사용자를 직접 마주하는 기능입니다.** 고객 셀프 취소, 예상 환불액 미리보기, 취소 내역·알림 기록 조회, 호스트 대리 취소와 숙소 취소 내역 조회가 있습니다. (`requirements.md` FR1~FR11)
- **페르소나가 여럿입니다.** 숙박 예약 고객과 숙소 운영자(호스트)가 있고, 시스템 동작인 결제 대기 자동 만료가 두 사람의 결과에 영향을 줍니다. (`requirements.md`, `business-overview.md`)
- **업무 규칙이 복잡합니다.** 단계별 환불, 판정 순서, 같은 주체의 재시도, 서로 다른 주체 간 경합, 사유 입력의 모서리 처리가 있습니다. (`requirements.md` FR3, FR5, FR10, FR13)
- **여러 모듈에 걸칩니다.** 고객용 서비스, 호스트용 서비스, 배치, 공통 모델을 함께 건드립니다. (`component-inventory.md`)
- **팀 작업 방식과 맞습니다.** 백로그 항목 하나 = 이슈 하나 = PR 하나로 진행하고, 수용 기준이 시나리오 테스트 목록의 출발점이 됩니다. (`team-practices.md`)

## 스토리가 가장 가치 있는 곳

- **취소 판정과 재시도·경합 규칙:** 각 규칙을 테스트 가능한 Given/When/Then 기준으로 만듭니다(FR5, FR13).
- **환불 계산의 경계값:** 날짜 경계(0시)와 원 단위 버림을 기준으로 만듭니다(FR3).
- **호스트 쪽 기능:** 지금은 코드가 전혀 없으므로, 스토리로 범위를 고정합니다(FR6, FR8).
- **요구사항 검토에서 넘어온 항목:** 취소 사유 목록(FR10.6)과 알림 기록의 구성·정렬(R-07)을 여기서 정합니다.
