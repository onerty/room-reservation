## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-requirements/performance-requirements.md > NFR7.27 (and NFR7.26) | 빈틈 대기 10분·수집 주기 1분의 기본값을 "기존 통합 테스트·기준선 실행 로그에서 모은 최대 트랜잭션 시간"으로 정한다고 하지만, 기존 테스트와 기준선 로그에는 트랜잭션 시간을 재는 곳이 없어 측정 방법이 실제로는 존재하지 않습니다. 측정값에서 기본값을 정하는 규칙(예: 최대값의 몇 배)과 값을 바꿀 기준도 없어, 어떤 결과가 나와도 통과로 읽힙니다. NFR7.26의 "정상 경로 지연 ≤ 수집 주기"는 한 실행이 걸리는 시간(NFR7.25 최대 10초)과 읽기 시점 스냅샷을 빼고 있어 60초 이하로 보장되지 않습니다 | 측정 수단을 구체적으로 정합니다(예: 예약 생성·사건 기록 트랜잭션 시작부터 커밋까지를 재는 시험 하니스를 두고 N회 동시 부하로 최대·p99 기록). 판단 규칙을 적습니다(예: 대기 시간 = 측정 최대 × 배수와 최소 하한, 600초가 이보다 작으면 올림). 값을 바꾸면 어디에 근거를 남기는지(code-summary)를 정합니다. NFR7.26은 "주기 + 실행 시간" 이하로 고치거나 이 차이를 명시합니다 | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-requirements/reliability-requirements.md > NFR7.35 | 끝단 간 요구사항의 통과 기준이 "단계 3 통과, 실행 뒤 스키마 없음"뿐입니다. 현재 `scripts/verify.sh`의 `stage_e2e`는 "건너뜀"을 출력하고 성공하므로 그대로 두어도 통과로 보입니다. 기능 설계 6절이 정한 확인 항목(롤백 사건 미수집, 늦은 커밋 PENDING→RESOLVED, 재실행 불변, 원천 거래 1건·상태 이력 1건·확정 위치)이 요구사항에 없어 검증 범위가 흐려집니다. 정리도 성공했을 때만 확인하도록 적혀 있고, 실패·중단 때 정리와 동시 실행 격리(`VERIFY_DB_NAME` 접미사·포트 오프셋)가 빠져 있습니다 | NFR7.35에 합격 조건을 적습니다. 건너뜀 문구가 없어지고 테스트가 최소 1건 이상 실행·통과해야 하며(수집 0건이면 실패), 기능 설계 6절 4항의 확인 항목을 나열하거나 참조합니다. 실패·중단 뒤에도 두 e2e 스키마가 지워지는지(trap), 개발 스키마 이름이면 멈추는지를 검증 방법에 넣습니다. 늦은 커밋의 수집 신호 대기에 제한 시간을 둡니다 | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-requirements/security-requirements.md > NFR6.22 | 기존 스키마 읽기 전용을 코드 수준(문장이 SELECT인지 검사, 행 수 비교)으로만 확인합니다. 같은 엔진·같은 계정(ADR-002)이라 DB가 쓰기를 막지 않고, 문장 검사는 우회될 수 있습니다. 또 `SELECT … FOR UPDATE`·`LOCK IN SHARE MODE` 같은 잠금 읽기도 SELECT라 통과하는데, 기존 서비스 표에 잠금을 걸면 운영 중인 예약·결제 쓰기를 막습니다 | 통합 테스트는 기존 스키마에 SELECT 권한만 가진 검증용 계정으로 한 번 실행해 쓰기 시도가 DB에서 거부됨을 확인합니다(기능 설계 8절이 이미 검증용 계정을 언급). 기존 스키마 질의에는 잠금 읽기를 쓰지 않는다는 문장을 NFR6.22에 더합니다 | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-requirements/security-requirements.md > NFR6.23, NFR6.24 | NFR6.23의 "따옴표로 감싸"가 백틱인지 ANSI 큰따옴표인지 정하지 않았고(MySQL `sql_mode`에 따라 다름), 검증 케이스도 백틱·세미콜론·공백·65자 같은 주입 후보를 나열하지 않았습니다. NFR6.24는 로그·오류 응답·격리 detail만 다루고, 격리 목록·귀속 확인 목록 API 응답과 관리자 사유(자유 입력)가 본문 값 제외 범위에 들어가는지 적지 않았습니다 | NFR6.23에 백틱 사용과 거부해야 할 입력 목록을 명시합니다. NFR6.24에 두 목록 API 응답이 본문(payload)을 담지 않는다는 항목과 테스트를 더합니다(기능 설계 본문 제외와 맞춤) | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-requirements/scalability-requirements.md > NFR7.29 (with tech-stack-decisions.md 주기 실행·직렬 실행, reliability-requirements.md NFR7.33) | 프로세스 안 주기 작업과 `SELECT … FOR UPDATE` 잠금 조합에서 잠금 대기 시간 한도(MySQL 기본 50초가 주기 60초에 근접), 같은 프로세스에서 이전 실행이 끝나기 전에 다음 틱이 오는 경우, 종료 시 작업 스레드 정리가 정해져 있지 않습니다. NFR7.33은 잠금 오류를 실행 실패(ERROR)로 보므로 정상적인 다중 인스턴스 경합이 오류 로그로 남을 수 있습니다. NFR7.25·NFR7.28은 "측정해 출력"만 있어 단언 기준이 불분명하고 NFR7.25의 합격선(10초)과 실패 조건(60초)이 서로 다릅니다 | 잠금을 못 얻으면 건너뛰는지(대기 한도 포함) 정하고 그 경우의 로그 수준을 적습니다. 같은 프로세스 중복 실행 금지와 수명 주기 종료 시 정리를 한 줄로 요구합니다. NFR7.25·7.28은 합격선 한 개로 통일하고 단언할지 출력만 할지 정합니다 | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| sensors (traceability.json 등) | 파견 설명에 따르면 통과 | 이 검토에서 다시 돌리지 않았고 설명을 그대로 받았습니다. 구조 문제는 확인하지 못했습니다 |
| 교차 확인(수동) | 관리자 API 여섯 개(기능 설계 63~68행)와 NFR6.20 목록 일치, NFR6.25의 400·409와 BR4.2·BR8.1 일치, `require_admin`은 ADMIN 아니면 403 | 보안 요구사항과 기능 설계·U8 코드는 서로 모순 없음 |

### Summary

번호·근거·기능 설계와의 정합성은 대체로 맞고 보안 범위(관리자 전용, 수행자·사유 기록, 읽기 전용, 스키마 이름 검증, 본문 값 로그 금지)도 갖췄습니다. 다만 NFR7.27의 측정 방법이 현실에서 실행 불가능하고 NFR7.35의 합격 기준이 현재 건너뛰는 스크립트도 통과시킬 수 있어, 이 두 Major를 고친 뒤 진행하는 것을 권합니다(Major 2건이라 규칙상 READY입니다). 날짜는 파견 설명에 `Date for this review:` 줄이 없어 오늘 날짜(2026-11-29)로 적었습니다.
