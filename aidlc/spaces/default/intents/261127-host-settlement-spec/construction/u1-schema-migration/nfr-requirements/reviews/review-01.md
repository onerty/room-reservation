## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T07:30:44Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-requirements/security-requirements.md > NFR8.1, NFR8.2 / tech-stack-decisions.md > TS-U1-4 | 기존 DB는 `baseline-on-migrate`로 V1을 건너뛰고, 새 DB는 V1로 만듭니다. 두 경로가 같은 스키마가 되는지 확인하는 방법이 없습니다. NFR8.1은 "기준선 스키마가 엔티티와 다르면 기동이 실패해야 합니다"라고 쓰지만, Hibernate `validate`는 테이블·컬럼·타입만 보고 인덱스, 유니크 제약, FK는 보지 않습니다. 또 V1을 `ddl-auto: update`가 만든 스키마의 덤프로 만들면 `mysqldump` 기본값이 `DROP TABLE IF EXISTS`를 넣어 NFR5.1(파괴적 구문 금지)과 충돌합니다. 이 점도 검사 방법이 없습니다(코드 리뷰만 적혀 있음). | NFR8.1·NFR8.2에 "update로 만든 스키마와 V1로 만든 스키마를 `information_schema`로 비교해 인덱스, 유니크, FK까지 같음을 확인하는 테스트"를 측정 방법으로 추가합니다. 이 테스트는 MySQL 8.0과 8.4 양쪽에서 실행합니다. NFR5.1은 `verify.sh`에서 마이그레이션 파일의 `DROP TABLE`, `TRUNCATE`, `DELETE`를 찾는 기계적 검사로 확인하고, V1 덤프는 `--skip-add-drop-table`을 쓴다고 TS-U1-4에 적습니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-requirements/security-requirements.md > NFR8.3 / tech-stack-decisions.md > TS-U1-6, TS-U1-7 | NFR8.3의 확인 방법은 `SELECT @@session.time_zone`이 UTC인지와 "같은 시각을 저장·조회한 값이 같다"입니다. 세션 시간대는 `DATETIME(6)` 컬럼 값을 바꾸지 않습니다(ADR-015도 컬럼이 `DATETIME(6)`이라고 적음). 저장값이 환경과 관계없이 UTC가 되는지는 `hibernate.jdbc.time_zone`의 변환에 달렸고, 이 설정값만 확인하면 그 변환이 일어났는지 알 수 없습니다. "같은 값" 테스트는 JVM 기본 시간대를 무엇으로 바꿔 어떤 경로(JDBC 직접 조회인지)로 읽는지 정하지 않았습니다. 같은 약점이 batch(P6Spy 드라이버 경유)에도 있습니다. TS-U1-7은 "변환할 데이터가 없다"고 하지만, ADR-015가 0건이라고 확인한 것은 예약·결제·회원뿐이고, 감사 필드 `created_at`·`updated_at`은 숙소·객실 등 다른 테이블에도 있습니다. 어느 테이블이 대상인지도 적혀 있지 않습니다. | NFR8.3의 측정 방법을 다시 씁니다. JVM 기본 시간대를 `Asia/Seoul`과 `UTC`로 바꿔 같은 `LocalDateTime` 엔티티를 저장하고, 별도의 raw JDBC 연결로 컬럼 값을 읽어 두 경우 모두 같은 UTC 값인지 확인합니다. 이 테스트를 common·admin·customer·host·batch(P6Spy) 설정에 대해 실행합니다. TS-U1-7에는 변환 대상 테이블과 컬럼 목록, 그리고 현재 개발 DB에 해당 테이블의 행이 있는지 확인한 결과를 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md > TS-U1-10 / 범위 밖 | CI에 `pull_request` 대상 브랜치로 `feature-try-ai-dlc`를 추가하는 목적은 단위 PR이 CI를 거치게 하는 것입니다. 그런데 마지막 단계 `docker-compose -f docker-compose.yml build`는 저장소에 `docker-compose.yml`이 없어(`compose.yaml`만 있음) 항상 실패합니다. 그대로 두면 모든 단위 PR의 CI가 처음부터 빨간색이 되어 신호가 없어집니다. | 이 단계를 "고치지 않는다"로 두지 말고, 제거하거나 `compose.yaml`을 가리키도록 고치는 것을 TS-U1-10 범위에 넣습니다. 그대로 둘 거면 모든 PR의 CI가 실패한다는 점과 판단 방법을 PR 본문 규칙에 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-requirements/security-requirements.md > NFR6.1, NFR6.3 / tech-stack-decisions.md > TS-U1-9 | 격리 스키마를 누가 어떤 계정으로 만들고 지우는지, "개발 스키마 이름"이 무엇인지 정하지 않았습니다. 기준선 키트(`scripts/baseline/env.sh`)는 `DB_URL`의 스키마 이름만 바꾸는 방식인데, 로컬 개발 스키마는 `yeogi-v2`이고 CI는 `yeogi`입니다. 격리 스키마 생성에는 앱 계정에 없을 수 있는 CREATE/DROP 권한이 필요합니다. 마이그레이션 계정을 따로 쓰게 한 NFR6.1과 이 요구도 이어지지 않습니다. | NFR6.3에 차단 대상 스키마 이름(`yeogi-v2`, `yeogi` 등)과 격리 스키마 이름 규칙을 적고, 격리 스키마를 만드는 계정과 필요한 권한을 TS-U1-9에 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-requirements/security-requirements.md > NFR5.1, 요구사항 표와 traceability.json > NFR5 | 상위 NFR5는 정산서·수수료율 등 정산 데이터를 삭제하지 않는다는 요구입니다(측정: 삭제 경로 없음). U1은 이를 "마이그레이션 파일에 파괴적 구문 금지"로 바꿔 NFR5 `OK`로 표시했습니다. 해석이 바뀐 이유가 적혀 있지 않습니다. 또 MySQL DDL은 트랜잭션으로 되돌릴 수 없는데, 마이그레이션이 중간에 실패했을 때의 복구 절차와 Flyway 동시 실행 방지가 요구에 없습니다. | NFR5.1 근거 칸에 상위 NFR5의 해석 범위(U1은 스키마 변경이 데이터를 지우지 않게 하는 부분만 맡음)를 적습니다. 마이그레이션 실패 시 복구 절차(예: `flyway repair` 사용 조건)와 실행 앱이 하나라는 전제를 한 줄로 남깁니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (없음) | 해당 없음 | 단계 정의에 검증 도구가 없습니다. 저장소 코드·설정으로 사실을 직접 확인했습니다. 확인한 내용: 5개 `application.yaml` 모두 `ddl-auto: update`, `DB_URL`에 시간대 파라미터 없음, batch는 P6Spy 드라이버, CI는 MySQL 8.0이고 로컬 `compose.yaml`은 8.4, `docker-compose.yml` 파일 없음, `settings.gradle`에 `yeogi-migration` 모듈 없음(새로 만들 예정이라 정상). |

### Summary

결정 구조(전용 `yeogi-migration` 모듈, Flyway 기준선, 세션 UTC)는 상위 계약과 일치하고 코드 사실도 맞습니다. 다만 기존 DB 경로와 새 DB 경로가 같은 스키마인지 확인하는 방법(Major 1)과, UTC 저장이 실제로 되는지 증명하는 측정 방법(Major 2)이 비어 있습니다. Major가 2건이라 READY이며, 두 건 모두 Code Generation 계획에 반영해야 합니다.
