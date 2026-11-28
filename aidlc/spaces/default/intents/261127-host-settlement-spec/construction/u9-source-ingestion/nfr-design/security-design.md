# U9 보안 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/security-requirements.md`(NFR6.20~NFR6.25), `functional-design/rules.md`(BR1.6, BR3.3, BR4.2, BR8), U8 `auth.py`(`require_admin`), `inception/domain-design/decisions.md`(ADR-002, ADR-003)

## 1. 관리자 API 접근 (NFR6.20)

- 여섯 경로 모두 U8 `require_admin` 의존성을 붙입니다. 토큰 없음·서명 오류는 401, ADMIN이 아니면 403입니다(U8 동작 그대로).
- 경로는 `/api/v1/admin/...`(계약 C7)입니다. 라우터 하나에 모아 붙여, 빠뜨린 경로가 없게 합니다. 테스트가 라우터의 모든 경로를 순회해 ADMIN 요구를 확인합니다.

## 2. 수행자와 사유 기록 (NFR6.21)

- 요청 본문은 pydantic 모델로 받고, `reason`은 1~500자 문자열이며 필수입니다. 수행자는 토큰의 `sub`(관리자 ID)이고 본문으로 받지 않습니다.
- 처리 시각은 DB 현재 시각입니다. 기록 열(resolvedBy, resolvedAt, resolutionReason, rateAssignedBy, rateAssignmentReason, createdBy)은 한 번만 채우고, 최종 상태 행은 다시 처리하면 409입니다.

## 3. 기존 스키마 읽기 전용 (NFR6.22, NFR6.23)

- 기존 스키마 질의는 `source.py` 한 곳에만 둡니다. 모든 문장은 모듈의 문장 레지스트리(이름 → `text()` SELECT)에 등록하고, `FOR UPDATE`·`FOR SHARE`·`LOCK IN SHARE MODE`를 쓰지 않습니다.
  - 단위 테스트가 레지스트리의 모든 문장을 검사합니다. 시작이 `SELECT`이고 잠금 구문이 없어야 합니다.
  - 런타임 방어: 엔진에 `before_cursor_execute` 훅을 둡니다. 기존 스키마 이름을 가리키는 문장이 SELECT가 아니거나 잠금 구문이 있으면 실행 전에 예외를 냅니다. 계정 변경은 필요 없습니다.
- 스키마 이름은 `^[A-Za-z0-9_-]{1,64}$`로 검증합니다. 틀리면 시작할 때 설정 오류입니다. 검증된 이름만 `` `name` `` 형태로 문장에 넣고, 모든 값은 바인드 변수입니다.
- REPEATABLE READ에서 잠금 없는 SELECT는 행을 잠그지 않아, 기존 서비스의 예약·결제 쓰기를 막지 않습니다.
- 운영 계정에 기존 스키마 읽기 권한을 주는 일은 운영 국면에서 사람이 합니다(ADR-002). 검증은 검증 계정으로 하고, U9가 계정이나 권한을 만들지 않습니다.

## 4. 본문 값과 로그 (NFR6.24)

- 형식 오류 detail에는 필드 이름과 오류 종류(`missing`, `int_range`, `enum`)만 넣습니다. pydantic 오류 메시지의 입력값(`input`)은 버립니다.
- 예상하지 못한 오류는 예외 클래스 이름만 남깁니다(`type(e).__name__`).
- 로그 형식은 `source_ingestion.run ...`, `source_ingestion.admin action=... target=...`입니다. 관리자 사유 원문은 로그에 남기지 않고 DB에만 저장합니다.
- 격리 목록 응답에는 payload를 넣지 않습니다. 귀속 확인 목록의 proposed 값은 관리자 판단용으로 넣습니다(NFR6.24 예외).

## 5. 값 검증 (NFR6.25)

- 수수료율 버전 지정은 `commission_rate_version`에 그 ID가 있어야 합니다. 없으면 400입니다.
- 귀속 지정의 ID·금액은 사건 검증과 같은 범위입니다. refundAmount ≤ paidAmount이고, checkOutDate는 날짜, paidAt은 시간대가 있는 시각입니다.
- paymentId·reservationId의 원천 거래가 이미 있으면 409입니다. 유일 제약 위반도 409로 바꿉니다.
