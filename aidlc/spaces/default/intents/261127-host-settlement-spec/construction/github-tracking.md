# GitHub 진행 기록: 숙소 운영자 정산 기능

> 세션을 바꾸면 이 파일과 `aidlc-state.md`로 진행 상태를 복구합니다. 협업 규칙은 `aidlc/spaces/default/memory/project.md`의 `## Way of Working`에 있습니다.

- **저장소**: `onerty/room-reservation` (모든 `gh` 명령에 `--repo onerty/room-reservation`)
- **통합 브랜치**: `feature-try-ai-dlc`
- **추적 이슈**: [#12](https://github.com/onerty/room-reservation/issues/12)
- **라벨**: `settlement`, `ai-dlc`, `bolt:B1`~`bolt:B8`
- **근거 계획**: `inception/delivery-planning/bolt-plan.md`

## 단위별 진행

상태 값: `대기`, `이슈 생성`, `구현 중`, `PR 열림`, `머지됨`

| 순서 | 단위 | Bolt | 선행 단위 | 이슈 | 브랜치 | PR | 상태 |
|---|---|---|---|---|---|---|---|
| 1 | U1 u1-schema-migration | B1 | - (선행: #23) | [#1](https://github.com/onerty/room-reservation/issues/1) | `feature-1/u1-schema-migration-pr` | [#26](https://github.com/onerty/room-reservation/pull/26) | 머지됨 |
| 2 | U8 u8-commission-policy | B2 | - | [#2](https://github.com/onerty/room-reservation/issues/2) | `feature-2/u8-commission-policy` | [#36](https://github.com/onerty/room-reservation/pull/36) | 머지됨 |
| 3 | U2 u2-settlement-outbox | B1 | U1 (#1) | [#3](https://github.com/onerty/room-reservation/issues/3) | `feature-3/u2-settlement-outbox` | [#42](https://github.com/onerty/room-reservation/pull/42) | 머지됨 |
| 4 | U3 u3-identity-access | B3 | U1 (#1) | [#4](https://github.com/onerty/room-reservation/issues/4) | `feature-4/u3-identity-access` | [#43](https://github.com/onerty/room-reservation/pull/43) | 머지됨 |
| 5 | U4 u4-reservation-integrity | B3 | U1, U2 (#1, #3) | [#5](https://github.com/onerty/room-reservation/issues/5) | `feature-5/u4-reservation-integrity` | [#59](https://github.com/onerty/room-reservation/pull/59) | 머지됨(`04f0aed`) |
| 6 | U9 u9-source-ingestion (워킹 스켈레톤 승인) | B2 | U2, U8 (#3, #2) | [#6](https://github.com/onerty/room-reservation/issues/6) | `feature-6/u9-source-ingestion` | [#76](https://github.com/onerty/room-reservation/pull/76) | 스켈레톤 승인, PR 열림 |
| 7 | U10 u10-settlement-statement | B6 | U9 (#6) | [#7](https://github.com/onerty/room-reservation/issues/7) | `feature-7/u10-settlement-statement` | [#79](https://github.com/onerty/room-reservation/pull/79) | 머지됨 |
| 8 | U5 u5-payment-integrity | B4 | U1, U2, U3, U4 (#1, #3, #4, #5) | [#8](https://github.com/onerty/room-reservation/issues/8) | `feature-8/u5-payment-integrity` | [#81](https://github.com/onerty/room-reservation/pull/81) | 머지됨 |
| 9 | U6 u6-reservation-expiry | B5 | U2, U4 (#3, #5) | [#9](https://github.com/onerty/room-reservation/issues/9) | `feature-9/u6-reservation-expiry` | [#86](https://github.com/onerty/room-reservation/pull/86) | 머지됨 |
| 10 | U11 u11-settlement-dispute | B8 | U10 (#7) | [#10](https://github.com/onerty/room-reservation/issues/10) | `feature-10/u11-settlement-dispute` | [#88](https://github.com/onerty/room-reservation/pull/88) | 머지됨 |
| 11 | U7 u7-settlement-backfill | B7 | U2, U4, U5 (#3, #5, #8) | [#11](https://github.com/onerty/room-reservation/issues/11) | `feature-11/u7-settlement-backfill` | [#92](https://github.com/onerty/room-reservation/pull/92) | 머지됨 |

## 구현 단계 실행 기준 (2026-11-28 사람 승인, 메시지 6424fb27)

세션이나 컨텍스트를 초기화한 뒤에도 이 절과 `aidlc-state.md`로 같은 방식을 유지합니다. 승인된 명세(Inception 산출물)와 이슈는 바꾸지 않았습니다.

### 진행 설정 (`aidlc-state.md`에 저장됨)

| 설정 | 값 | 근거 |
|---|---|---|
| Scope | `feature` | bolt-plan "구현 단계로 넘길 설정" |
| Stages to Skip | 운영 국면 7단계(4.1~4.7) | bolt-plan 범위 밖. 이번 실행에서 제외 |
| 지난 Ideation·Inception 7단계 | 실행하지 않음 | 기존 생략 승인 유지. 도구가 지난 단계는 바꾸지 않고 다시 돌아가지도 않아 상태 파일에는 `EXECUTE`·미완료로 표시됨(진행률 계산에서는 빠짐) |
| Construction Iteration | `unit-major` (serial) | bolt-plan, project.md |
| Construction Checkpoints | `enabled` | bolt-plan 대안 A1 |
| Construction Autonomy Mode | `gated` (Review each checkpoint) | bolt-plan 대안 A1, 사람 확인 |
| Skeleton Stance | `off` | project.md `## Walking Skeleton` |
| Learnings / Summary Confirmation | `off` (사람이 설정) | 기존 설정 유지 |

### 단위별 실행 단계와 설계 결정 배정

단위 종류에 따라 도구가 만드는 산출물이 다릅니다. `packaging`은 Functional Design 산출물이 없어서 도구가 자동으로 건너뜁니다(U1). 건너뛸 수 있는 조건부 단계라도 아래에서 결정을 배정한 단계는 해당 단위에서 건너뛰지 않습니다.

| 단위 | 종류 | Functional Design | NFR Requirements | NFR Design | Infrastructure Design | 배정한 결정 (단계) |
|---|---|---|---|---|---|---|
| U1 | packaging | 해당 없음(도구 자동 생략) | 보안, 기술 스택 | 보안 | 인프라, 모니터링, CI/CD | 마이그레이션을 실행할 앱, 세션 UTC 설정(ADR-015), 기준선 방식과 MySQL 8.4·8.0 동작 확인 (NFR Requirements, 원래 Functional Design 배정에서 이관). `scripts/verify.sh` 생성(단계 1), CI 테스트 단계를 `verify.sh`로 변경 (Code Generation) |
| U8 | service | 실행 | 전체 | 전체 | 전체 | U8 엔티티 스키마 (FD). Python 버전·의존성 도구 고정, 정산 서비스 디렉터리 이름 (NFR Requirements). CI Python 설치 (Code Generation) |
| U2 | library | 실행 | 보안, 기술 스택 | 보안, 논리 구성 | CI/CD | 아웃박스 테이블 타입·제약·인덱스 (FD) |
| U3 | service | 실행 | 전체 | 전체 | 전체 | 계정 컬럼 스키마 (FD). 시드 계정은 결정됨 |
| U4 | service | 실행 | 전체 | 전체 | 전체 | 예약 컬럼 스키마, 동시 예약 잠금 (FD) |
| U9 | service | 실행 | 전체 | 전체 | 전체 | 격리·보류·충돌·빈틈 저장 구조와 재처리(C2), U9 엔티티, 끝단 간 테스트용 스키마와 정리 방법 (FD). 빈틈 대기 10분·수집 주기 1분 (구현 중 검증). 얇은 경로 먼저, U9 확인 때 스켈레톤 승인 |
| U10 | service | 실행 | 전체 | 전체 | 전체 | 대사 경고 시 확정 차단 여부(C7), 늦게 발견된 거래(OQ7), 확정 기한 초과(OQ7), 초기 반영 합산 환불 표시(C2), 정산서 엔티티 (FD) |
| U5 | service | 실행 | 전체 | 전체 | 전체 | 결제 시도·확정 결제·환불 기록 스키마 (FD) |
| U6 | service | 실행 | 전체 | 전체 | 전체 | 만료 대상 조회 조건, 결제 경합 잠금 (FD) |
| U11 | service | 실행 | 전체 | 전체 | 전체 | 이의 기록 스키마 (FD) |
| U7 | service | 실행 | 전체 | 전체 | 전체 | 대상 조회 조건, 실행 단위 (FD). 운영 시작 월은 B7 실행 직전 사람이 결정 |

bolt-plan이 Bolt에만 배정하고 단위를 정하지 않았던 5건(U9 끝단 간 테스트 스키마, U8 Python 버전 고정, U1·U8 CI 반영, U1 `verify.sh` 생성, U1 MySQL 버전 확인)은 위 표대로 배정합니다(2026-11-28 사람 승인, 메시지 db1d05fc).

### 단위별 검증과 승인

- 각 단위는 공통 검증 명령 `./scripts/verify.sh`와 해당 단위의 요구사항별 개별 테스트를 모두 실행합니다. 개별 테스트 명령과 결과는 단위 기록에 남깁니다(사람 승인, 메시지 6e9fac3e).

- 모든 단위는 Code Generation을 거칩니다. Build and Test와 CI Pipeline은 도구가 전체 단위가 끝난 뒤 한 번 실행합니다. 그래서 단위별 검증(`./scripts/verify.sh`, 기준선 키트)은 project.md 규칙에 따라 각 단위의 Code Generation 뒤, PR을 열기 전에 합니다. 구현 단계 검증 명령을 물으면 `./scripts/verify.sh`로 답합니다.
- `verify.sh`는 단위가 진행될수록 검증 범위를 넓힐 수 있게 만듭니다. U1에서 단계 1(Spring)만 있는 골격으로 만들고, 이후 단위는 기존 단계를 고치지 않고 자기 검증 단계를 추가합니다. 예: U8의 Python 단계, U9의 끝단 간 단계. 아직 만들지 않은 단위의 단계는 건너뛴다는 한 줄을 출력합니다. 만든 단위의 단계는 실행 환경이 없으면 실패합니다. 테스트를 건너뛰어 통과로 처리하지 않습니다(bolt-plan "검증 스크립트").
- 단위마다 사람이 확인하고 승인합니다(Review each checkpoint). 앞 단위 PR이 머지되기 전에는 다음 단위를 시작하지 않습니다.

- 2026-11-28: U1과 무관한 기록 커밋 `ba58eb4`(이 파일의 ADR-015 이슈 반영 기록 한 줄)와 이 실행 기준을 별도 문서 PR(`docs-12/construction-setup`)로 분리함. 문서 PR이 머지된 뒤 최신 `origin/feature-try-ai-dlc` 기준으로 U1 브랜치를 다시 만들고 U1 NFR Requirements부터 재개함.

## 기록

- 2026-11-28: 협업 계획 승인. 프로젝트 규칙 기록. 이슈 생성은 fork의 Issues 활성화 후 진행.
- 2026-11-28: fork Issues 활성화 후 추적 이슈 #12와 단위 이슈 #1~#11 생성. 다음: scope를 `feature`로 바꿔 구현 단계 시작(사람이 시작을 지시하면), 첫 단위 U1(#1).

- 2026-11-28: 기존 기능 기준선 점검 완료 (`verification/baseline-existing-features.md`). 구현을 막는 선행 오류 없음. 객실 생성 배치 실패는 별도 bugfix 후보.
- 2026-11-28: 기준선 검증을 기존 서비스 전체(22개 대상)로 확장. PASS 10 · FAIL 10 · BLOCKED 1 · NOT TESTED 1. 재검증 키트 `scripts/baseline/`, 요약은 README. 각 단위 완료 시 키트를 다시 실행해 회귀 확인.

## 범위 밖 bugfix (별도 브랜치, 병렬)

브랜치: `bugfix-<이슈번호>/<이름>` (기준 `feature-try-ai-dlc`, PR 대상 `feature-try-ai-dlc`). 병합 순서는 추적 이슈 #12.

| 이슈 | 내용 | 기준선 항목 | 겹치는 정산 Unit | 권장 병합 시점 | 상태 |
|---|---|---|---|---|---|
| [#13](https://github.com/onerty/room-reservation/issues/13) | 기준선 키트 병렬 실행 지원 | - | 없음 | 가장 먼저 | [PR #30](https://github.com/onerty/room-reservation/pull/30) 머지됨 |
| [#14](https://github.com/onerty/room-reservation/issues/14) | Redis 설정이 .env 무시 | 신규 | U4, U1(설정 파일) | U4 전 | [PR #32](https://github.com/onerty/room-reservation/pull/32) 머지됨 |
| [#15](https://github.com/onerty/room-reservation/issues/15) | 인증번호 응답 노출 | CU3b | 없음 | 아무 때나 | [PR #34](https://github.com/onerty/room-reservation/pull/34) 머지됨 |
| [#16](https://github.com/onerty/room-reservation/issues/16) | 비밀번호 평문 저장·비교 | CU5b | U3 | U3 전 | [PR #39](https://github.com/onerty/room-reservation/pull/39) 머지됨 |
| [#17](https://github.com/onerty/room-reservation/issues/17) | 로그인 응답 비밀번호 노출 | CA1b | U3 | U3 전 | [PR #38](https://github.com/onerty/room-reservation/pull/38) 머지됨 |
| [#18](https://github.com/onerty/room-reservation/issues/18) | 로그아웃 토큰 계속 동작 | CA4 | U3, #14 | U3 후·U5 전 | [PR #44](https://github.com/onerty/room-reservation/pull/44) 머지됨 |
| [#19](https://github.com/onerty/room-reservation/issues/19) | 토큰 없는 /me 500 | CA2 | U3, U5 | U3 후·U5 전 | [PR #45](https://github.com/onerty/room-reservation/pull/45) 머지됨 |
| [#20](https://github.com/onerty/room-reservation/issues/20) | 객실 유형 조회 500 | RO3 | 없음 | 아무 때나 | [PR #37](https://github.com/onerty/room-reservation/pull/37) 머지됨 |
| [#21](https://github.com/onerty/room-reservation/issues/21) | 객실 생성 배치 실패 | BA2 | U6, U7, U1(설정 파일) | U6 전 | [PR #40](https://github.com/onerty/room-reservation/pull/40) 머지됨 |
| [#23](https://github.com/onerty/room-reservation/issues/23) | JDK 17에서 yeogi-batch 컴파일 실패(하위 모듈 toolchain 미적용, `removeFirst`) | 빌드 | U1(검증 선행 조건), #21(같은 파일) | U1 검증 전, #21 전 | [PR #24](https://github.com/onerty/room-reservation/pull/24) 머지됨 |
| [#25](https://github.com/onerty/room-reservation/issues/25) | 배치 검증이 만료 Job 완료 전에 앱 종료(BA1 간헐 실패, 키트 경쟁 조건) | BA1 | 없음(#13과 같은 키트 파일) | #13과 함께 | [PR #30](https://github.com/onerty/room-reservation/pull/30) 머지됨 |
| [#47](https://github.com/onerty/room-reservation/issues/47) | 인증번호를 Math.random으로 생성 (2026-11-29 추가) | - | 없음 | 아무 때나 | [PR #52](https://github.com/onerty/room-reservation/pull/52) 머지됨 |
| [#48](https://github.com/onerty/room-reservation/issues/48) | 인증번호 확인·발송 요청 값 누락 500 (2026-11-29 추가) | - | 없음 | 아무 때나 | [PR #53](https://github.com/onerty/room-reservation/pull/53) 머지됨 |
| [#49](https://github.com/onerty/room-reservation/issues/49) | 요청 형식 오류(타입 불일치·깨진 JSON 등) 500 → 400 (2026-11-29 추가) | - | 없음(공통 처리기) | 아무 때나 | [PR #54](https://github.com/onerty/room-reservation/pull/54) 머지됨 |
| [#50](https://github.com/onerty/room-reservation/issues/50) | 숙소 검색 page·scroll 조건 누락 NPE (2026-11-29 추가) | - | 없음 | 아무 때나 | [PR #55](https://github.com/onerty/room-reservation/pull/55) 머지됨 |
| [#57](https://github.com/onerty/room-reservation/issues/57) | 405·415·없는 경로가 500 (2026-11-29 추가) | - | 없음(공통 처리기) | 아무 때나 | [PR #61](https://github.com/onerty/room-reservation/pull/61) 머지됨 |
| [#58](https://github.com/onerty/room-reservation/issues/58) | verify-settlement.sh가 common 테스트 결과를 덮어씀 (2026-11-29 추가) | - | U9(verify 스크립트) | 아무 때나 | [PR #62](https://github.com/onerty/room-reservation/pull/62) 머지됨 |
| [#63](https://github.com/onerty/room-reservation/issues/63) | 예약 생성 API가 본문 userId를 그대로 씀 (2026-11-29 추가) | RS5(신규) | U5(SecurityConfig) | U5 전 | [PR #66](https://github.com/onerty/room-reservation/pull/66) 머지됨 |
| [#64](https://github.com/onerty/room-reservation/issues/64) | 0박 예약 생성 (2026-11-29 추가) | - | U4(예약 생성) | U5 전 | [PR #67](https://github.com/onerty/room-reservation/pull/67) 머지됨 |
| [#65](https://github.com/onerty/room-reservation/issues/65) | admin TermServiceTest 간헐 실패 (2026-11-29 추가) | - | 없음 | 아무 때나 | [PR #70](https://github.com/onerty/room-reservation/pull/70) 머지됨 |
| [#68](https://github.com/onerty/room-reservation/issues/68) | 정원 초과 예약 (2026-11-29 추가) | - | U4(예약 생성) | U5 전 | [PR #71](https://github.com/onerty/room-reservation/pull/71) 머지됨 |
| [#69](https://github.com/onerty/room-reservation/issues/69) | 지난 날짜 체크인 예약 (2026-11-29 추가) | - | U4(예약 생성) | U5 전 | [PR #73](https://github.com/onerty/room-reservation/pull/73) 머지됨 |
| [#72](https://github.com/onerty/room-reservation/issues/72) | 약관 (title, version) 고유 제약 없음, Flyway V6 (2026-11-29 추가) | - | 정산 Unit Flyway 버전 | 아무 때나 | [PR #74](https://github.com/onerty/room-reservation/pull/74) 머지됨 |
| [#83](https://github.com/onerty/room-reservation/issues/83) | 기준선 키트에 FL1(취소 뒤 재고 반환·같은 날짜 재예약) 흐름 시나리오 없음 (2026-11-29 추가, U5 후속) | - | U5 (#8) 뒤 | 아무 때나 | [PR #84](https://github.com/onerty/room-reservation/pull/84) 머지됨 |
| [#51](https://github.com/onerty/room-reservation/issues/51) | verify.sh가 Redis DB를 지정하지 않음 (2026-11-29 추가) | - | U4·U9(verify.sh) | U9 후 | [PR #77](https://github.com/onerty/room-reservation/pull/77) 머지됨 |
- 2026-11-28: 기준선 커밋 2개 push. 범위 밖 bugfix 이슈 #13~#21 등록, 병합 순서와 PR 검증 규칙을 #12와 project.md에 기록. 시각 기준 결정(ADR-015)을 설계 문서와 #3·#6에 반영.
- 2026-11-28: `0321fdd` push. 시각 기준(ADR-015) 섹션을 단위 이슈 #1·#2·#5·#7·#8·#9·#10·#11에 추가(#3·#6은 앞서 반영). U3(#4)는 영향 없음(JWT 만료는 epoch 기준).
- 2026-11-28: U1 Code Generation 계획 승인(변경 요청 1회 반영). 구현 중 JDK 17 컴파일 실패를 발견해 #23 등록, `bugfix-23/java17-build` PR #24. U1 검증(계획 Step 15)과 `yeogi-v2` 적용(Step 14)은 #24 머지 후.
- 2026-11-28: U1 Flyway 모듈, 앱의 스키마 검증 및 UTC 설정, 검증 스크립트와 CI 변경을 구현함. MySQL 8.4 격리 검증에서 마이그레이션 9건, common·admin·customer·host 테스트, UTC·KST 저장값 테스트, Hibernate 기준선 구조 비교가 통과함. 변경 Java 라인 커버리지는 81.8%(9/11). 배치 테스트 및 전체 검증은 #24 머지 뒤 진행함.
- 2026-11-28: #24 병합을 확인하고 U1 브랜치에 반영함. MySQL 8.4 전체 검증에서 `ddl-auto=create`로 생성한 V1과 `ddl-auto=update`로 만든 기준 스키마의 컬럼 순서 및 `agreement` 복합 기본 키 순서 차이를 확인함. V1은 `(version, user_id, title)`이며, Hibernate `update` 결과와 개발 DB는 `(title, user_id, version)`임. 개발 DB에는 읽기 확인만 수행했고 마이그레이션은 적용하지 않음.
- 2026-11-28: 사람 승인(메시지 656871fd)에 따라 기존 `yeogi-v2`를 읽기 전용으로 추출해 V1을 재작성함. 기존 PK·인덱스 순서를 보존하며, MySQL 8.0·8.4에서 신규 설치와 기존 DB baseline 경로를 대조함. 개발 DB 적용은 검증 결과를 사람이 확인할 때까지 보류함.
- 2026-11-28: `yeogi-v2`와 MySQL 8.4의 신규 설치를 비교해 업무 테이블 13개, 컬럼 75개, 인덱스 24개, PK 13개, FK 11개, UNIQUE 제약 1개의 구조가 일치함을 확인함. MySQL 8.0.41·8.4.13 각각에서 신규 설치와 기존 DB baseline 이후 전체 23개 테이블의 구조가 일치하고, Gradle 테스트 27건과 변경 Java 라인 커버리지 81.8%가 통과함. 기존 기능 기준선의 세부 시나리오 22 PASS·12 FAIL은 이전 판정과 같음(회귀 0건). `yeogi-v2`에는 Flyway 이력이 없으며 적용을 보류함.
- 2026-11-28: 사람 확인(메시지 d24ba74c) 후 `yeogi-v2`에 V2 적용 완료. 백업 `build/backup/yeogi-v2-20261128T093156Z.sql`을 별도 스키마에 복원해 구조와 행 수를 검증함. Flyway 이력 1 BASELINE, 1.1 SQL, 2 SQL 모두 성공. 재실행 0건, 최종 스키마 23개 테이블과 업무 테이블 구조·행 수를 확인함. admin·customer·host 기동 성공, Batch는 사용자 정의 Job runner를 제외하고 Hibernate 검증과 UTC 세션을 확인함.
- 2026-11-28: 사람 요청(메시지 6e9fac3e)에 따라 Docker 공개 포트 및 CLI·JDBC 서버 UUID 검사를 선행하도록 수정함. MySQL 8.4.13에서 호스트 CLI와 Docker 경로 각각 전체 검증 통과(테스트 27건, 변경 Java 라인 커버리지 81.8%). 포트와 UUID 불일치 시험은 스키마 변경 전 종료 코드 2 확인.
- 2026-11-28: U1 단위 확인 승인(메시지 9b4506f0, `verify.sh` 종료 코드 0). PR용 브랜치 `feature-1/u1-schema-migration-pr`은 Codex 연동 커밋(`f0868c1`)을 뺀 것이고, 나머지 내용은 `feature-1/u1-schema-migration`과 같음. PR은 아직 열지 않음.
- 2026-11-28: 승인 뒤 기준선을 다시 실행했을 때 21 PASS·13 FAIL이 나왔고, BA1(만료 배치)이 STARTED로 남음. 원인은 검증 키트의 경쟁 조건임. batch 앱은 기동할 때 두 Job을 실행하는데 순서가 실행마다 바뀜(격리 스키마에서 5회 실행: `RoomGenerationJob2`가 먼저 3회, `ReservationExpireJob`이 먼저 2회. 두 runner에 `@Order`가 없음). 그런데 `run-batch.sh`는 `RoomGenerationJob2 completed`를 보면 1초 안에 앱을 종료함. 그래서 Room이 먼저 끝나면 실행 중인 만료 Job이 끊길 수 있음. U1은 runner, Spring Boot 버전(3.4.3), `run-batch.sh`를 바꾸지 않았으므로 U1의 회귀가 아님. 19:03 재실행은 22 PASS·12 FAIL로 이전과 같음(회귀 0건). 키트 수정은 U1 범위 밖이라 별도 bugfix 이슈 [#25](https://github.com/onerty/room-reservation/issues/25)로 등록함(사람 결정 A, 메시지 ea0fe71c).
- 2026-11-28: 사람이 HEAD(`7aaea85`)에서 `./scripts/verify.sh`를 실행함(MySQL 8.4.13, 격리 스키마). 스키마 비교 2건 통과, Gradle 테스트 27건(실패 0건), 변경 Java 라인 커버리지 81.8%(9/11, 기준 80%). PR 생성 승인(메시지 ea0fe71c).
- 2026-11-28: U1 PR [#26](https://github.com/onerty/room-reservation/pull/26) 열림(`feature-1/u1-schema-migration-pr` → `feature-try-ai-dlc`). 사람이 머지한 뒤 다음 단위 U8(#2)을 시작함.
- 2026-11-28: 사람이 PR #26을 머지함(`5d1534c`, 11:09Z). 다른 세션에서 바꾼 Construction Autonomy Mode `autonomous`를 사람 요청(메시지 61230124)에 따라 `gated`로 되돌림. `autonomous`는 장시간 확인할 수 없을 때 쓰려고 만든 설정이며, 바꿀 때는 사람이 따로 정함. U8(#2)은 사람이 새로 요청하면 시작함.
- 2026-11-28: 사람 결정(메시지 d7964922, 991f93b4)에 따라 `.github/workflows/main.yml`의 `pull_request` 대상에서 `feature-try-ai-dlc`를 뺌(TS-U1-10 일부 변경). 이 통합 브랜치를 대상으로 한 PR에서는 build CI가 자동 실행되지 않음. 통합 브랜치에 머지한 뒤의 push CI와 SonarCloud는 유지함. 필수 검증(로컬 `./scripts/verify.sh`, 기준선 키트, 리뷰어 READY 판정)은 PR 전에 그대로 함. 최종 통합 CI는 전체 단위를 마친 뒤 `feature-try-ai-dlc → dev` PR에서 실행됨. 필수 상태 검사(브랜치 보호·ruleset)는 없음.
- 2026-11-28: 같은 작업 폴더에서 다른 세션(d96f6468)이 stash를 만들었다가 지워서(`ab8c19e`) `project.md`의 "다중 모델 운영" 규칙과 감사 로그 HUMAN_TURN 2건(b09688c5, f9c95ac6)이 사라졌음. 사람 지시(메시지 0835f1ba)에 따라 기존 내용은 그대로 두고 빠진 내용만 복구함. 같은 stash에 있던 "자율 실행 정책" 절과 PR 자동 병합 허용 문구는 복구하지 않았고, 로컬 브랜치 `backup/autonomous-policy-changes-ab8c19e`에 보존함. 앞으로 병렬 작업은 별도 Git worktree에서 함.
- 2026-11-28: U8(#2) 작업을 다른 PC에서 옮겨 와(커밋 `a553a2d`) worktree `build/worktrees/feature`, 브랜치 `feature-2/u8-commission-policy`에서 이어감. 이 PC에는 AI-DLC 로컬 실행 상태가 없어, 사람 확인(메시지 b5c4fe45) 후 산출물을 다시 만들지 않고 U8 Code Generation으로 이동함. PR #30(#13·#25)은 브랜치에 이미 포함됨(`3731978`). 계획 Step 10~13 구현: DB 테스트 3개 파일(API 26, 상태·시작 확인 9, 성능 2), `scripts/verify-settlement.sh`, `verify.sh`의 `stage_python`, CI uv 단계, `settlement-service/README.md`.
- 2026-11-28: U8 검증(격리 스키마 `yeogi_verify_u8`·`_hib`·`_stl`, 개발 스키마 `yeogi-v2`는 건드리지 않음). `VERIFY_DB_NAME=yeogi_verify_u8 ./scripts/verify.sh` 종료 코드 0: 스키마 비교 2건 통과, Gradle 테스트 23건 실패 0, 정산 pytest 186 통과, 줄 커버리지 97.18%. 성능: 조회 1,000회 0.671초(목표 2초), 목록 0.016초·등록 0.008초(목표 0.3초). 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=0`) 22 PASS·12 FAIL, 회귀 0건. 이 PC의 앱 계정에는 격리 스키마 생성 권한이 없어, 사람 승인(메시지 df9605c1)으로 검증 실행 때만 `MIGRATION_DB_USERNAME=root`를 쓰고, 사람이 `yeogiuser`에 `yeogi\_verify\_%` 권한을 줌. 남은 작업: 리뷰, U8 단위 확인, 커밋·push·PR. 재개 지점: U8 Code Generation 리뷰.
- 2026-11-28: U8 Code Generation 아키텍처 리뷰 READY(Minor 3건). 단위 확인 검증 `./scripts/verify.sh` 종료 코드 0(15:42Z). 사람이 U8을 승인함(메시지 8c97d78b). 지시에 따라 리뷰 지적 a(형식 검사 파일 수)와 b(이전부터 있던 3개 파일의 분류)를 `code-summary.md`·`source-manifest.json`에서 고침. 지적 c(리뷰어가 DB 검증을 직접 다시 실행하지 못함)는 `code-summary.md`에 "검증의 한계"로 기록함. root 계정 사용은 이번 검증 실행에만 한정하며, 앱 실행 설정에는 넣지 않음. 다음 작업: 커밋, `git push origin feature-2/u8-commission-policy`, `feature-try-ai-dlc` 대상 PR. 병합은 Main의 관리 규칙을 따름.
- 2026-11-28: U8 PR [#36](https://github.com/onerty/room-reservation/pull/36) 열림(`feature-2/u8-commission-policy` → `feature-try-ai-dlc`, 커밋 `4eb2e8d`). 병합은 Main의 관리 규칙을 따르며, 다음 단위는 PR 머지 뒤 사람이 요청하면 시작함.
- 2026-11-29: Main이 U8 PR #36을 머지함(`d3cfe57`, 이슈 #2 닫음). U2(#3)를 `origin/feature-try-ai-dlc`(`d3cfe57`)에서 만든 `feature-3/u2-settlement-outbox`에서 시작함. 사람 지시(메시지 c581312c)로 Construction Autonomy Mode를 `autonomous`로 바꿈. U2 Functional·NFR Requirements·NFR Design·Infrastructure Design 리뷰 READY(Infrastructure는 1차 NOT-READY 후 2차 READY). 코드 생성 계획 사람 승인(메시지 89e13f94).
- 2026-11-29: U2 구현·검증 완료. 코드 리뷰 READY(Minor 2건). `VERIFY_DB_NAME=yeogi_verify_u2 ./scripts/verify.sh` 종료 코드 0: 스키마 비교 2건 통과, Flyway 이력 1·1.1·2·3, Gradle `test` 80건·`testKst` 8건 실패 0, 변경 Java 줄 커버리지 97.6%(82/84). 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) 24 PASS·11 FAIL, 회귀 0건(CU3b 개선·RD1 신규는 #15·#14 결과). 사람 승인(메시지 2e570336)으로 `diff-coverage.py`가 코드 없는 인터페이스를 건너뛰게 보완함. U2 단위 확인은 autonomous 모드로 검증 후 자동 승인. 다음 작업: push, PR. 재개 지점: U2 PR 생성.
- 2026-11-29: U2 PR [#42](https://github.com/onerty/room-reservation/pull/42) 열림(`feature-3/u2-settlement-outbox` → `feature-try-ai-dlc`, 커밋 `2eb825b`). 머지는 Main의 병합 조건 확인 뒤 진행.
- 2026-11-29: Main이 병합 조건(리뷰 READY, 검증·기준선, 최신 통합 브랜치 포함, CI 통과)을 확인하고 PR #79를 `feature-try-ai-dlc`에 머지(8a79dde), #7 닫음. 계약 C7·C8에 U10 추가 경로(`POST /admin/statements/drafts`)·필드·`LATE_TRANSACTION`·오류 코드를 반영(docs PR, 기준 U10 functional-spec 2절, 계약 4절의 추가 변경). 다음 Unit U5(#8) 배정. 다음 단위는 머지 뒤 Main이 배정함.
- 2026-11-29: Main이 U2 PR #42를 머지함(`3c63961`). U3(#4)를 `origin/feature-try-ai-dlc`(`3c63961`)에서 만든 `feature-4/u3-identity-access`에서 시작함(autonomous). Functional·NFR Requirements·NFR Design·Infrastructure Design 리뷰 READY(`3b35fd9`). 코드 생성 계획 사람 승인.
- 2026-11-29: U3 구현·검증 완료. `VERIFY_DB_NAME=yeogi_verify_u3 ./scripts/verify.sh` 종료 코드 0: 스키마 비교 2건 통과, Flyway 이력 1·1.1·2·3·4, Java 테스트 82건 실패 0, 변경 Java 줄 커버리지 91.2%(361/396), Python 189건 통과(Java 토큰 교차 검증 3건 포함)·커버리지 97.18%. 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) 28 PASS·7 FAIL, 회귀 0건(U3로 바뀐 항목 없음). 개인 키·시드 비밀번호는 환경 변수·`build/` 아래 로컬 파일로만 주입함. 재개 지점: U3 코드 리뷰.
- 2026-11-29: U3 코드 리뷰 READY(Minor 4건, `u3-identity-access/code-generation/reviews/review-01.md`). 단위 확인은 autonomous 모드로 검증 후 자동 승인. PR [#43](https://github.com/onerty/room-reservation/pull/43) 열림(`feature-4/u3-identity-access` → `feature-try-ai-dlc`, 커밋 `922c1dc`). 머지는 Main의 병합 조건 확인 뒤 진행. 다음 단위는 머지 뒤 Main이 배정함.
- 2026-11-29: Main이 U3 PR #43을 머지함(`7066d35`). U4(#5)를 `origin/feature-try-ai-dlc`(`7066d35`)에서 만든 `feature-5/u4-reservation-integrity`에서 시작함(autonomous). Functional·NFR Requirements·NFR Design·Infrastructure Design 리뷰 READY(`ba33cfa`). 호스트 없는 숙소 예약은 409 r0006으로 거부(사람 결정, 메시지 7b032e02). #18·#19가 머지된 `origin/feature-try-ai-dlc`(`de70f57`)를 병합(`bc0d639`, 충돌 없음). 코드 생성 계획 사람 승인(메시지 e95413b8).
- 2026-11-29: U4 변경 전 실행(커밋 A `9f83179`, 격리 스키마 `yeogi_verify_u4_pre`): 특성 테스트 3/3 통과, RS2 재현 10회 중 10회 실패, RS3 실패(재고 -1). U4 구현·검증 완료. `VERIFY_DB_NAME=yeogi_verify_u4 ./scripts/verify.sh` 종료 코드 0: 스키마 비교 2건 통과(V5 되돌림 포함), Flyway 이력 1·1.1·2·3·4·5, Java 테스트 129건·`testKst` 14건 실패 0, 변경 Java 줄 커버리지 92.9%(171/184), Python 189건 통과. 기준선 키트(`BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`) 32 PASS·3 FAIL(PY2·PY3·PY4, U5), RS2·RS3 FAIL→PASS, 회귀 0건. 재개 지점: U4 코드 리뷰.
- 2026-11-29: U4 코드 리뷰 READY(Minor 5건, `u4-reservation-integrity/code-generation/reviews/review-01.md`). 단위 확인은 autonomous 모드로 검증 후 자동 승인(첫 검증은 기존 `TermServiceTest` 흔들림으로 실패, 재실행 통과). 최신 `origin/feature-try-ai-dlc`(`9cc83c2`, #47~#50) 병합 후 재검증: `verify.sh` 0, Java 180건 실패 0, 기준선 RS2·RS3 FAIL→PASS·회귀 0건. PR [#59](https://github.com/onerty/room-reservation/pull/59) 열림(`feature-5/u4-reservation-integrity` → `feature-try-ai-dlc`). 머지는 Main의 병합 조건 확인 뒤 진행. 다음 단위는 머지 뒤 Main이 배정함.
- 2026-11-29: U9 설계(FD·NFR·NFR 설계·인프라 설계) READY, 코드 생성 계획 승인. 사람 결정: 결제 시각에 유효한 수수료율이 없으면 관리자가 기존 버전을 지정(메시지 179f1a85). 워킹 스켈레톤 얇은 경로를 먼저 끝냄: `scripts/e2e/run-e2e.sh`(검증 단계 3) 통과, Spring 생산자 1건·Python 끝단 간 6건, 처음 읽힘 지연 최대 542ms → 빈틈 대기 기본 10분 유지. 최신 `origin/feature-try-ai-dlc`(#72 V6, #63·#64·#68·#69) 병합, 충돌 없음, U9는 Flyway를 더하지 않음. `VERIFY_DB_NAME=yeogi_verify_u9 ./scripts/verify.sh` 종료 코드 0(리뷰 반영 뒤 재실행: Python 300건, 커버리지 95.22%, 단계 3 통과). 기준선 키트 33 PASS·3 FAIL(PY2·PY3·PY4, U5), 회귀 0건. U9 코드 리뷰 READY(Minor 6건 중 3건 수정). 사람이 워킹 스켈레톤 승인(메시지 52a831fc), 단위 확인 검증·승인 완료. PR [#76](https://github.com/onerty/room-reservation/pull/76) 열림(`feature-6/u9-source-ingestion` → `feature-try-ai-dlc`). 머지는 Main의 병합 조건 확인 뒤 진행.
- 2026-11-29: U10 Functional Design에서 사람이 정책 4건을 모두 권장안(A)으로 정함(메시지 ec4b1de3): Q1 관련 대사 경고는 사유를 넣어야 확정·전역 경고는 표시만, Q2 확정 뒤 늦게 발견된 거래는 LATE_TRANSACTION 조정(FR18.2 규칙으로 붙이거나 이월), Q3 기한 초과 시 자동 확정 없이 overdue 표시와 WARN, Q4 초기 반영 합산 환불은 환불 합계에 넣고 내역을 따로 표시. FD·NFR 요구사항·NFR 설계·인프라 설계 리뷰 모두 READY(Major는 문서에 반영), 코드 생성 계획 승인. 최신 `origin/feature-try-ai-dlc`(#51 `VERIFY_REDIS_DB` 포함) 병합, 충돌 없음, Flyway 추가 없음(Alembic 0003). `VERIFY_DB_NAME=yeogi_verify_u10 VERIFY_REDIS_DB=1 ./scripts/verify.sh` 종료 코드 0(Python 410건, 커버리지 95.42%, 단계 3 통과). 성능 전체 규모: 호스트 1,000명·거래 10만 건 월 생성 90.1초(목표 10분). 기준선 키트 33 PASS·3 FAIL(PY2·PY3·PY4, U5), 회귀 0건. U10 코드 리뷰 READY(Minor 4건 중 3건 수정: 명령줄 대상 월 검사, 호스트 응답 작성자 제외, 거래별 불변식 점검). 단위 확인 검증 0(Python 411건, 커버리지 95.45%), autonomous 승인. PR [#79](https://github.com/onerty/room-reservation/pull/79) 열림(`feature-7/u10-settlement-statement` → `feature-try-ai-dlc`). 머지는 Main의 병합 조건 확인 뒤 진행.
- 2026-11-29: U5 설계(FD·NFR·NFR 설계·인프라 설계) READY. 사람 결정: Q1 기존 FAILED·PENDING 결제는 결제 시도로 이관하고 FAILED만 예약 연결 해제, PENDING은 결제 차단(409 p0003)과 남은 수 로그(메시지 7bb0b4ab·3fa2f65e). Q2 귀속 스냅샷 없는 예약은 결제 거부 409 r0006. 코드 생성 계획 승인(메시지 0f2051c2). 변경 전 실행(커밋 A `869ccbb`, `yeogi_verify_u5_pre`): 특성 테스트 6/6. Flyway V7(`payment_attempt`, 기존 행 이관, 열 4개). `VERIFY_DB_NAME=yeogi_verify_u5 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh` 종료 코드 0(Flyway 1~7, customer 203건, 변경 Java 줄 커버리지 90.1%, Python 411건, 끝단 간 Spring 1·Python 8: 실제 결제·취소로 U9 원천 거래·환불과 U10 정산서·환불 조정 확인). 기준선 키트 36 PASS·0 FAIL, PY2·PY3·PY4 FAIL→PASS, 회귀 0건. U5 코드 리뷰 READY(Minor 4건 모두 반영: 교착 시험 이름, 초기 반영 대상 결제 상태 조건 시험, cancel_type 문서, 운영 시간대). 단위 확인 검증 0, autonomous 승인. PR [#81](https://github.com/onerty/room-reservation/pull/81) 열림(`feature-8/u5-payment-integrity` → `feature-try-ai-dlc`). 머지는 Main의 병합 조건 확인 뒤 진행. README PY2~PY4 반영과 계약 C6(`reason`, p0002·p0003) 반영은 Main에 요청.
- 2026-11-29: Main이 병합 조건(리뷰 READY, 계획 승인, 검증·기준선, 최신 통합 브랜치 포함, CI 통과)을 확인하고 PR #81을 머지(473c3b8), #8 닫음. README·기준선 문서에 PY2·PY3·PY4 PASS 반영(집계 PASS 21 · FAIL 0 · BLOCKED 1 · NOT TESTED 1). FL1(취소 뒤 같은 날짜 재예약)은 키트에 흐름 시나리오가 없어 BLOCKED 유지(취소 시 재고 복구는 PY2에서 확인). 계약 C6에 `reason`(255자 이하), p0002(403)·p0003(409)·r0006(409) 반영. 다음 Unit U6(#9) 배정.
- 2026-11-29: #83(기준선 키트 FL1 흐름 시나리오) PR #84를 Main이 머지, #83 닫음. FL1 BLOCKED→PASS, 기준선 37 PASS·회귀 0건. README 집계 PASS 22 · FAIL 0 · BLOCKED 0 · NOT TESTED 1.
- 2026-11-29: U6 설계(FD·NFR·NFR 설계·인프라 설계) READY(인프라는 2차). 사람 결정: Q1 A, 만료되는 예약의 이전 PENDING 결제 행은 그대로 두고 환불 기록을 만들지 않음(메시지 aa4f3967). Main이 배정 지시의 `payment_cancel.cancel_type=UNPAID_EXPIRED`를 철회(메시지 ced32bce). 코드 생성 계획 승인(메시지 63f2e802). 변경 전 실행(커밋 A `4ea83ac`, `yeogi_verify_u6_pre`): 특성 테스트 4/4. 스키마 변경 없음(V8 없음). `VERIFY_DB_NAME=yeogi_verify_u6 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh` 종료 코드 0(batch 40건, 변경 Java 줄 커버리지 97.9%, Python 411건, 끝단 간 Spring 1·Python 9: 실제 예약의 미결제 만료 → U9 만료 기록, 원천 거래 0). 만료 1,000건 5.9초. 기준선 키트 세 번 연속 37 PASS·0 FAIL, BA1·BA2 매번 PASS, 회귀 0건. U6 코드 리뷰 READY(1차 Major 1건·Minor 5건, 다시 받은 1차 Minor 4건: 스케줄러 시험 컨텍스트 닫기, 남은 PENDING 시험 데이터 정리 반영). 단위 확인 검증 0, autonomous 승인. PR [#86](https://github.com/onerty/room-reservation/pull/86) 열림(`feature-9/u6-reservation-expiry` → `feature-try-ai-dlc`). 머지는 Main의 병합 조건 확인 뒤 진행. 기준선 판정 변화 없음.
- 2026-11-29: Main이 병합 조건(리뷰 READY, 계획 승인, 검증·기준선 37 PASS·회귀 0, 최신 통합 브랜치 포함, CI 통과)을 확인하고 PR #86을 머지(4fcbe87), #9 닫음. 만료 시 payment_cancel을 만들지 않음(사람 결정 Q1 A) 확인. 기준선 판정 변화 없음(README 반영 없음). 다음 Unit U11(#10) 배정.
- 2026-11-29: U11 설계(FD·NFR·NFR 설계·인프라 설계) READY, 사람 질문 없음(정책은 FR21·계약 C7·C8·C9). 코드 생성 계획 승인(메시지 6d5a5c1c). Alembic 0004(표 `settlement_dispute`, `dispute_status_history`), Flyway·Spring 변경 없음. `VERIFY_DB_NAME=yeogi_verify_u11 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh` 종료 코드 0(Python 470건, U11 58건, 커버리지 95.79%, 끝단 간 통과). 성능: 이의 제기 0.018s, 승인 0.010s(항목 1,000건), 목록 0.009s. 기준선 키트 37 PASS·0 FAIL, 회귀 0건. U11 코드 리뷰 READY(Minor 5건, 2건 반영). 단위 확인 검증 통과, autonomous 승인. PR [#88](https://github.com/onerty/room-reservation/pull/88) 열림(`feature-10/u11-settlement-dispute` → `feature-try-ai-dlc`). 계약 C7·C8 추가 항목(409 사유 4개, 목록 필터) 반영을 Main에 요청. 기준선 판정 변화 없음.
- 2026-11-29: Main이 병합 조건(리뷰 READY, 계획 승인, 검증·기준선 37 PASS·회귀 0, 최신 통합 브랜치 포함, CI 통과)을 확인하고 PR #88을 머지(7a6655a), #10 닫음. 계약 C7·C8에 U11 409 사유 4개와 이의 목록 쿼리(status·statementId·limit·offset) 반영(docs PR). 다음 Unit U7(#11) 배정.
- 2026-11-29: U7 설계(FD·NFR·NFR 설계·인프라 설계) READY(사람의 계획 변경 요청으로 FD부터 다시 고쳐 재리뷰도 모두 READY). 사람 결정: Q1 A 귀속은 스냅샷, 없으면 객실 유형·숙소·호스트 연결로 정함(메시지 f0d50a75), Q2 A 결제 완료 사건이 있는 예약은 건너뛰고 U9 대사 대상·운영 시작 전 환불 검사를 맞춤(메시지 f512a11d), Q3 A 결제 완료 사건이 없는 COMPLETED 건은 모두 NEEDS_REVIEW(CANCEL_UNCERTAIN)이고 관리자가 지정해야 정산됨(메시지 e7000f70). 코드 생성 계획 승인(메시지 b1897220). Flyway V8·Alembic 0005 없음. `VERIFY_DB_NAME=yeogi_verify_u7 BASELINE_PORT_OFFSET=10 VERIFY_REDIS_DB=1 ./scripts/verify.sh` 종료 코드 0(yeogi-batch 85건, 변경 Java 줄 커버리지 99.6%, Python 477건, 커버리지 95.79%, 끝단 간 기존 9건·초기 반영 4건). 초기 반영 1,000건 5.88s. 기준선 37 PASS·회귀 0건. 코드 리뷰 READY(Minor 3건). 실제 개발·운영 DB에는 실행하지 않음. 운영 시작 시각(OQ6)은 운영 실행 직전에 사람이 정함. 계약 1.1·1.3절과 U9 규칙 문구 반영은 Main에 요청.
- 2026-11-29: U7 단위 확인은 autonomous 모드로 검증 후 자동 승인. PR [#92](https://github.com/onerty/room-reservation/pull/92) 열림. 머지는 Main이 확인 뒤 진행.
- 2026-11-29: 사람의 요청으로 병합 조건(리뷰 READY, 계획 승인, 검증·기준선 37 PASS·회귀 0, CI 통과)을 기록과 로그로 확인하고 PR #92를 머지(6364ba6). 계약 1.1·1.3절과 U9 BR5.3·BR9.1 문구에 U7 BR6.1·BR6.2 반영(docs PR). 정산 Unit 11개 머지 완료. 기준선 판정 변화 없음. 다음은 Build and Test(시작하지 않음). 운영 시작 시각과 실제 초기 반영 실행은 사람이 정하며, 실행 전에 일부 금액만 환불된 CANCELED 건이 0건인지 확인이 필요함.
