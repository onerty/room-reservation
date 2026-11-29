# U11 보안 요구사항: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR21, NFR1~NFR8), `inception/contract-design/contract-summary.md`(C7·C8·C9, 5절), U10 NFR(정산서 잠금·이력·API 규칙)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.31 | 이의 제기는 HOST 토큰만 받습니다. 토큰 없음 401, ADMIN·CUSTOMER 403입니다. 정산서가 없거나, 귀속 호스트가 토큰의 hostId와 다르거나, 초안이면 404이고 아무것도 남기지 않습니다 | API 시험: 다른 호스트·초안·없는 ID(404), 역할별 401·403, 요청 전후 이의 행 수 비교 | FR21.1, BR1.1, U10 NFR6.27과 같은 기준 |
| NFR6.32 | 이의 목록과 결정은 ADMIN 토큰만 받습니다. 토큰 없음 401, HOST·CUSTOMER 403입니다 | API 시험: 두 관리자 경로 × 역할 | FR21.2, BR2.1, U10 NFR6.26 |
| NFR6.33 | 요청 본문은 엄격 모델입니다(모르는 필드 400). 결정의 adjustmentAmount는 정수만 받습니다(소수·문자열·불리언 400) | API 시험: 잘못된 형식, 금액 경계(0은 400, ±2^31−1은 통과, ±2^31은 400), REJECT에 금액(400), APPROVE에 금액 없음(400), 내용 2,000·2,001자, 사유 500·501자, 공백만인 내용·사유(400) | 계약 C7 공통 규칙, BR2.2 |
| NFR6.34 | 이의 내용과 결정 사유는 로그에 남기지 않습니다. 로그에는 이의 ID·정산서 ID·결과 분류만 남깁니다 | 로그 캡처 시험 | 구현 단계 Security 규칙, U10 NFR6.30 |
| NFR6.35 | 이의 결정과 이의 제기는 수행자를 이력에 남깁니다. 호스트는 HOST·토큰 hostId, 관리자는 ADMIN·토큰 sub입니다 | API 시험: 이력 행의 actorType·actorId·changedAt | FR21.4, BR1.5, BR2.4 |
| NFR5.7 | U11이 만든 표에는 행 삭제 경로(API·코드)가 없습니다. 마이그레이션은 만들기만 하고 downgrade만 역순 삭제입니다 | 단위 시험: 패키지 소스에 DELETE·TRUNCATE 없음, 라우터에 DELETE 없음. U10과 같은 마이그레이션 검사 | NFR5 |
