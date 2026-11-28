# U10 보안 요구사항: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8, 5절), `inception/domain-design/decisions.md`(ADR-007, ADR-014, ADR-015)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.26 | 관리자 API(목록, 상세, 초안 생성, 확정, 지급·회수 기록)는 ADMIN 토큰만 받습니다. 토큰 없음 401, HOST·CUSTOMER 403입니다 | API 시험: 라우터의 관리자 경로를 모두 순회합니다 | NFR6, FR11.2, BR7.5 |
| NFR6.27 | 호스트 API는 HOST 토큰의 hostId가 정산서의 귀속 호스트와 같고 정산서가 DRAFT가 아닐 때만 보여 줍니다. 아니면 403이 아니라 404입니다. 숙소의 현재 소유자는 보지 않습니다 | API 시험: 다른 호스트, 초안, 소유가 바뀐 숙소(FR11.3 예시), hostId 없는 HOST 토큰(401), ADMIN·CUSTOMER 토큰(403), 목록에 다른 호스트·초안이 섞이지 않음. 목록은 한 번에 최대 200건(`limit` 기본 50, `offset`)이고 관리자 목록도 같습니다 | NFR6, FR11.1, FR11.3, FR20.3, BR7.1 |
| NFR6.28 | 정산서를 바꾸는 모든 처리는 수행자와 DB 시각을 이력에 남깁니다. 관리자 요청은 actorType ADMIN·actorId 토큰 sub, 주기 작업은 SYSTEM·`system`, U11 이의 승인 조정은 ADMIN·승인한 관리자 sub입니다. 확정의 경고 넘김 사유는 앞뒤 공백을 뺀 1~500자이고(공백만이면 400) 이력에 남깁니다. 지급 기록 memo는 500자 이하입니다 | API 시험: 이력 행의 actorId·changedAt·reason | FR19.2, FR19.3, BR6.3, BR8.3 |
| NFR6.29 | 요청 본문은 엄격 모델이고(모르는 필드 거부), If-Match는 양의 정수만 받습니다. 대상 월은 YYYY-MM 형식만 받습니다 | API 시험: 잘못된 형식 400 | 계약 C7 공통 규칙 |
| NFR6.30 | 응답과 로그에는 원천 사건 본문을 담지 않습니다. 대사 경고에는 유형, 건수, ID만 담습니다 | API·로그 시험 | BR8.2, U9 NFR6.24와 같은 기준 |
| NFR5.4 | U10이 만든 표에는 행 삭제 경로(API·코드·스크립트)가 없습니다. 초안 갱신도 항목을 지우지 않습니다 | 단위 시험: 패키지 소스에 DELETE·TRUNCATE 없음, 라우터에 DELETE 없음. 마이그레이션 검사(파괴적 문장 없음) | NFR5, BR3.2 |
