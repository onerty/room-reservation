## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:44:19Z
**Iteration:** 2
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/logical-components.md > 1절 `TokenVerifier`(결과 `VerifiedToken(typ, sub, hostId)`), security-design.md > 5절 로그아웃 행 | 로그아웃은 "남은 시간(exp − 현재)만큼 블랙리스트"를 하라고 하지만, 검증기가 돌려주는 `VerifiedToken`에는 exp가 없습니다. 기존 `AuthService.logout`은 `jwtTokenProvider.getExpiration(accessToken)`으로 TTL을 얻는데, 이 메서드를 대체할 경로가 설계에 없습니다. 개발자가 토큰을 다시 파싱하거나 TTL을 임의로 정해야 합니다. | `VerifiedToken`에 exp(또는 남은 시간)를 넣거나 `TokenVerifier`에 만료 조회 메서드를 정의하고, 로그아웃이 이를 써서 Redis TTL을 정하는 경로를 security-design.md 5절에 적으세요. | Resolved (reviewer) |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 6절 시드 처리 순서, scalability-design.md > 시드 동시 실행 | 시드는 "한 트랜잭션" 안에서 저장하고 유일 위반(`DataIntegrityViolationException`)을 잡아 "이미 있음"으로 계속한다고 합니다. 그런데 Spring Data 리포지토리의 `save`는 바깥 트랜잭션에 참여하므로, 예외가 리포지토리 프록시를 지나는 순간 트랜잭션이 rollback-only로 표시됩니다. `AUTO_INCREMENT` 키라 INSERT도 즉시 나가서 예외가 그 자리에서 납니다. 그 뒤 커밋에서 `UnexpectedRollbackException`이 나므로, NFR6.12가 요구한 "시작을 계속한다"가 동작하지 않고 앱이 시작 실패합니다. | 유일 위반 처리를 트랜잭션 경계 밖에서 하세요. 예를 들어 저장 한 건을 `REQUIRES_NEW`로 나누거나, 트랜잭션 밖에서 예외를 잡은 뒤 재조회로 확인하세요. 같은 방식을 단위 테스트 시나리오에 반영하세요. | Resolved (reviewer) |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/logical-components.md > 2절 빈 등록 조건, security-design.md > 3절 | 보안 설계 3절은 발급 kid의 공개 키를 `IDENTITY_JWT_PUBLIC_KEYS_DIR`에서 읽어 개인 키와 짝인지 확인하고 틀리면 시작하지 않는다고 합니다. 반면 빈 조건 표는 `SigningKeyLoader`를 `private-key-file`만으로 켜고, 공개 키 디렉터리는 "customer만 필요"라고 합니다. host·admin이 공개 키 디렉터리를 설정해야 하는지, 설정하지 않으면 짝 검사를 건너뛰는지 정해져 있지 않습니다. 건너뛰면 NFR6.6의 짝 불일치 거부가 host·admin에서 사라지고, 설정을 요구하면 "customer만 필요"와 모순됩니다. 또 `public-keys-dir`만 설정하면 `TokenVerifier`가 `SigningKeyLoader` 없이 만들어질 수 있는지도 모호합니다. | 앱별(customer, host, admin, batch)로 필요한 환경 변수 3개와 만들어지는 빈을 표로 확정하세요. host·admin도 공개 키 디렉터리를 필수로 할지 결정하고, `SigningKeyLoader`와 `TokenVerifier`가 키 표를 어디서 공유하는지 적으세요. | Resolved (reviewer) |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/reliability-design.md > 시작 확인, logical-components.md > 2절 `AccountLoginService` 행 | 키 설정 누락을 "필수 의존성이 없다는 시작 오류"에 기대고 있습니다. 컴포넌트 스캔 대상 클래스에 `@ConditionalOnBean(TokenIssuer)`를 쓰면 빈 등록 순서에 따라 조건이 틀리게 평가될 수 있습니다. 누락 시 실제로 없는 빈은 `TokenIssuer`가 아니라 `AccountLoginService`나 `TokenVerifier`일 수 있어서, `FailureAnalyzer`가 어떤 예외·타입에 반응하는지도 정해져 있지 않습니다. | `AccountLoginService`도 `@ConditionalOnProperty`(키 속성)로 조건을 맞추세요. 누락 검사는 속성 검증(`@Validated` 필수 값 또는 명시적 확인 빈)으로 직접 하고, 메시지에 변수 이름을 넣는 방식을 설계에 적으세요. | Resolved (reviewer) |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 6절 시드 | HOST 시드 표에는 유일 인덱스가 두 개(`login_id`, `host_id`)이고, 어느 쪽 유일 위반이든 "이미 있음"으로 처리합니다. 같은 Host에 다른 loginId의 자격 증명이 이미 있을 때도 조용히 넘어가, 설정을 잘못 준 것을 알려 주지 않습니다. 또 시드 변수가 전부 없을 때 건너뛰는 동작도 설계에 없습니다(rules.md BR5.1에만 있음). | 위반한 인덱스(`login_id`)별로 "이미 있음"과 "다른 계정과 충돌(시작 실패 또는 경고)"을 나누고, 변수가 전부 없으면 시드를 건너뛴다는 점을 적으세요. | Resolved (reviewer) |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 4절 `fail()`, 2절 키 교체 | (1) 로그인 실패마다 `YeogiException`이 기존 처리기에서 스택 트레이스와 함께 WARN으로 기록되고, 서비스의 `identity.login` INFO 한 줄도 있어 실패 한 건이 이중으로 기록됩니다. 로그인 시도가 많으면 로그가 불어납니다. (2) 공개 키는 시작할 때 한 번만 읽으므로, 키 교체와 "파일을 빼면 거부"는 customer·정산 서비스 재시작이 있어야 반영됩니다. 새 kid로 발급하기 전에 검증하는 쪽에 새 공개 키가 먼저 배포되어야 한다는 순서도 적혀 있지 않습니다. | (1) 로그인 실패용 `logConsumer`를 지정해 스택 트레이스를 줄이거나 한 곳에서만 기록하세요. (2) 교체 절차(공개 키 먼저 배포, 재시작 필요)를 한 줄로 명시하세요. | Resolved (reviewer) |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/traceability.json > upstream_ids, coverage | `observability-requirements.md`의 NFR6.16, NFR6.17이 upstream_ids와 coverage에 없습니다. 설계 문서(observability-design.md)는 둘 다 인용합니다. | NFR6.16, NFR6.17을 upstream_ids와 coverage에 추가하고, 근거 문서와 같은 목록으로 맞추세요. | Resolved (reviewer) |
| R-08 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 4절 로그인, 본문 오류도 같은 401 | 두 로그인 컨트롤러의 `@ExceptionHandler(HttpMessageNotReadableException)`가 `INVALID_CREDENTIALS`를 던지게 되어 있습니다. Spring은 예외 처리 메서드가 던진 예외를 같은 요청의 다른 처리기(GlobalExceptionHandler의 YeogiException 처리기)에 넘기지 않습니다. 그래서 형식이 틀린 JSON 요청은 약속한 401 단일 메시지가 아니라 500으로 끝납니다. | 로컬 처리기가 401 응답(`BaseResponse.error`)을 직접 만들어 반환하도록 바꾸고 실패 로그도 거기서 남기도록 적습니다. 아니면 본문을 `String`이나 `Map`으로 받아 서비스 안에서 해석해 `YeogiException`을 정상 경로로 던지도록 바꿉니다. | New |
| R-09 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 7절 키 교체 절차 | 1단계는 customer와 정산 서비스에 새 kid 공개 키를 추가하고 재시작한다고만 적습니다. 2단계에서 host·admin이 새 개인 키로 재시작할 때는 자기 공개 키 디렉터리에 새 kid가 있어야 짝 검사(NFR6.6)를 통과합니다. 그런데 이 앱들의 디렉터리를 갱신하는 단계가 없고, 디렉터리를 앱끼리 공유하는지도 적혀 있지 않습니다. | 세 발급 앱의 공개 키 디렉터리도 1단계에서 새 kid로 갱신하고 재시작한다고 명시합니다. 디렉터리 공유 여부도 한 줄로 적습니다. | New |
| R-10 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/reliability-design.md > 시드 행, traceability.json > NFR6.14 | 두 곳 모두 시드가 "한 트랜잭션"이고 실패하면 행을 남기지 않는다고 적습니다. security-design.md 6절은 읽기 트랜잭션과 REQUIRES_NEW 저장을 따로 두는 것으로 정의합니다. 같은 설계 안에서 서술이 어긋납니다. | 두 곳을 6절에 맞춰 고칩니다. 저장 한 건이 원자적이고, 앞 단계 실패는 저장 전에 시작 실패가 된다고 적습니다. | New |
| R-11 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/logical-components.md > 2절 빈 등록 조건, IdentitySeeder | `IdentitySeeder`는 "구성 요소 클래스에 @Component를 붙이지 않는다"는 원칙 아래 있는데, `@ConditionalOnProperty(yeogi.identity.seed.account-type)`으로만 조건이 적혀 있습니다. 어느 `@Configuration`의 `@Bean`으로 만드는지 정해져 있지 않습니다. 또 `yeogi.identity.enabled`와의 의존도 적혀 있지 않습니다. | `IdentitySeeder`를 만드는 `@Bean` 메서드의 위치를 정하고(예를 들어 `IdentityConfiguration` 안의 별도 조건 `@Bean`), 이 빈이 `IdentityConfiguration`의 `PasswordEncoder`·`IdentityKeys` 없이는 만들어지지 않는다는 점을 적습니다. | New |

> R-01 Reviewer note: VerifiedToken에 expiresAt이 들어가고, security-design.md 5절 로그아웃이 expiresAt에서 현재 시각을 뺀 값을 블랙리스트 TTL로 씁니다.

> R-02 Reviewer note: security-design.md 6절 4~5단계가 REQUIRES_NEW 트랜잭션과 트랜잭션 밖 예외 처리, 재조회를 정의합니다. 시드는 ApplicationRunner에서 돌아 바깥 트랜잭션이 없으므로 rollback-only 문제도 없습니다.

> R-03 Reviewer note: logical-components.md 2절이 세 앱 모두 세 변수를 필수로 확정하고 앱별 표를 둡니다. 짝 검사도 세 앱 모두에서 합니다.

> R-04 Reviewer note: IdentityConfiguration 전체에 @ConditionalOnProperty를 걸고, 키 누락은 IdentityKeyException으로 검사합니다. FailureAnalyzer 대상 예외도 분명합니다.

> R-05 Reviewer note: 같은 host_id에 다른 loginId가 있으면 시작 실패로 구분하고, 변수가 하나도 없으면 skipped 로그만 남기고 건너뜁니다.

> R-06 Reviewer note: YeogiException(ErrorType, Consumer) 생성자가 코드에 있고, 이 생성자로 WARN 스택 이중 기록을 막습니다. 키 교체 절차는 7절에 있습니다.

> R-07 Reviewer note: traceability.json에 NFR6.16, NFR6.17이 들어 있습니다.
