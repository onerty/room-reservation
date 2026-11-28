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
| 1 | U1 u1-schema-migration | B1 | - | [#1](https://github.com/onerty/room-reservation/issues/1) | - | - | 이슈 생성 |
| 2 | U8 u8-commission-policy | B2 | - | [#2](https://github.com/onerty/room-reservation/issues/2) | - | - | 이슈 생성 |
| 3 | U2 u2-settlement-outbox | B1 | U1 (#1) | [#3](https://github.com/onerty/room-reservation/issues/3) | - | - | 이슈 생성 |
| 4 | U3 u3-identity-access | B3 | U1 (#1) | [#4](https://github.com/onerty/room-reservation/issues/4) | - | - | 이슈 생성 |
| 5 | U4 u4-reservation-integrity | B3 | U1, U2 (#1, #3) | [#5](https://github.com/onerty/room-reservation/issues/5) | - | - | 이슈 생성 |
| 6 | U9 u9-source-ingestion (워킹 스켈레톤 승인) | B2 | U2, U8 (#3, #2) | [#6](https://github.com/onerty/room-reservation/issues/6) | - | - | 이슈 생성 |
| 7 | U10 u10-settlement-statement | B6 | U9 (#6) | [#7](https://github.com/onerty/room-reservation/issues/7) | - | - | 이슈 생성 |
| 8 | U5 u5-payment-integrity | B4 | U1, U2, U3, U4 (#1, #3, #4, #5) | [#8](https://github.com/onerty/room-reservation/issues/8) | - | - | 이슈 생성 |
| 9 | U6 u6-reservation-expiry | B5 | U2, U4 (#3, #5) | [#9](https://github.com/onerty/room-reservation/issues/9) | - | - | 이슈 생성 |
| 10 | U11 u11-settlement-dispute | B8 | U10 (#7) | [#10](https://github.com/onerty/room-reservation/issues/10) | - | - | 이슈 생성 |
| 11 | U7 u7-settlement-backfill | B7 | U2, U4, U5 (#3, #5, #8) | [#11](https://github.com/onerty/room-reservation/issues/11) | - | - | 이슈 생성 |

## 기록

- 2026-11-28: 협업 계획 승인. 프로젝트 규칙 기록. 이슈 생성은 fork의 Issues 활성화 후 진행.
- 2026-11-28: fork Issues 활성화 후 추적 이슈 #12와 단위 이슈 #1~#11 생성. 다음: scope를 `feature`로 바꿔 구현 단계 시작(사람이 시작을 지시하면), 첫 단위 U1(#1).

- 2026-11-28: 기존 기능 기준선 점검 완료 (`verification/baseline-existing-features.md`). 구현을 막는 선행 오류 없음. 객실 생성 배치 실패는 별도 bugfix 후보.
- 2026-11-28: 기준선 검증을 기존 서비스 전체(22개 대상)로 확장. PASS 10 · FAIL 10 · BLOCKED 1 · NOT TESTED 1. 재검증 키트 `scripts/baseline/`, 요약은 README. 각 단위 완료 시 키트를 다시 실행해 회귀 확인.

## 범위 밖 bugfix (별도 브랜치, 병렬)

브랜치: `bugfix-<이슈번호>/<이름>` (기준 `feature-try-ai-dlc`, PR 대상 `feature-try-ai-dlc`). 병합 순서는 추적 이슈 #12.

| 이슈 | 내용 | 기준선 항목 | 겹치는 정산 Unit | 권장 병합 시점 | 상태 |
|---|---|---|---|---|---|
| [#13](https://github.com/onerty/room-reservation/issues/13) | 기준선 키트 병렬 실행 지원 | - | 없음 | 가장 먼저 | 이슈 생성 |
| [#14](https://github.com/onerty/room-reservation/issues/14) | Redis 설정이 .env 무시 | 신규 | U4, U1(설정 파일) | U4 전 | 이슈 생성 |
| [#15](https://github.com/onerty/room-reservation/issues/15) | 인증번호 응답 노출 | CU3b | 없음 | 아무 때나 | 이슈 생성 |
| [#16](https://github.com/onerty/room-reservation/issues/16) | 비밀번호 평문 저장·비교 | CU5b | U3 | U3 전 | 이슈 생성 |
| [#17](https://github.com/onerty/room-reservation/issues/17) | 로그인 응답 비밀번호 노출 | CA1b | U3 | U3 전 | 이슈 생성 |
| [#18](https://github.com/onerty/room-reservation/issues/18) | 로그아웃 토큰 계속 동작 | CA4 | U3, #14 | U3 후·U5 전 | 이슈 생성 |
| [#19](https://github.com/onerty/room-reservation/issues/19) | 토큰 없는 /me 500 | CA2 | U3, U5 | U3 후·U5 전 | 이슈 생성 |
| [#20](https://github.com/onerty/room-reservation/issues/20) | 객실 유형 조회 500 | RO3 | 없음 | 아무 때나 | 이슈 생성 |
| [#21](https://github.com/onerty/room-reservation/issues/21) | 객실 생성 배치 실패 | BA2 | U6, U7, U1(설정 파일) | U6 전 | 이슈 생성 |
- 2026-11-28: 기준선 커밋 2개 push. 범위 밖 bugfix 이슈 #13~#21 등록, 병합 순서와 PR 검증 규칙을 #12와 project.md에 기록. 시각 기준 결정(ADR-015)을 설계 문서와 #3·#6에 반영.
- 2026-11-28: `0321fdd` push. 시각 기준(ADR-015) 섹션을 단위 이슈 #1·#2·#5·#7·#8·#9·#10·#11에 추가(#3·#6은 앞서 반영). U3(#4)는 영향 없음(JWT 만료는 epoch 기준).
