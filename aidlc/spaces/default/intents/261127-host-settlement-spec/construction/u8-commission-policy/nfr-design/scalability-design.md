# 확장성 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/scalability-requirements.md`(NFR1.3, NFR3.1, NFR3.2), `construction/u8-commission-policy/nfr-requirements/reliability-requirements.md`(NFR3.3), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1, 5절), `inception/contract-design/contract-summary.md`(C7)

## 1. 등록 직렬화 (BR2.5, NFR3.1)

### 결정

정산 스키마에 이름 붙은 잠금 행을 두는 표 `settlement_lock(name 기본 키)`를 만들고, 첫 마이그레이션에서 `commission_rate_registration` 행을 넣습니다. 등록 트랜잭션은 다음 순서로 진행합니다.

1. 트랜잭션 시작
2. `commission_rate_registration` 잠금 행을 배타 잠금으로 읽기(`SELECT ... FOR UPDATE`). 다른 등록 트랜잭션은 여기서 기다립니다.
3. DB 서버의 현재 UTC 시각 읽기 (reliability-design 2절)
4. 기존 버전 수 확인(BR2.3) → 시각 검사(BR2.2) → 같은 시각 검사(BR2.4)
5. 저장 후 커밋. 커밋하면 잠금이 풀립니다.

- `effective_from` 유일 인덱스를 함께 둡니다. 4단계를 거쳤는데도 유일 제약 위반이 나면(잠금을 거치지 않은 쓰기가 생긴 경우) 409 `COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM`으로 바꿉니다.
- 잠금 대기는 MySQL 기본 대기 시간(50초)을 따릅니다. 등록 트랜잭션은 질의 몇 개라 대기가 길어질 일은 없고, 시간이 넘으면 500으로 끝나며 아무것도 저장되지 않습니다.
- `settlement_lock` 표는 U9·U10이 이름만 달리해 같은 방식으로 쓸 수 있습니다.

### 대안 비교

| 대안 | 장점 | 단점 | 판단 |
|---|---|---|---|
| **A. 잠금 행 `SELECT ... FOR UPDATE` (선택)** | 트랜잭션과 수명이 같아 커밋·롤백 때 자동으로 풀립니다. 여러 프로세스에서 동작합니다. 테스트로 확인하기 쉽습니다 | 표가 하나 늘어납니다 | 선택 |
| B. MySQL 이름 잠금 `GET_LOCK` | 표가 필요 없습니다 | 연결 단위 잠금이라 트랜잭션과 따로 풀어야 하고, 연결 풀에서 풀지 못한 잠금이 남을 수 있습니다 | 거절 |
| C. 직렬화 격리 수준(SERIALIZABLE) | 코드 변경이 적습니다 | 범위 잠금으로 교착이 생기고 재시도 처리가 필요합니다. 동작을 예측하기 어렵습니다 | 거절 |
| D. 프로세스 안의 잠금 | 단순합니다 | 프로세스가 둘 이상이면 보장되지 않습니다(NFR3.1 위반) | 거절 |

## 2. 같은 요청 재전송 (NFR3.2)

- 별도 멱등 키를 두지 않습니다. 같은 본문을 다시 보내면 BR2.4(같은 시각)로 409가 되어 버전이 늘지 않습니다.
- 관리자는 500을 받으면 목록으로 반영 여부를 확인합니다(functional-spec WF1).

## 3. 상태 없는 프로세스 (NFR1.3)

- 요청 사이에 바뀌는 모듈 수준 상태를 두지 않습니다. 시작 때 만든 설정, 공개 키 표, DB 연결 풀만 공유하며 모두 읽기 전용입니다.
- 따라서 정산 서비스를 여러 프로세스로 띄워도 결과가 같습니다. 실제 다중 배포는 이번 범위 밖입니다.

## 4. 확인 방법

| 요구사항 | 테스트 |
|---|---|
| NFR3.1 | 버전 없는 상태에서 서로 다른 과거 시각 등록 2건을 별도 연결·스레드로 동시에 시작(첫 요청이 잠금을 잡은 뒤 두 번째 시작) → 201 1건, 409 1건, 저장 1건 |
| NFR3.1 | 같은 미래 시각 등록 2건 동시 → 201 1건, 409 `DUPLICATE` 1건 |
| NFR3.2 | 같은 본문 2회 → 201, 409, 저장 1건 |
| NFR1.3 | 코드 리뷰(모듈 수준 변경 가능 상태 없음) |
