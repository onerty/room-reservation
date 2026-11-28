## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T15:58:11Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/nfr-design/security-design.md > 5. 로그와 예외 메시지 | 본문 값이 로그에 남지 않는다는 설계는 라이브러리 코드만 봅니다. 실제로는 모든 하위 모듈에 p6spy가 들어 있고(루트 build.gradle), yeogi-customer와 yeogi-batch는 spy.properties(Slf4JLogger, logLevel=debug)를 쓰며, yeogi-batch는 P6SpyDriver를 쓰고 `com.p6spy: DEBUG`를 켭니다. 이 경우 payload(금액, 예약·결제 ID)가 담긴 INSERT가 바인딩 값과 함께 로그에 찍힙니다. yeogi-common, customer, admin, host의 `show-sql: true`도 SQL 문을 로그에 남깁니다. 통합 테스트는 "라이브러리가 만든 메시지"만 확인해서 이 경로를 잡지 못합니다. | 이 INSERT의 바인딩 값이 p6spy와 SQL 로그에 남는 경로를 설계에 적으세요. 어떻게 막을지(p6spy `excludecategories`/`filter`/`exclude`로 settlement_event 제외, 운영 로그 수준 기준, 또는 위험을 받아들이는 근거와 책임 단위)를 정하고, NFR7.6의 검증 방법에 반영하세요. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/nfr-design/logical-components.md > 1. 구성 요소(InvalidSettlementEventException) 및 security-design.md > 1. 트랜잭션 참여 | `InvalidSettlementEventException`이 비검사(RuntimeException) 예외인지 정해져 있지 않습니다. BR1.2~BR1.4는 "잘못된 인자 예외"(IllegalArgumentException 계열)로 적어서 상위 규칙과도 이름이 어긋납니다. "예외를 내면 Spring이 rollback-only로 표시한다"는 NFR7.9 근거는 비검사 예외일 때만 성립합니다. 검사 예외면 MANDATORY 메서드가 롤백 표시를 하지 않고, 호출한 쪽이 잡으면 상태 변경만 커밋될 수 있습니다. | 이 예외를 RuntimeException(권장: IllegalArgumentException 하위)으로 명시하고, BR1.x의 "잘못된 인자 예외"와의 관계를 한 줄로 맞추세요. 검증 실패를 호출한 쪽이 잡아도 상태 변경이 롤백(UnexpectedRollbackException)되는지 통합 테스트 항목에 넣으세요. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/nfr-design/logical-components.md > 2. 빈 등록과 실행 맥락(ObjectMapper 사본) | 사본을 주입받은 앱 ObjectMapper의 `copy()`로 만들면 `spring.jackson.*`의 속성 이름 규칙, null 포함 규칙 같은 앱 설정이 그대로 따라옵니다. "시각 직렬화 설정만 고정"하면 앱 설정이 바뀔 때 payload 필드 이름이 C2 스키마와 달라질 수 있어, 사본을 쓰는 이유(앱 설정에 흔들리지 않음)와 어긋납니다. 지금 저장소에는 사용자 정의 Jackson 설정이 없어 당장은 문제가 없습니다. | 주입받은 것을 복사하지 말고 라이브러리 전용 ObjectMapper를 새로 만들어(JavaTimeModule, 날짜 타임스탬프 끔, UTC 고정) 형식 관련 설정을 전부 고정하거나, 복사를 유지한다면 상속되는 설정을 어떻게 덮어쓰는지 적으세요. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u2-settlement-outbox/nfr-design/security-design.md > 7. 시각 | `yeogi-common/build.gradle`의 `testKst`는 `com.onerty.yeogi.common.UtcStorageTest` 하나만 실행하도록 필터링되어 있습니다. 설계는 "이 단위의 시간대 테스트를 포함"한다고만 적어서, 필터를 바꾸지 않으면 KST 실행에서 새 테스트가 빠집니다. | 필터에 새 테스트 클래스를 추가하거나 패키지 단위로 넓히는 일을 구현 작업으로 명시하세요. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 해당 도구 없음(NFR Design 단계 정의에 검증 도구 목록 없음) | 실행하지 않음 | 대신 저장소 코드로 사실 확인: yeogi-migration은 yeogi-common 비의존(통과), `testKst` 필터는 UtcStorageTest만, p6spy와 show-sql 설정 존재 |

### Summary

보안·논리 구성은 NFR7.1~NFR7.9를 모두 근거와 함께 덮고, 트랜잭션·순번·추가 전용·시각 설계는 구현 가능한 수준입니다. 다만 p6spy·show-sql이 본문을 로그에 남기는 경로와 예외 타입(비검사 여부)은 구현 전에 정해야 하는 Major 2건이라, Major가 2건 이하여서 READY이지만 두 건 모두 수정을 권합니다.
