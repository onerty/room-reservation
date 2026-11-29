# U11 신뢰성 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

## 1. 승인 트랜잭션 (NFR7.72, NFR7.73)

- API는 `with factory() as session, session.begin():` 안에서 `service.decide`를 부릅니다.
- `decide`의 순서는 다음과 같습니다. 하나라도 예외가 나면 `session.begin()`이 전부 되돌립니다.
  1. 이의를 잠급니다.
  2. 상태를 확인합니다.
  3. `add_adjustment`를 부릅니다(조정, 합계·상태·상태 이력·version은 U10).
  4. 이의를 갱신하고 이의 이력을 INSERT합니다.
  5. flush합니다.
- `StatementAlreadyProcessed`는 409 `STATEMENT_ALREADY_PROCESSED`로 바꿉니다. 그 밖의 `StatementError`는 그대로 돌려줍니다.
- 실패 주입 시험은 pytest `monkeypatch`로 이의 이력 INSERT 함수(서비스의 `_history`)를 실패시킵니다. 그다음 조정·정산서 합계·version·이의 상태가 모두 그대로인지 봅니다.
- 승인 금액 시험
  - 양수: 합계가 늘어납니다.
  - 음수: 지급 대기에서 회수 대기로 바뀝니다(합계가 음수가 됨).
  - 정산 항목 행은 바뀌지 않습니다.

## 2. 정합성 점검 (NFR4.4)

- `check_disputes(session)`이 위반 설명 목록을 돌려줍니다.
  1. 승인 이의마다 조정이 정확히 하나이고, 금액과 정산서가 같은지
  2. 원인 ID가 기존 이의 ID인 DISPUTE 조정의 이의가 승인 상태인지
  3. 정산서당 SUBMITTED가 2건 이상인지
  4. 상태별 결정 필드 조합이 맞는지
- `tests/db/statement/dispute/conftest.py`의 autouse 픽스처가 시험마다 끝에 `check_disputes == []`를 확인합니다. U10 conftest의 자동 점검(점검 1~6, 재계산)도 물려받아 함께 돕니다.
- 위반 데이터 네 종류를 일부러 만들어 점검이 잡는지도 확인합니다. 이 시험은 `allow_inconsistency` 표시를 붙입니다.
- U10 자동 점검과 반영 작업에는 넣지 않습니다(NFR8.22, 순환 없음).

## 3. 회귀 (NFR8.22)

- U10 코드는 바꾸지 않습니다. 라우터 연결만 `startup.py`에 더합니다.
- 기존 U10 시험과 기준선 키트(기존 서비스)를 그대로 돌려 회귀 0건을 확인합니다.
