# U3 신뢰성 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/reliability-requirements.md`(NFR6.13~NFR6.15), `logical-components.md` 2·3절

| 항목 | 설계 | 근거 |
|---|---|---|
| 시작 확인 | `IdentityConfiguration`은 `yeogi.identity.enabled=true`인 앱(customer·host·admin)에서만 켜집니다(logical-components.md 2절). 그 안의 `SigningKeyLoader`는 빈을 만들 때 세 변수를 읽고 검사합니다. 값이 없거나, 파일이 없거나, 형식이 틀리거나, 짝이 맞지 않으면 `IdentityKeyException`(변수 이름·경로·이유)을 던져 시작을 멈춥니다. `IdentityKeyFailureAnalyzer`는 이 예외를 사람이 읽을 원인과 조치로 바꿔 출력합니다 | NFR6.13 |
| batch | 키 속성이 없으므로 키 관련 빈이 생기지 않고, 정상 시작합니다 | NFR6.13 |
| 시드 | `ApplicationRunner`로 앱 시작 직후 실행합니다. 확인 조회는 읽기 트랜잭션이고, 저장 한 건은 별도 트랜잭션(`REQUIRES_NEW`)입니다(security-design.md 6절). 저장이 실패하면 그 트랜잭션이 롤백되어 행이 남지 않습니다. 이미 있는 경우가 아니면 예외로 앱 시작을 멈춥니다 | NFR6.14 |
| 로그인 중 DB 오류 | `DataAccessException`을 잡지 않습니다. 기존 `GlobalExceptionHandler`의 `Exception` 처리기가 500으로 응답하고 로그를 남깁니다 | NFR6.15 |
