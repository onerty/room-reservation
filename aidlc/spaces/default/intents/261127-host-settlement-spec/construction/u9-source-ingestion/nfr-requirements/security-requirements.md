# U9 보안 요구사항: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/functional-design/`(BR1.6, BR3, BR8, BR9), `inception/contract-design/contract-summary.md`(C4, C7), `inception/domain-design/decisions.md`(ADR-002, ADR-003 보안, ADR-005, ADR-013 보안), `inception/requirements-analysis/requirements.md`(NFR6), 구현 단계 Security 규칙

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.20 | 관리자 API 여섯 개(격리 목록·처리, 귀속 확인 목록·지정, 대사, 빈틈 확인)는 ADMIN 토큰만 받습니다. 토큰 없음은 401, HOST·CUSTOMER는 403입니다 | API 테스트: 각 경로에 토큰 없음·HOST·CUSTOMER·ADMIN | NFR6, C7, U8 `require_admin` |
| NFR6.21 | 관리자 처리(재처리·제외·귀속 지정·빈틈 롤백 확인·수수료율 버전 지정)는 수행자(토큰 sub), 시각(DB 시각), 사유를 남깁니다. 사유는 필수이고 1~500자입니다. 남긴 기록은 바꾸거나 지우지 않습니다 | API 테스트: 사유 없음 400, 처리 뒤 기록 값 확인, 두 번째 처리 409 | FR23.3, ADR-013 보안, NFR5 |
| NFR6.22 | 정산 서비스는 기존 스키마에 읽기만 하고, 잠금 조회(`FOR UPDATE`·`FOR SHARE`)도 하지 않습니다. 기존 서비스의 예약·결제 쓰기를 막지 않기 위해서입니다 | 단위 테스트: 기존 스키마 질의 문장이 모두 잠금 없는 SELECT입니다. 통합 테스트: 수집·대사 뒤 기존 표의 행 수·값이 그대로입니다. SELECT 권한만 가진 계정으로 확인하는 일은 DB 계정 권한 변경이라 하지 않습니다(사람 승인 대상). 운영 계정의 권한 부여는 운영 국면에서 합니다 | ADR-002, ADR-003 |
| NFR6.23 | 기존 스키마 이름 설정(`SETTLEMENT_SOURCE_SCHEMA`)은 식별자 규칙(`^[A-Za-z0-9_-]{1,64}$`)만 받고, 문장에는 MySQL 백틱으로 감싸 넣습니다. 사건 값은 항상 바인드 변수로 넘깁니다 | 단위 테스트: `a;DROP`, `` a`b ``, 공백, 빈 값, 65자 이름은 시작 실패입니다. 문장 생성 결과는 `` `yeogi_verify`.`settlement_event` `` 형식입니다 | 구현 단계 Security 규칙(입력 검증, SQL 주입 방지) |
| NFR6.24 | 로그·오류 응답·격리 detail과 관리자 목록 응답(격리 사건·귀속 확인)에는 사건 본문 값을 그대로 넣지 않습니다. 허용 범위는 사건 ID, 순번, 유형, 예약·결제·환불 ID, 사유 코드, 필드 이름뿐입니다. 귀속 확인 목록의 proposed 값(금액·ID·날짜)은 예외로, 관리자 판단에 필요해 넣습니다. 관리자가 쓴 사유 원문은 로그에 남기지 않습니다. 예외 메시지도 저장하지 않습니다 | 단위·로그 캡처 테스트: 잘못된 금액·문자열을 넣은 사건의 로그와 detail에 그 값이 없음 | ADR-003 보안(개인정보 없음), BR3.5 |
| NFR6.25 | 수수료율 버전 지정과 귀속 지정은 존재하는 버전·값만 받습니다. 없는 버전은 400이고, 이미 원천 거래가 있는 결제·예약은 409입니다 | API 테스트 | BR4.2, BR8.1, 사람 결정(2026-11-29) |
