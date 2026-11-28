## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:47:25Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/cicd-pipeline.md > 1절 `scripts/baseline/env.sh` 행, `scripts/verify.sh` 행 / infrastructure-specification.md > 환경 변수 | 시드 변수(`IDENTITY_SEED_*`)는 사람이 로컬 `.env`에 두는 값인데, `scripts/baseline/env.sh`와 `scripts/verify.sh`는 둘 다 `set -a`로 `.env`를 읽어 내보냅니다. 문서의 "기준선에는 시드 변수를 주지 않음"은 이 코드로는 지켜지지 않습니다. `.env`에 호스트 시드가 있으면 기준선의 host 앱이 격리 스키마에서 시드를 시도하고, 그 스키마에 해당 Host 행이 없으면 BR5.1에 따라 시작에 실패합니다. verify.sh도 같습니다. Gradle `test`가 이 환경을 물려받아 host·admin 시험 문맥이 검증용 DB에 시드를 시도할 수 있습니다. | 기준선(`env.sh`, `.env` 읽은 직후)과 `verify.sh`(`.env` 읽은 직후)에서 `IDENTITY_SEED_*` 변수를 unset 하는 줄을 바뀌는 것 표에 넣고, 같은 내용을 검증 순서에 적습니다. 또는 시드 변수가 있어도 기준선·검증 스키마가 깨지지 않는다는 근거를 적습니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/cicd-pipeline.md > 1절 `scripts/verify-settlement.sh` 행, 3절 | 교차 검증 토큰은 `./gradlew :yeogi-common:test --tests '*IdentityTokenFixtureTest'`로 만들고 발급 후 30분만 유효합니다. 이 Gradle 작업은 입력이 같으면 UP-TO-DATE로 건너뜁니다. 토큰 파일은 Gradle이 아는 출력이 아니라서, 건너뛴 실행에서는 지난번에 만든 만료된 `host.jwt`가 남고, `verify-settlement.sh`를 혼자 두 번째로 돌리면 `expired`로 실패합니다. 이 스크립트는 단독 실행이 문서화돼 있습니다. `verify.sh`는 앞에서 `test --rerun`을 쓰지만 이 줄에는 없습니다. | 픽스처 시험 실행에 `--rerun`(또는 `cleanTest`)을 붙이고, 이 시험이 `build/identity-token-fixture/`를 먼저 지우도록 적습니다. 파이썬 쪽 시험이 `exp`가 남았는지 확인해 실패 원인을 알려 주도록 합니다. 단독 실행 시 JDK가 필요하다는 점도 `verify-settlement.sh` 머리말에 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/traceability.json > upstream_ids, coverage | nfr-design의 추적 파일에는 NFR6.17(키 적재·시드 결과 INFO 로그)이 있는데 이 단계 추적 파일에는 없습니다(21개 중 20개). monitoring-design.md는 머리말에서 NFR6.17을 근거로 인용합니다. | NFR6.17을 `upstream_ids`와 `coverage`에 추가하고 monitoring-design.md를 대상으로 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/cicd-pipeline.md > 4절 검증 순서 / traceability.json > NFR6.2, NFR6.9 | NFR6.2의 확인 수단은 "저장소 검색에서 `BEGIN PRIVATE KEY` 0건"이고 NFR6.9는 로그인 시간을 API 시험에서 재는 것입니다. 둘 다 `OK`로 표시돼 있지만 4절 검증 순서에 해당 단계가 없고, monitoring-design.md는 어느 시험이 재는지 말하지 않습니다. | 4절에 저장소 검색 단계(어느 스크립트가 하는지)와 로그인 시간 시험(어느 시험이 재고 10초에 실패하는지)을 적거나 단위 시험 소속으로 명시합니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/cicd-pipeline.md > 4절 "신규 설치·Hibernate 기준 비교" 행 | `compare-schema.sh`는 외래 키·유일 인덱스의 이름까지 비교합니다. 문서는 "엔티티 컬럼 정의를 V4와 같게 맞춤"만 말합니다. `host_credential.host`의 외래 키와 두 표의 `login_id`·`host` 유일 인덱스 이름이 하이버네이트가 만드는 이름과 다르면 이 단계가 실패합니다. 콜레이션 `utf8mb4_bin`도 엔티티에 명시해야 같아집니다. | V4와 엔티티가 같은 외래 키·인덱스 이름을 쓰도록(예: 엔티티에 이름을 지정) 한 줄 적습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/infrastructure-design/cicd-pipeline.md > 5절 되돌리기 | 이전 버전으로 되돌리면 HS512으로 돌아간다고만 적었습니다. 그 사이 발급된 RS256 토큰(sub=user_id)은 이전 버전에서 모두 무효이고, 고객은 한 번 더 로그인해야 합니다. | 되돌릴 때도 고객이 다시 로그인한다는 한 줄을 추가합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 코드 대조: `scripts/verify.sh`, `verify-settlement.sh`, `baseline/env.sh`, `start-apps.sh`, `MigrationTest`, `main.yml`, 앱 `build.gradle`, `settlement-service/src/settlement/auth.py` | 대부분 일치. V3까지의 기대값(실행 수 4, 표 23, 기준선 후 3, 복사 목록 V1~V3), 시드 환경 변수 이름, `TokenVerifier`·`load_public_keys`·`Principal`·`typ` 처리, `SETTLEMENT_JWT_PUBLIC_KEYS_DIR`, 엔티티가 yeogi-common에 있어 customer의 하이버네이트 기준 앱이 읽는 점, yeogi-common의 `spring-security-crypto` 존재 | 구조적 참조 오류와 순환 없음. 위 두 Major는 `.env` 전파와 Gradle 건너뜀 때문입니다 |
| 순환 의존·미해결 참조 | 없음 | 새 서버·IaC가 없고 기존 앱에 변수와 키 파일만 더함 |

### Summary

새 인프라가 없고 기존 스크립트 수정 지점이 코드와 맞아 구현 가능한 설계입니다. 다만 `.env`의 시드 변수가 기준선·검증 실행으로 새는 문제와, 30분 토큰을 만드는 Gradle 시험이 건너뛰어질 수 있는 문제를 고쳐야 재작업 없이 만들 수 있습니다(Major 2건, 허용 범위).
