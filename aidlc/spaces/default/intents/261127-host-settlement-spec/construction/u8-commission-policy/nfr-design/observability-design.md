# 관측성 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/observability-requirements.md`(NFR3.7, NFR3.8, NFR5.3, NFR6.8), `construction/u8-commission-policy/nfr-requirements/security-requirements.md`(NFR6.7), 같은 폴더의 `security-design.md`(4절 요청 ID)

## 1. 로그 형식

- 표준 로깅을 쓰고, 한 줄 형식은 `시각(UTC ISO 8601) 수준 로거이름 request_id=<ID> <메시지> key=value ...`입니다.
- 요청 ID는 요청 범위의 문맥 변수에 두고, 로그 필터가 모든 레코드에 붙입니다. 요청 밖(시작, U9 배치)에서는 `request_id=-`입니다.
- key=value의 값은 서비스가 만든 값(ID, 분류 코드, 숫자, 시각)만 씁니다. 사용자 입력 문자열을 그대로 넣지 않고, 넣어야 하면 줄바꿈을 제거합니다(로그 위조 방지).

## 2. 남기는 사건

| 사건 | 수준 | 필드 | 요구사항 |
|---|---|---|---|
| `commission_rate.registered` | INFO | versionId, rate, effectiveFrom, createdBy | NFR5.3 |
| `commission_rate.rejected` | INFO | code(409 code), effectiveFrom | 추적용 |
| `auth.rejected` | WARNING | reason(`missing_token`, `bad_header`, `unknown_kid`, `bad_signature`, `expired`, `bad_issuer`, `missing_claim`, `bad_typ`, `missing_host_id`, `forbidden_typ`), path | NFR6.8 |
| `request.failed` | ERROR | 예외 종류, 스택, path | NFR3.7 |
| `startup.failed` | ERROR | 확인 단계, 원인(비밀번호 가림) | NFR3.5 |

- 토큰, `Authorization` 헤더, 요청 본문 전체는 남기지 않습니다(NFR6.8).
- 웹 서버의 접근 로그는 메서드, 경로, 상태 코드만 남깁니다.

## 3. 상태 확인 (NFR3.8)

- `GET /health`: DB에 `SELECT 1`(대기 2초). 성공하면 200 `{ "status": "ok" }`, 실패하면 503 `{ "status": "unavailable" }`. 원인은 로그에만 남깁니다.
- 인증을 걸지 않으며 `/api/v1` 밖에 둡니다. 업무 데이터와 버전 정보를 돌려주지 않습니다.

## 4. 확인 방법

| 요구사항 | 테스트 |
|---|---|
| NFR5.3 | 등록 후 로그 레코드에 versionId, rate, effectiveFrom, createdBy, request_id |
| NFR6.8 | 401·403 후 로그에 reason이 있고 토큰 문자열이 없음 |
| NFR3.7 | 500 응답의 `X-Request-ID`가 ERROR 로그의 request_id와 같음 |
| NFR3.8 | DB 정상 200, DB 연결 불가 503 |
