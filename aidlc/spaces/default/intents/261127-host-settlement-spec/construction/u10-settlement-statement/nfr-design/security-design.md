# U10 보안 설계: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-requirements/`(전체), `construction/u10-settlement-statement/functional-design/`(BR1~BR10, functional-spec), `inception/contract-design/contract-summary.md`(C7·C8, C9), U8·U9 코드(`settlement-service/src/settlement/`)

## 1. 인증과 권한 (NFR6.26, NFR6.27)

- 관리자 경로 5개(목록, 상세, 초안 생성, 확정, 지급·회수 기록)에는 `Depends(require_admin)`를 겁니다. 토큰이 없거나 잘못되면 401, ADMIN이 아니면 403(U8 `auth.py`)입니다.
- 호스트 경로 2개에는 새 `require_host`를 겁니다. typ가 HOST가 아니면 403이고, hostId는 토큰 검증에서 이미 필수입니다(없으면 401).
- 호스트 조회는 질의 조건에 `host_id = principal.host_id AND status <> 'DRAFT'`를 넣습니다. 상세에서 조건에 맞지 않으면 `NOT_FOUND` 404입니다. 숙소 표는 보지 않습니다(FR11.3).
- 시험: 라우터의 모든 경로 × (토큰 없음, CUSTOMER, HOST/ADMIN 반대 유형)을 순회합니다. 호스트 쪽은 다른 호스트·초안·소유 변경 예시, 목록 분리를 확인합니다.

## 2. 입력 검증 (NFR6.29)

- 본문은 pydantic 엄격 모델이고 `extra="forbid"`입니다.
  - 확정: `{overrideReason?: str}`. 앞뒤 공백을 빼고 1~500자이며, 빈 문자열이면 400입니다.
  - 지급 기록: `{recordType: PAID|RECOVERED, memo?: 500자 이하}`
  - 생성 요청: `{targetMonth: "YYYY-MM"}`
- `If-Match`: 양의 정수(따옴표가 있으면 벗김)이고, 없거나 형식이 틀리면 400입니다.
- 조회 매개변수: `targetMonth` YYYY-MM, `status` 열거, `limit` 1~200, `offset` ≥ 0입니다.

## 3. 감사 (NFR6.28)

- 이력 행에는 actorType, actorId, changedAt(DB 시각), cause, reason, warnings 요약을 남깁니다.
- 수행자: 관리자 요청은 ADMIN·sub, 주기 작업은 SYSTEM·`system`, U11 호출은 ADMIN·전달받은 관리자 sub입니다.
- 조정에는 createdBy(system 또는 sub)를 남기고, 지급 기록에는 recordedBy를 남깁니다.

## 4. 데이터 노출과 삭제 (NFR6.30, NFR5.4)

- 대사 경고 본문은 `{type, scope: RELATED|GLOBAL, count, ids[최대 20]}`이고 사건 payload는 넣지 않습니다.
- 로그에는 정산서 ID, 건수, 예외 종류만 남깁니다. 금액도 로그에 넣지 않습니다. 금액은 API로 봅니다.
- 삭제 경로는 없습니다. 패키지 소스 검사(DELETE·TRUNCATE·`.delete(`)와 라우터 메서드 검사를 합니다(U9 시험과 같은 방식).
