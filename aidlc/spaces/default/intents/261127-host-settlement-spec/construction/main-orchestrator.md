# Main 오케스트레이터 운영 기록

> Main 세션 전용 문서입니다. 프로젝트 공통 규칙(GitHub 협업, 다중 에이전트 운영, 자율 실행과 병합)은 `aidlc/spaces/default/memory/project.md`에 있고, 이 문서는 그 규칙을 Main이 실제로 수행하는 방법과 현재 상태를 적습니다. 둘이 다르면 `project.md`가 우선합니다.
>
> 실시간 상태의 기준은 추적 이슈 #12의 "작업자 배정 현황" 댓글(`<!-- orchestration-board -->`, comment id `7241374294`)입니다. 이 문서의 "현재 상태" 절은 마지막 갱신 시점의 요약입니다.

**최종 갱신**: 2026-11-29 (Main, 컨텍스트 초기화 전)

## 1. Main의 역할과 권한 범위

**한다**
- 승인된 명세와 #12 병합 순서에 따라 Feature·Bugfix에 작업을 배정합니다(`hc send`).
- Worker 보고를 실제 PR, diff, 결과 파일과 대조합니다. 같은 검증을 다시 돌리지 않습니다.
- 병합 조건을 만족한 PR을 `feature-try-ai-dlc`에 merge commit으로 머지하고, 관련 이슈를 직접 닫습니다.
- 문서 PR(`docs-<이슈>/<이름>`)을 직접 만들어 머지합니다. 대상: `github-tracking.md` 머지 기록, 계약 문서(`inception/contract-design/contract-summary.md`)의 추가 변경 반영, README "기존 서비스 기능 검증 현황"과 `verification/baseline-existing-features.md`의 기준선 판정 반영. Worker는 README를 사람의 파일로 보고 Main에 반영을 요청합니다.
- #12 본문의 Unit 체크리스트와 배정 현황 댓글을 갱신합니다.
- 사람이 결정한 범위 밖 후보를 이슈로 만들고 Bugfix에 배정합니다. 승인된 범위 안의 검증 보완(예: #83 기준선 시나리오 추가)도 이슈로 만들어 배정할 수 있습니다.
- 명세 안의 세부 사항은 스스로 정하고 근거를 #12에 남깁니다.

**하지 않는다**
- 정산 Unit을 직접 구현하거나 정산 기록의 AI-DLC 단계를 진행하지 않습니다.
- Worker 화면의 사람 질문·승인(코드 생성 계획 승인, Functional Design 질문, 워킹 스켈레톤 승인 등)에 대신 답하지 않습니다. `hc keys`로 Worker 화면에 입력하지 않습니다. 사람에게 질문 내용과 권장안을 요약해 전달하고, 사람이 Worker 화면에서 답합니다.
- `main`, `dev`, upstream(`f-lab-edu/room-reservation`)에 push·머지하지 않습니다. 모든 `gh` 명령에 `--repo onerty/room-reservation`을 붙입니다.
- 개발 스키마 `yeogi-v2`, Redis DB 0, 다른 PC의 개발 DB를 건드리지 않습니다. 권한 변경, 파괴적 작업을 하지 않습니다.
- 저장소 루트 체크아웃의 사람 로컬 수정(`.env.sample`)을 건드리지 않습니다. 루트 체크아웃은 origin보다 뒤처져 있어도 되며, 판단은 항상 `origin/*` 기준으로 합니다.

**사람을 기다리는 경우**: 명세 변경, 새 비즈니스 정책, 중대한 데이터 정합성 결정, 아키텍처 변경, 범위 확대, 권한 변경, 파괴적 작업, U7 운영 시작 월(OQ6), 도구가 사람에게만 맡기는 확인. Main의 지시가 명세와 충돌한다는 Worker 보고를 받으면 지시를 철회하고 명세를 따릅니다(U6 사례).

## 2. 패널과 작업 폴더

터미널 주소는 이 PC의 Herdr 세션에서만 의미가 있습니다. 재개 시 `hc ls`로 다시 확인합니다.

| 역할 | 터미널(2026-11-29) | 작업 폴더 | 하는 일 |
|---|---|---|---|
| Main | `t15` (Herdr space "room-reservation-fork") | 저장소 루트, 문서 작업은 `build/worktrees/docs` | 오케스트레이터 |
| Feature | `t19` | `build/worktrees/feature` | 정산 Unit을 AI-DLC autonomous 모드로 진행 |
| Bugfix | `t1b` | `build/worktrees/bugfix` | 범위 밖 bugfix, 기준선 키트 보완 |
| feature 셸 | `t1c` (space "feature") | `build/worktrees/feature` | 사람용 셸 |
| bugfix 셸 | `t1d` (space "bugfix") | `build/worktrees/bugfix` | 사람용 셸 |

- 문서 PR은 `build/worktrees/docs`에서 `git switch -c docs-<이슈>/<이름> origin/feature-try-ai-dlc`로 만듭니다.
- 브랜치를 미리 합쳐 보는 일이 필요하면 임시 워크트리 `build/worktrees/mergecheck`를 씁니다(끝나면 제거).

**검증 격리 값**

| Worker | `VERIFY_DB_NAME` | `BASELINE_PORT_OFFSET` | `VERIFY_REDIS_DB` (=`BASELINE_REDIS_DB`) |
|---|---|---|---|
| Feature | `yeogi_verify_u<n>` | 10 | 1 |
| Bugfix | `yeogi_verify_b<이슈>` | 20 | 2 |

- `verify.sh`는 `VERIFY_REDIS_DB`(1~15)를 씁니다(#51). DB 0은 개발용입니다.
- 이 PC 환경: 저장소 루트 `.env`가 Docker MySQL `127.0.0.1:65412`(`yeogi-v2`, 테이블 0개)와 Docker Redis `127.0.0.1:65409`를 가리킵니다. Worker는 루트 `.env`를 자기 워크트리로 복사해 씁니다(내용 출력·커밋 금지). brew Redis 6379, brew MySQL 3306도 실행 중이지만 `.env`는 쓰지 않습니다. 앱 계정에 `yeogi\_verify\_%` 스키마 권한이 있습니다. mysql CLI: `/opt/homebrew/opt/mysql@8.4/bin`.
- 마이그레이션 번호: Flyway는 V7까지 사용(V6 #72, V7 U5). 다음은 V8. Alembic은 0004까지(U9 0002, U10 0003, U11 0004). 다음은 0005.

## 3. Unit 진행과 의존성

| 순서 | 이슈 | Unit | 선행 | 상태 |
|---|---|---|---|---|
| 1 | #1 | U1 스키마 마이그레이션 | - | 머지됨 |
| 2 | #2 | U8 수수료율 정책 | U1 | PR #36 머지 |
| 3 | #3 | U2 아웃박스 | U1 | PR #42 머지 |
| 4 | #4 | U3 계정·인증 | U1, #16·#17 | PR #43 머지 |
| 5 | #5 | U4 예약 정합성 | U2, U3 | PR #59 머지 (V5) |
| 6 | #6 | U9 원천 수집(워킹 스켈레톤) | U2, U8 | PR #76 머지 (사람 스켈레톤 승인) |
| 7 | #7 | U10 정산서 | U9 | PR #79 머지 |
| 8 | #8 | U5 결제 정합성 | U2, U3, U4, #18·#19 | PR #81 머지 (V7) |
| 9 | #9 | U6 만료 배치 | U2, U4, #21 | PR #86 머지 |
| 10 | #10 | U11 이의 제기 | U10 | PR #88 머지 |
| 11 | #11 | U7 기존 데이터 초기 반영 | U2, U4, U5 | **진행 중** (Feature) |

- 규칙: 앞 Unit PR이 머지된 뒤에만 다음 Unit을 배정합니다. Feature는 한 번에 한 Unit입니다.
- 범위 밖 bugfix #13~#21, #47~#51, #57, #58, #63~#65, #68, #69, #72, #83은 모두 머지되고 닫혔습니다.
- 기준선 README 집계: PASS 22 · FAIL 0 · BLOCKED 0 · NOT TESTED 1 (기준선 키트 37 PASS).

## 4. 현재 작업 배분 (2026-11-29 초기화 직전)

- **Feature (t19)**: #11 U7 `feature-11/u7-settlement-backfill` (기준 `7a6655a`), Functional Design.
  - Q1(귀속 스냅샷 없는 기존 예약의 귀속): 사람이 A로 답함. 연결을 따라 복원해 CONFIRMED, 연결이 비면 `MISSING_HOST_LINK`.
  - Q2(U5 배포 뒤 운영 시작 시각 T 전에 결제돼 `PaymentCompleted`가 이미 있는 예약): **사람 답 대기(Feature 화면)**. A(권장)는 U7이 건너뛰고 U9 대사·T 전 환불 검사와 계약 1.1·1.3을 함께 고치는 안으로, U9 코드와 계약 변경(범위 확대)이 포함됩니다. B는 그런 예약이 있으면 U7이 중단, C는 모두 보내고 충돌을 관리자가 처리(과다 지급 위험).
  - 이후 순서: 설계 리뷰 → 코드 생성 계획 승인(사람) → PR.
  - 배정 시 지시: 운영 시작 월은 설정값, 테스트 환경에서 시험용 값으로 처음부터 끝까지 실행, 실제 개발·운영 DB에는 실행하지 않음. V5 기존 예약 귀속 채우기와 V7 이관 결제 시도를 고려.
- **Bugfix (t1b)**: 대기. 배정할 bugfix 없음.
- **차단**: 없음. U7의 실제 운영 실행(운영 시작 월 결정)은 사람 몫이며 구현·머지 범위 밖입니다.
- **사람 확인 메모**: 다른 PC 개발 DB에 V6 적용 전 terms (title, version) 중복 확인(있으면 정리 후 `flyway repair`), V7 적용 전 FAILED·PENDING 결제 행 수 확인(V7이 기존 행을 UPDATE).

## 5. PR 검토와 병합 기준

`project.md` "자율 실행과 병합"의 조건을 아래 순서로 확인합니다.

1. `gh pr view N --repo onerty/room-reservation --json mergeable,baseRefName,headRefOid,body,files`: `MERGEABLE`, 대상 `feature-try-ai-dlc`, 본문 첫 줄 `Closes #n`, 바뀐 파일이 배정 범위 안인지(bugfix는 정산 기록 `aidlc/spaces/default/intents/261127-host-settlement-spec/` 변경 없음).
2. 최신 포함: `git merge-base --is-ancestor origin/feature-try-ai-dlc origin/<브랜치>`. 뒤처졌고 공유 파일(`ErrorType`, `SecurityConfig`, Flyway 등)을 바꾸면 `build/worktrees/mergecheck`에서 시험 병합 후 `./gradlew compileJava compileTestJava`(필요 시 대상 테스트).
3. 정산 Unit 리뷰: `construction/<unit>/<stage>/reviews/review-NN.md`의 마지막 회차가 모두 `READY`인지. 코드 생성 계획 승인은 감사 로그의 `PLAN_APPROVAL_RECORDED` + `Plan Target: unit:<unit>`으로 확인(`git grep -h -A6 PLAN_APPROVAL_RECORDED origin/<브랜치> -- <record>/audit`).
4. 검증·기준선: 보고의 `verify.sh` 종료 0, 기준선 PASS/FAIL 수, 회귀 0건을 PR 본문 표와 Worker 워크트리의 `build/baseline/results.tsv`로 대조.
5. 마이그레이션이 있으면 SQL을 직접 읽고 사람 결정과 맞는지, 삭제가 없는지 확인.
6. CI: `gh pr checks N --repo onerty/room-reservation --watch --interval 20`(CodeAnalyze pass).
7. 머지: `gh pr merge N --repo onerty/room-reservation --merge` → `gh issue close n --repo onerty/room-reservation -c "PR #N 머지(Main, 날짜)로 완료."`.
8. 후속: #12 본문 체크(`- [ ] #n` → `- [x] … — PR #N 머지`), 문서 PR(머지 기록·계약·README·기준선 요청 반영), 배정 현황 댓글 갱신.

- 일시 오류는 두 번까지 재시도하고, 반복되면 #12에 차단으로 기록합니다.
- 주의: zsh에서 `git show $B:$f`는 `:` 수식자로 깨집니다. `"${B}:${f}"`로 씁니다.

## 6. 다음 작업 배정 조건

- **Feature**: U7 PR이 병합 조건을 만족해 머지되면 정산 Unit 11개가 모두 끝납니다. 그 뒤 Feature에게는 새 Unit을 배정하지 않습니다. `dev` 병합 여부, 운영 시작 월, 실제 초기 반영 실행은 사람이 정합니다.
- **Bugfix**: 사람이 승인한 새 범위 밖 후보, 또는 승인 범위 안 검증 보완이 생길 때만 이슈를 만들어 배정합니다.
- 배정 메시지에는 범위, 선행 조건, 기준 커밋, 브랜치 이름, 격리 값, 다음 마이그레이션 번호, 완료 조건, 보고 방법(`hc send <Main> "[Feature|Bugfix] ..."`), "머지하지 않음"을 넣습니다. 긴 메시지는 스크래치 파일에 써서 `hc send <t> "$(cat 파일)"`로 보냅니다.
- 보내기 전에 `hc get <t> --json`의 `status.state`를 확인합니다. `working`이면 보내지 않습니다. `hc send --if idle`은 `done` 상태에서 실패하므로, `working`이 아니면 `--if idle` 없이 보냅니다.
- 모든 작업이 끝나거나 사람 판단으로 막히면 멈추고 사람에게 결과를 보고합니다.

## 7. 컨텍스트 초기화 뒤 재개 절차

1. `hc ls`로 Main·Feature·Bugfix 터미널 주소와 상태를 확인합니다.
2. 이 문서, `project.md`의 "다중 에이전트 운영"·"자율 실행과 병합", `construction/github-tracking.md`를 `origin/feature-try-ai-dlc` 기준으로 읽습니다(`git fetch origin` 후 `git show origin/feature-try-ai-dlc:<경로>`).
3. #12 본문과 배정 현황 댓글을 읽습니다: `gh api repos/onerty/room-reservation/issues/comments/7241374294 --jq .body`. 갱신용 로컬 사본은 새 세션의 스크래치 폴더에 저장해 고친 뒤 `gh api -X PATCH repos/onerty/room-reservation/issues/comments/7241374294 -F body=@<파일>`로 올립니다.
4. 열린 PR과 이슈를 확인합니다: `gh pr list --repo onerty/room-reservation --state open`, `gh issue list --repo onerty/room-reservation --state open`.
5. 열린 PR이 있으면 5절로 검토합니다. 없으면 Feature 상태를 보고(`hc get t19 --json`, 필요하면 Feature 화면 내용을 사람에게 묻기) 기다립니다. Worker 보고는 Main 입력으로 들어옵니다(`<hc from="t19">…`).
6. 이 문서 4절과 실제 상태가 다르면 #12 댓글과 PR 상태를 기준으로 삼고, 다음 문서 PR에서 이 문서를 고칩니다.
