# U11 보안 설계: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-requirements/`(전체), `construction/u11-settlement-dispute/functional-design/`(BR1~BR4), `inception/contract-design/contract-summary.md`(C7·C8·C9), U10 코드(`settlement-service/src/settlement/statement/` service·aggregate·api·consistency, `tests/db/statement/conftest.py`)

## 1. 권한 (NFR6.31, NFR6.32)

- 호스트 경로는 `Depends(require_host)`입니다. 토큰 없음 401, ADMIN·CUSTOMER 403입니다.
- 서비스 `submit`은 정산서를 잠가 읽은 뒤 다음 중 하나면 같은 404를 돌려줍니다. 이의 행은 만들지 않습니다.
  - 정산서가 없음
  - `statement.host_id != principal.host_id`
  - DRAFT
- 404 오류 코드는 U10과 같은 `NOT_FOUND`입니다(U10 `service._not_found`, 계약 U10 오류 표). 결정 경로에서 이의가 없을 때도 같은 `NOT_FOUND`입니다(NFR 설계 리뷰 1차 Major).
- 관리자 경로는 `Depends(require_admin)`입니다.

## 2. 입력 (NFR6.33)

- pydantic 모델은 `extra="forbid"`이고 `StrictInt`를 씁니다(불리언·문자열·소수 거부).
- 길이는 다음과 같습니다.
  - `content`: `max_length=2000`(원문). 앞뒤 공백을 뺀 값이 비면 400입니다.
  - `reason`: `max_length=500`. 공백만이면 400입니다.
- `adjustmentAmount`는 `-2^31+1 ≤ x ≤ 2^31−1`이고 0이면 400입니다. 모델 검증기가 decision과 함께 봅니다(APPROVE면 필수, REJECT면 금지).
- `adjustmentAmount: null`은 값이 없는 것과 같게 봅니다. 그래서 APPROVE에서는 400이고, REJECT에서는 받습니다.
- 공백 제거는 검증에만 씁니다. 모델에 `str_strip_whitespace`를 쓰지 않고 원문을 저장합니다.
- 422는 U10 `errors.py`가 400으로 바꿉니다.

## 3. 이력과 수행자 (NFR6.35)

- 이의 제기는 `actorType=HOST`, `actorId=str(host_id)`입니다.
- 결정은 `ADMIN`, 토큰 sub입니다.
- 시각은 `db_utc_now(session)`(U10과 같음)입니다.

## 4. 로그 (NFR6.34)

- 로거 이름은 `statement.dispute`입니다. 내용·사유·금액은 넣지 않습니다.

## 5. 삭제 없음 (NFR5.7)

- `dispute` 패키지 소스에 DELETE·TRUNCATE가 없고, 라우터에 DELETE 경로가 없습니다(단위 시험으로 확인, U10과 같은 방식).
