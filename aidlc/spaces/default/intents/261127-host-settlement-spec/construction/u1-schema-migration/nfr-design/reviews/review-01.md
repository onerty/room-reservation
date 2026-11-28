## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T07:35:28Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-design/security-design.md > 5절 저장값 테스트 | UTC 저장값 테스트의 입력이 실행 불가능하거나 모호합니다. (1) `BaseEntity.createdAt`은 `@CreatedDate`로 채워지고 setter가 없어(`yeogi-common/.../util/BaseEntity.java`) "고정 시각으로 createdAt을 가진 엔티티를 저장"할 수 없습니다. (2) 필드 타입이 `LocalDateTime`이라, `LocalDateTime.of(2026,1,1,0,30)`을 JVM 시간대 두 개로 그대로 쓰면 Hibernate가 JVM 시간대 기준으로 UTC 변환해 저장값이 서로 달라집니다(Seoul은 2025-12-31 15:30). "두 실행 모두 00:30:00"이라는 판정은 입력을 `Instant`에서 `LocalDateTime.ofInstant(instant, ZoneId.systemDefault())`로 만들 때만 성립합니다. 이 판정이 앞선 리뷰의 NFR8.3 지적(세션 시간대 확인만으로는 UTC 저장을 증명하지 못함)을 해소하는 핵심인데 입력 구성이 적혀 있지 않아, 구현자가 추측해야 합니다. | 테스트 입력을 명시합니다. 예: `Payment.paidAt`(builder 있음)에 `LocalDateTime.ofInstant(2026-01-01T00:30:00Z, ZoneId.systemDefault())`를 넣어 저장하고, 원시 문자열이 `2026-01-01 00:30:00`인지 확인하며, 다시 읽은 엔티티 값이 입력과 같은지도 확인합니다. `createdAt`(감사 필드)은 `DateTimeProvider`를 고정해 검증하거나 대상에서 뺍니다. Connector/J `connectionTimeZone`과 Hibernate `jdbc.time_zone`이 이중 변환되지 않는지 이 테스트가 잡도록 근거를 한 줄 적습니다. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-design/security-design.md > 3절 비교 대상·경로 B | 동등성 비교는 "빈 스키마에 Hibernate `update`"로 만든 스키마와 V1을 비교합니다. V1이 같은 앱의 `create` 결과를 덤프한 것이라, 실제로 확인되는 것은 덤프·정리 단계의 손실뿐입니다. 기준 버전 1로 표시만 할 실제 개발 DB(`yeogi-v2`)가 V1과 같은지는 어디에서도 확인하지 않습니다. 그 DB는 `ddl-auto: update`로 오래 쌓였을 수 있고, `validate`는 인덱스·유니크·FK를 보지 않습니다. 또 `baseline-on-migrate=true`는 비어 있지 않은 스키마라면 어떤 것이든 V1로 표시합니다. 비교 컬럼 목록에도 `COLUMNS.EXTRA`(auto_increment), 문자셋·콜레이션, 테이블 엔진이 없습니다. | `compare-schema.sh`가 실제 대상 스키마를 읽기 전용으로 비교할 수 있게 하고(`yeogi-v2`에 대한 1회 실행 결과를 PR에 붙임), 비교 항목에 `EXTRA`, `CHARACTER_SET_NAME`, `COLLATION_NAME`, 테이블 엔진·콜레이션을 추가합니다. 개발 DB에 행이 0건이면(ADR-015) 다시 만드는 방법도 대안으로 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-design/security-design.md > 9절 CI 와 construction/u1-schema-migration/nfr-requirements/tech-stack-decisions.md > 범위 밖 | 설계는 CI의 `docker-compose -f docker-compose.yml build` 단계를 U1에서 지운다고 하는데, 승인 대상인 기술 스택 결정 문서의 "범위 밖"은 그 단계를 "그대로 둔다"고 합니다. 저장소에는 `docker-compose.yml`이 없고 `compose.yaml`만 있어(확인함) 지우는 쪽이 맞지만, 두 문서가 어긋납니다. | tech-stack-decisions.md의 해당 문장을 설계와 맞추거나, Code Generation 계획에서 변경 사실을 명시해 승인받는다고 설계에 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-design/security-design.md > 7절 격리 스키마, 4절 파괴적 구문 검사 | (1) `verify.sh`가 비밀값인 `DB_URL`(CI에서는 secrets, batch는 `P6SPY_DB_URL`)을 격리 스키마용으로 바꾸는 방법이 없습니다. 파라미터가 붙은 URL, `jdbc:p6spy:mysql://` 접두 URL을 어떻게 다룰지 정해야 합니다. (2) 파괴적 구문 검사는 줄 단위 검색이라 `ALTER TABLE x`와 `DROP COLUMN`이 줄바꿈으로 나뉘면 놓치고, `DROP INDEX`·`DROP VIEW`·`RENAME`은 대상이 아닙니다. | (1) 호스트·포트와 스키마 이름만 바꾸는 URL 조합 규칙(별도 변수 `VERIFY_DB_URL` 등)을 적습니다. (2) 파일 전체를 한 문자열로 보고 `DROP`/`TRUNCATE`/`DELETE FROM`이 구문 시작에 오는지 검사하도록 바꾸고, `DROP INDEX`·`RENAME`을 포함할지 정합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u1-schema-migration/nfr-design/security-design.md > 5절 세션 확인, 6절 안전장치 | (1) UTC 연결 설정은 `host` 앱에도 들어가지만 host에는 컨텍스트 기동 테스트가 없어(기존 테스트는 common, admin, customer) 시간대 설정 누락이 자동으로 드러나지 않습니다. (2) 변환 스크립트의 "한 번만 실행"은 README 안내뿐이라 두 번 적용하면 9시간이 두 번 빠집니다. 개발 DB에 행이 없다는 근거(ADR-015)로 위험은 낮습니다. | (1) host의 설정 값을 설정 파일 검사나 기동 확인 단계에 포함합니다. (2) 확인 모드가 이미 변환된 흔적을 판별할 수 없다면, 적용 시 표시용 기록을 남기거나 "행이 있는 DB에는 쓰지 않는다"는 사전 조건 확인(행 수 0이 아니면 `--apply` 거부)을 둡니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| (없음) | 해당 없음 | 코드와 설정을 직접 확인했습니다. 4개 앱의 `application.yaml`이 모두 `ddl-auto: update`, 시간대 설정 없음, `scripts/`에는 `baseline/`만 있음을 확인했습니다. `BaseEntity` 상속은 Reservation·Term·User·Agreement 4개이고 `LocalDateTime`은 `BaseEntity`, `Payment.paidAt`, `PaymentCancel.canceledAt`뿐이라 6절 변환 대상 표가 코드와 일치합니다. 테이블명(`users`, `terms`)도 `@Table`과 맞습니다. 기존 `main.yml`에는 `docker-compose.yml` 단계가 있고 저장소에는 `compose.yaml`만 있어 9절의 사실 판단도 맞습니다. |

### Summary

앞선 리뷰의 Major 두 건은 방향이 맞게 해소되었습니다. `--skip-add-drop-table`과 `IF NOT EXISTS`로 DROP 충돌을 없앴고, 전체 테이블 목록과 JVM 시간대 2종 원시 값 테스트를 넣었으며, 동등성 비교 스크립트(`compare-schema.sh`)를 추가했습니다. 다만 UTC 저장값 테스트의 입력 구성(감사 필드는 고정 불가, `LocalDateTime`은 JVM 시간대에 의존)을 명시하지 않아 구현자가 추측해야 하므로 Major 한 건으로 남깁니다. 나머지는 비차단 Minor 4건이며, 치명 결함은 없어 READY입니다.
