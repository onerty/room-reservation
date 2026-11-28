## Review

**Verdict:** NOT-READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:40:59Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/logical-components.md > 1절 `TokenVerifier`(결과 `VerifiedToken(typ, sub, hostId)`), security-design.md > 5절 로그아웃 행 | 로그아웃은 "남은 시간(exp − 현재)만큼 블랙리스트"를 하라고 하지만, 검증기가 돌려주는 `VerifiedToken`에는 exp가 없습니다. 기존 `AuthService.logout`은 `jwtTokenProvider.getExpiration(accessToken)`으로 TTL을 얻는데, 이 메서드를 대체할 경로가 설계에 없습니다. 개발자가 토큰을 다시 파싱하거나 TTL을 임의로 정해야 합니다. | `VerifiedToken`에 exp(또는 남은 시간)를 넣거나 `TokenVerifier`에 만료 조회 메서드를 정의하고, 로그아웃이 이를 써서 Redis TTL을 정하는 경로를 security-design.md 5절에 적으세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 6절 시드 처리 순서, scalability-design.md > 시드 동시 실행 | 시드는 "한 트랜잭션" 안에서 저장하고 유일 위반(`DataIntegrityViolationException`)을 잡아 "이미 있음"으로 계속한다고 합니다. 그런데 Spring Data 리포지토리의 `save`는 바깥 트랜잭션에 참여하므로, 예외가 리포지토리 프록시를 지나는 순간 트랜잭션이 rollback-only로 표시됩니다. `AUTO_INCREMENT` 키라 INSERT도 즉시 나가서 예외가 그 자리에서 납니다. 그 뒤 커밋에서 `UnexpectedRollbackException`이 나므로, NFR6.12가 요구한 "시작을 계속한다"가 동작하지 않고 앱이 시작 실패합니다. | 유일 위반 처리를 트랜잭션 경계 밖에서 하세요. 예를 들어 저장 한 건을 `REQUIRES_NEW`로 나누거나, 트랜잭션 밖에서 예외를 잡은 뒤 재조회로 확인하세요. 같은 방식을 단위 테스트 시나리오에 반영하세요. | New |
| R-03 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/logical-components.md > 2절 빈 등록 조건, security-design.md > 3절 | 보안 설계 3절은 발급 kid의 공개 키를 `IDENTITY_JWT_PUBLIC_KEYS_DIR`에서 읽어 개인 키와 짝인지 확인하고 틀리면 시작하지 않는다고 합니다. 반면 빈 조건 표는 `SigningKeyLoader`를 `private-key-file`만으로 켜고, 공개 키 디렉터리는 "customer만 필요"라고 합니다. host·admin이 공개 키 디렉터리를 설정해야 하는지, 설정하지 않으면 짝 검사를 건너뛰는지 정해져 있지 않습니다. 건너뛰면 NFR6.6의 짝 불일치 거부가 host·admin에서 사라지고, 설정을 요구하면 "customer만 필요"와 모순됩니다. 또 `public-keys-dir`만 설정하면 `TokenVerifier`가 `SigningKeyLoader` 없이 만들어질 수 있는지도 모호합니다. | 앱별(customer, host, admin, batch)로 필요한 환경 변수 3개와 만들어지는 빈을 표로 확정하세요. host·admin도 공개 키 디렉터리를 필수로 할지 결정하고, `SigningKeyLoader`와 `TokenVerifier`가 키 표를 어디서 공유하는지 적으세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/reliability-design.md > 시작 확인, logical-components.md > 2절 `AccountLoginService` 행 | 키 설정 누락을 "필수 의존성이 없다는 시작 오류"에 기대고 있습니다. 컴포넌트 스캔 대상 클래스에 `@ConditionalOnBean(TokenIssuer)`를 쓰면 빈 등록 순서에 따라 조건이 틀리게 평가될 수 있습니다. 누락 시 실제로 없는 빈은 `TokenIssuer`가 아니라 `AccountLoginService`나 `TokenVerifier`일 수 있어서, `FailureAnalyzer`가 어떤 예외·타입에 반응하는지도 정해져 있지 않습니다. | `AccountLoginService`도 `@ConditionalOnProperty`(키 속성)로 조건을 맞추세요. 누락 검사는 속성 검증(`@Validated` 필수 값 또는 명시적 확인 빈)으로 직접 하고, 메시지에 변수 이름을 넣는 방식을 설계에 적으세요. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 6절 시드 | HOST 시드 표에는 유일 인덱스가 두 개(`login_id`, `host_id`)이고, 어느 쪽 유일 위반이든 "이미 있음"으로 처리합니다. 같은 Host에 다른 loginId의 자격 증명이 이미 있을 때도 조용히 넘어가, 설정을 잘못 준 것을 알려 주지 않습니다. 또 시드 변수가 전부 없을 때 건너뛰는 동작도 설계에 없습니다(rules.md BR5.1에만 있음). | 위반한 인덱스(`login_id`)별로 "이미 있음"과 "다른 계정과 충돌(시작 실패 또는 경고)"을 나누고, 변수가 전부 없으면 시드를 건너뛴다는 점을 적으세요. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/security-design.md > 4절 `fail()`, 2절 키 교체 | (1) 로그인 실패마다 `YeogiException`이 기존 처리기에서 스택 트레이스와 함께 WARN으로 기록되고, 서비스의 `identity.login` INFO 한 줄도 있어 실패 한 건이 이중으로 기록됩니다. 로그인 시도가 많으면 로그가 불어납니다. (2) 공개 키는 시작할 때 한 번만 읽으므로, 키 교체와 "파일을 빼면 거부"는 customer·정산 서비스 재시작이 있어야 반영됩니다. 새 kid로 발급하기 전에 검증하는 쪽에 새 공개 키가 먼저 배포되어야 한다는 순서도 적혀 있지 않습니다. | (1) 로그인 실패용 `logConsumer`를 지정해 스택 트레이스를 줄이거나 한 곳에서만 기록하세요. (2) 교체 절차(공개 키 먼저 배포, 재시작 필요)를 한 줄로 명시하세요. | New |
| R-07 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-design/traceability.json > upstream_ids, coverage | `observability-requirements.md`의 NFR6.16, NFR6.17이 upstream_ids와 coverage에 없습니다. 설계 문서(observability-design.md)는 둘 다 인용합니다. | NFR6.16, NFR6.17을 upstream_ids와 coverage에 추가하고, 근거 문서와 같은 목록으로 맞추세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 정산 서비스 검증기(`settlement-service/src/settlement/auth.py`) 대조 | 단계·iat 30초·exp 여유 0초·kid 형식·sub 64자·hostId 정수 규칙이 설계와 일치 | 토큰 형식 호환은 문제없음 |
| 코드 대조(`GlobalExceptionHandler`, `YeogiException`, `PasswordEncoderConfig`, 네 앱의 `@SpringBootApplication`) | 설계의 전제(공통 오류 처리 로그, 공통 인코더, `com.onerty.yeogi` 스캔)와 일치. `AuthService.logout`의 TTL은 `JwtTokenProvider.getExpiration`에 의존 | 첫 번째 Major의 근거 |

### Summary

토큰 형식과 검증 단계는 U8 검증기와 맞고 NFR 대부분이 설계에 연결되어 있습니다. 다만 로그아웃에 필요한 exp 전달 경로, 시드 유일 위반 처리가 같은 트랜잭션에서는 동작하지 않는다는 점, 앱별 키·공개 키 디렉터리 요구가 모호한 점이 구현자의 추측을 요구합니다. 이 세 가지를 고친 뒤 다시 검토하세요.
