# 보안 요구사항: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1~WF4), `construction/u8-commission-policy/functional-design/rules.md`(BR1, BR2, BR4), `inception/requirements-analysis/requirements.md`(FR11.2, NFR2, NFR5, NFR6), `inception/contract-design/contract-summary.md`(C4 토큰 계약, C7 공통 규칙), `inception/domain-design/decisions.md`(ADR-002, ADR-005), 같은 폴더의 `tech-stack-decisions.md`
>
> U8은 정산 서비스의 공통 인증·오류 골격과 수수료율 관리 API를 만듭니다. 이 골격은 U9~U11도 그대로 쓰므로, 공통 부분의 요구사항을 함께 정합니다.

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR6.1 | 수수료율 등록·목록 API는 typ가 ADMIN인 토큰만 허용합니다. CUSTOMER·HOST 토큰은 403, 토큰이 없거나 검증에 실패하면 401입니다 | API 테스트: ADMIN 성공, CUSTOMER·HOST 403, 토큰 없음·만료·서명 오류·잘못된 iss 401. 거부율 100% | NFR6, FR11.2, BR4.1, BR4.2 |
| NFR6.2 | 토큰 서명은 RS256만 받습니다. 헤더의 alg가 다른 값(none, HS256 등)이면 거부합니다. kid에 맞는 공개 키가 없으면 거부합니다. exp는 여유 시간 없이 검사합니다 | 테스트: alg none·HS256(공개 키를 비밀 키로 쓴 토큰) 401, 모르는 kid 401, 만료 1초 지난 토큰 401 | C4, ADR-005 보안(검증만 가능한 비대칭 키) |
| NFR6.3 | 공개 키는 kid별로 여러 개 둘 수 있고, 서비스 시작 시 읽습니다. 공개 키를 하나도 읽지 못하면 서비스가 시작되지 않습니다 | 테스트: 두 kid의 키로 서명한 토큰 모두 성공. 키 디렉터리가 비었을 때 시작 실패 | C4 키 교체 절차, 계약 5절(공개 키 없음 시 401이 아니라 설정 오류로 일찍 실패) |
| NFR6.4 | 접속 정보와 키 위치는 환경 변수로만 받습니다: `SETTLEMENT_DB_URL`(앱 계정), `SETTLEMENT_MIGRATION_DB_URL`(마이그레이션 계정, 없으면 `SETTLEMENT_DB_URL`), `SETTLEMENT_JWT_PUBLIC_KEYS_DIR`(`<kid>.pem` 파일 디렉터리). 저장소·로그·오류 응답에 값을 남기지 않습니다 | 저장소 검색에서 비밀값 0건. 시작 실패 메시지에 접속 문자열의 비밀번호가 없음 | 구현 단계 Security 규칙, U1 NFR6.1과 같은 방식 |
| NFR6.5 | 정산 서비스 앱 계정은 정산 전용 스키마에만 쓰기 권한을 갖습니다. 기존 서비스 스키마에는 쓰지 않습니다(U9가 아웃박스 읽기 권한을 추가). 계정 분리는 Infrastructure Design에서 설정하고, 로컬은 같은 계정을 허용합니다 | Infrastructure Design의 권한 목록. 코드에서 기존 스키마에 쓰는 경로 0건 | ADR-002, C1(Python 쪽은 읽기만) |
| NFR6.6 | 요청 입력은 경계에서 검증합니다. rate는 문자열 패턴, effectiveFrom은 시간대가 있는 ISO 8601만 받고, 모르는 필드는 무시하지 않고 거부합니다. DB 질의는 매개변수 바인딩만 씁니다 | API 테스트: BR1.1·BR2.6 위반 400, 모르는 필드 400. 문자열 이어 붙인 SQL 0건(Ruff 규칙 `S608`) | 구현 단계 Security 규칙, BR1.1, BR2.6 |
| NFR6.7 | 오류 응답은 `{ code, message }`만 담습니다. 401·403의 message는 사유 세부(어느 검증이 실패했는지)를 알려 주지 않고, 500은 스택·SQL을 담지 않습니다. 세부 사유는 서버 로그에만 남깁니다 | API 테스트로 응답 본문 확인 | BR4.3, C7 공통 규칙 |
| NFR5.1 | 수수료율 버전을 수정·삭제하는 API, 내부 함수, 마이그레이션 구문이 없습니다. 관리자 계정이 바뀌어도 기존 버전의 createdBy는 그대로입니다 | 코드 리뷰. 정의되지 않은 메서드(PUT, PATCH, DELETE) 405 테스트 | NFR5, BR2.1, BR2.7 |
| NFR2.1 | 수수료율은 입력에서 저장까지 부동소수점을 거치지 않습니다. JSON 숫자로 보낸 rate는 거부합니다 | 테스트: "0", "0.01", "10.5", "99.99"의 저장값 0, 1, 1050, 9999. 숫자 10.5는 400 | NFR2, BR1.1, BR1.3 |

## 위협과 대응

| 위협 | 대응 |
|---|---|
| 관리자 아닌 사용자가 수수료율을 바꿔 지급액을 조작 | NFR6.1, NFR6.2 |
| 알고리즘 바꿔치기(alg none, 공개 키를 HS256 비밀 키로 사용)로 토큰 위조 | NFR6.2(RS256 고정) |
| 지난 시각의 수수료율을 몰래 바꿔 확정 금액과 재계산 금액이 달라짐 | BR2.2, BR2.5, NFR5.1 |
| 로그아웃·권한 회수 후에도 최대 30분 토큰 사용 | 계약 C4에서 수용한 위험. 수수료율 등록은 등록자가 기록되어 추적할 수 있습니다(BR2.7) |
| 접속 정보·키 유출 | NFR6.4 |
| 오류 응답으로 내부 구조 노출 | NFR6.7 |

## 해당 없음

- 개인정보: U8은 관리자 ID(sub) 외의 개인정보를 저장하지 않습니다.
- 전송 구간 암호화(HTTPS), 요청 횟수 제한, CORS: 배포는 이번 범위 밖(운영 국면 제외)이고 프런트엔드가 없습니다. 배포를 정할 때 다룹니다.
- 호스트 정산서 귀속 확인(FR11.3)은 U10이 이 인증 골격 위에 추가합니다.
