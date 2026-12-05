# 작업 방식 발견 근거

> 상태: 최종 통합본. 협업 에이전트가 꺼져 있어 리드(pipeline-deploy) 혼자 근거를 살폈고, 지원 에이전트 검토는 없습니다. 아래 "인터뷰 결정"은 `practices-discovery-questions.md`(Q1–Q15, 승인 단계 수정 요청에 따른 Q16, 종합 확인 "Looks correct")의 사람 답을 옮긴 것입니다.
> 근거 조사 시점: 2026-12-05T08:49:14Z, 최종 통합 시점: 2026-12-05T09:04:28Z, Q16 반영 시점: 2026-12-05T09:09:27Z, 모두 커밋 `bb5c941194a77212664909a7ea5b8b92b89c866d`(브랜치 `feature-try-ai-dlc-v2`).
> AI-DLC 설치물(`.claude/`, `aidlc/`, `aidlc.settings.json`)은 프로젝트 관례로 보지 않았습니다. 다만 지난 AI-DLC 시도 브랜치에 사람이 지시해 기록한 협업 규칙은 "지난 시도의 사람 결정"으로 참고했고, 이번에도 유효한지는 질문으로 올렸습니다.

## 살펴본 근거와 추론

### 1. 기존 코드 분석 결과(code knowledge base)

경로: `aidlc/spaces/default/codekb/room-reservation-fork/`

| 문서 | 확인한 사실 | 추론 |
|------|-------------|------|
| `technology-stack.md` | Java 17 toolchain, Gradle 8.12.1(Groovy DSL), Spring Boot 3.4.3, JUnit 5 + spring-boot-starter-test, CI는 GitHub Actions, 정적 분석 SonarCloud, 로컬 실행은 `compose.yaml`(MySQL 8.4, Redis 7.4), 마이그레이션 도구 없음 | 코드 스타일은 Java 관례, 테스트 도구는 JUnit 5/Mockito/AssertJ. 배포 관련 도구 없음 |
| `code-structure.md` | 기능(도메인) 단위 패키지, `controller → service → repository`, record DTO, `BaseResponse` 래핑, `YeogiException(ErrorType)`, setter 기반 트랜잭션 스크립트, `@Transactional` 미사용 | Code Style 절의 관례 목록 근거 |
| `dependencies.md` | 네 앱 모듈이 `yeogi-common`에 의존, 모듈별 저장소 중복 정의, `yeogi-customer`만 Redis 사용 | 새 공통 로직의 위치(`yeogi-common`) 관례 근거 |
| `code-quality-assessment.md` | 테스트 4개뿐(`contextLoads` 3, `TermServiceTest`), 예약·결제·취소 경로 테스트 0개, 커버리지 도구·Testcontainers·테스트 프로필 없음, 린터·포매터 설정 없음, CI는 Redis 서비스 없음·없는 `docker-compose.yml` 참조, SonarCloud `continue-on-error: true`, CD 없음 | 확립된 테스트 방법론 없음 → test-after 기본값. 커버리지 하한을 측정할 수단이 없음. 품질 게이트가 병합을 막지 않음 |
| `architecture.md` | 공유 DB를 쓰는 모듈러 모놀리스(배포 단위 4개), 앱 간 통신 없음 | 배포 단위는 여럿이지만 실제 배포 환경은 없음 |
| `business-overview.md` | 학습용 Spring Boot/JPA 템플릿에서 출발한 숙박 예약 백엔드 | 사이드·학습 프로젝트 규모에 맞춘 가벼운 절차가 적합 |

### 2. Git 이력(읽기 전용 명령)

- `git log --oneline -60`, `git log --merges --oneline -30`
  - upstream 시절(PR #3~#47): `feature-<이슈>`, `feature-<이슈>-<이름>`, `feature-<이슈>/<이름>` 브랜치 → `dev`로 PR, **GitHub 병합 커밋**("Merge pull request #n from f-lab-edu/…"). squash 흔적 없음.
  - 커밋 메시지: upstream은 `#38 feat: 숙소 예약`처럼 이슈 번호 + Conventional 접두어 + 한국어 제목. fork 이후(이번 작업 포함)는 `docs: …`, `chore: …`, `fix(customer): …`처럼 접두어(+선택적 범위) + 한국어 제목.
  - 테스트는 `test: ActualRoom 전체 조회 시간 측정용 …`처럼 기능 커밋과 따로 들어옴 → 테스트 우선 흔적 없음.
  - 작성자는 1명(116 커밋 전부 같은 사람) → 1인 개발과 일치(C-O1).
- `git branch -a`, `git remote -v`
  - `origin` = fork `onerty/room-reservation`, `upstream` = `f-lab-edu/room-reservation`(push 주소 `DISABLED`).
  - 로컬 브랜치: `feature-try-ai-dlc`, `feature-try-ai-dlc-v2`(현재), `feature-1/u1-schema-migration`, `bugfix-14/redis-config`, `docs-12/construction-setup`, `docs-12/restore-multi-model-rule` → fork에서는 `<종류>-<이슈번호>/<이름>` 규칙.
- `git log --first-parent main`: fork `main`은 `Initial commit`과 CI 파일 생성·되돌림 4개뿐. `origin/dev`가 실제 코드 줄기(main보다 102 커밋 앞섬).
- `git merge-base HEAD origin/dev` = `c4eed6a`: 현재 브랜치 `feature-try-ai-dlc-v2`는 `dev` 끝에서 파생. 그 뒤 커밋은 PR 템플릿, compose 수정, AI-DLC 설정·기록 커밋이 현재 브랜치에 직접 올라감(병합 커밋 없음).
- 지난 시도 브랜치 `feature-try-ai-dlc`, `docs-12/construction-setup`의 `aidlc/spaces/default/memory/project.md`(읽기 전용 `git show`)
  - `- **Integration branch**: feature-try-ai-dlc`, `dev`에서 파생.
  - 사람이 지시한 협업 규칙(2026-11-28): 단위마다 이슈 하나, `feature-<이슈번호>/<단위 이름>` 브랜치, 통합 브랜치 직접 커밋 금지, PR 본문 규칙(간결, `Closes #n`, 테스트 결과), **PR 승인·병합은 사람이 직접(AI는 병합하지 않음)**, 앞 PR 병합 전 다음 단위 시작 금지, **`main`·`dev`·upstream 직접 push·병합 금지**, `dev` 병합은 별도 결정, 문서 변경은 `docs-<이슈번호>/<이름>` 브랜치로 분리, PR마다 기준선 검증 키트 실행.
  - 워킹 스켈레톤: 도구가 첫 단위만 검사할 수 있어 스켈레톤 절차를 끄고, 끝단 간 스켈레톤은 특정 단위에서 사람이 승인.
  - 이 브랜치의 `team.md`는 비어 있음(작업 방식 확정 없이 `project.md`에만 기록).
  - 추론: 같은 사람의 최근 결정이므로 이번 작업에도 대부분 이어질 가능성이 높다고 보고, 강제 규칙으로 바로 넣지 않고 인터뷰 질문(Q2~Q5)으로 올림. 사람이 Q4에서 모두 유지하기로 답해 `discovered-rules.md`에 기록함.

### 3. CI·배포·저장소 설정

| 파일 | 확인한 사실 | 추론 |
|------|-------------|------|
| `.github/workflows/main.yml` | `main`, `dev`에 대한 push·PR에서만 실행. MySQL 8.0 서비스만 있고 Redis 없음. 앱 모듈별 `build -x test` 후 `./gradlew test`, 마지막에 없는 `docker-compose.yml` 빌드 | 통합 브랜치(`feature-try-ai-dlc-v2`) 대상 PR에서는 CI가 돌지 않음. 돌아도 마지막 단계는 실패할 구조 → "병합 전 CI 실행"을 지금 그대로 채울 수 없음 |
| `.github/workflows/sonarcloud-analyze.yml` | 모든 PR에서 실행, `continue-on-error: true`, `f-lab-edu-1` 조직 키, node_modules 캐시 경로(템플릿 잔재) | 품질 게이트 역할 없음. fork에서 토큰이 없으면 실패하지만 병합을 막지 않음 |
| `.github/pull_request_template.md` | 관련 이슈 / 변경 사항 / 기술적 결정 / 검증 / 참고 | PR 작성 관례 근거 |
| `compose.yaml`, `.env.sample` | 로컬 MySQL 8.4·Redis 7.4(127.0.0.1 바인딩), 환경 변수로 접속 정보 | 로컬 검증 환경 근거(C-E1) |
| `build.gradle` | 루트 `subprojects`에서 공통 의존·`useJUnitPlatform()`. JaCoCo·Spotless·Checkstyle 플러그인 없음 | 커버리지·포매터 도구 없음 |
| `.vscode/settings.json` | Java null 분석 자동 설정뿐 | 공유 포매터 설정 없음 |
| `.gitignore` | `.env`, `build`, `.gradle`, `.idea`, `bin/` 제외 | 비밀값은 `.env`로 분리하는 관례 |
| upstream `feature-cicd` 브랜치 | `deploy.yml`, Dockerfile 추가 시도, `dev`에 미병합 | 배포 파이프라인은 시도만 있고 쓰이지 않음 |

### 4. Ideation 맥락(읽기 전용)

- `ideation/feasibility/constraint-register.md`: 1인 개발자(C-O1), 기능은 이슈로 관리하고 PR 단위로 문서화(C-O2), 마감 없음(C-O3), 로컬 환경에서만 실행·검증(C-E1), 예약·결제 회귀 없음(C-T2).
- `ideation/scope-definition/scope-document.md`: 백로그 항목 하나 = 이슈 하나 = PR 하나, "최소 동작 묶음"(결제 완료 예약의 고객 셀프 취소를 끝단 간 먼저 완성), 회귀 테스트는 변경 지점으로 한정, 클라우드 배포·운영 모니터링은 범위 밖.

### 5. 프레임워크 기본값(참고만, 팀 사실 아님)

`aidlc/spaces/default/memory/org.md`: trunk-based, 통합 브랜치 `main`, squash 병합 / `feature` 범위는 80% 라인 커버리지 하한 + 병합 전 CI 실행 / 병합 시 스테이징 배포, 운영 배포는 수동 승인 / 포매터·린터는 프로젝트 설정을 따름. 이 프로젝트의 근거와 여러 곳에서 다르며, 인터뷰에서 팀 값으로 대체했습니다(아래 결정 참고).

## 인터뷰 결정

출처: `practices-discovery-questions.md`. 모든 질문에서 사람이 추천 선택지를 골랐고(Q8 제외), 종합 확인에서 "Looks correct"로 확정했습니다. Q16은 승인 단계에서 사람이 "구현 단계 브랜치 충돌 지금 정하기"로 수정을 요청해 추가한 질문이며, 답한 뒤 종합 확인을 다시 받았습니다.

| 질문 | 결정 | 반영 위치 |
|------|------|-----------|
| Q1. 통합 브랜치 | A. `feature-try-ai-dlc-v2` | Way of Working (`Integration branch`) |
| Q2. 브랜치·PR 흐름 | A. 이슈마다 통합 브랜치에서 `feature-<이슈번호>/<이름>` 브랜치, 통합 브랜치 대상 PR을 사람이 검토·병합 | Way of Working |
| Q3. 병합 방식 | A. 병합 커밋(merge commit) | Way of Working |
| Q4. AI 금지 사항 | A. 모두 유지해 강제 규칙으로 기록 (`main`·`dev`·upstream 직접 push·병합 금지, AI의 PR 병합 금지, 앞 PR 병합 전 다음 항목 시작 금지) | `discovered-rules.md` `## Forbidden`, Way of Working |
| Q5. AI-DLC 기록 커밋 | A. 통합 브랜치에 단계마다 바로 커밋, push 없음 | Way of Working |
| Q6. 커밋 메시지 | A. Conventional 접두어(+선택적 범위) + 한국어 제목, 이슈 번호는 PR 본문(`Closes #n`)에만 | Way of Working |
| Q7. 워킹 스켈레톤 | A. 예 — 첫 단위는 결제 완료 예약의 고객 셀프 취소 최소 묶음(동시 요청 포함 불일치 0건 검증까지), 로컬 검증 명령으로 확인 후 사람 승인 | Walking Skeleton |
| Q8. 포매터·린터 | B. Spotless(google-java-format)·`.editorconfig` 도입 (추천 A와 다른 선택) | Code Style |
| Q9. 테스트 시점 | A. test-after — 계층 구현 후 그 계층의 테스트 작성·실행 | Testing Posture (`Methodology`, `Ordering`) |
| Q10. 커버리지 | B. JaCoCo 도입, 수치 하한 없이 보고만. 취소 시나리오·동시성·정합성 테스트 목록 전부 통과가 기준 (프레임워크 기본 80% 하한을 대신하는 팀 확정 목표) | Testing Posture |
| Q11. 병합 전 검사 | A. 로컬 검증 명령(전체 테스트) 통과가 병합 조건, 결과를 PR 본문에 첨부 | Testing Posture |
| Q12. DB·Redis 테스트 | A. `compose.yaml`로 띄운 로컬 MySQL·Redis에 붙여 실행 | Testing Posture |
| Q13. 배포·완료 기준 | A. 배포 없음. PR이 통합 브랜치에 병합되고 로컬 검증이 통과하면 완료. 운영 단계 산출물은 로컬 실행·되돌리기 절차로 축소 | Deployment |
| Q14. 스키마 변경 | A. `ddl-auto: update` 유지, 되돌리기 절차에 수동 스키마 정리 기재 | Deployment |
| Q15. 포매터 적용 범위 | A. Spotless(google-java-format) + `.editorconfig`, 이번 작업에서 새로 만들거나 고친 파일에만 적용, 기존 코드는 손대지 않음 | Code Style |
| Q16. 구현 단계 작업 브랜치와 PR 흐름 | A. AI가 항목마다 통합 브랜치 최신 상태에서 만든 `feature-<이슈번호>/<이름>` 브랜치에서 작업·커밋하고, fork(`origin`)에 push한 뒤 통합 브랜치 대상 PR을 엶. 검토·병합은 사람이 함. AI-DLC 기본값(`bolt-<id8>_<slug>` 브랜치를 PR 없이 통합 브랜치에 바로 병합)은 쓰지 않음. Q5(기록 커밋)는 그대로 | Way of Working |

## 남은 불확실성

- 테스트의 로컬 실행 가능 여부(로컬 MySQL·Redis 기동, `yeogi-customer` `contextLoads`의 Redis 의존)는 이번 단계에서 빌드·테스트를 실행하지 않아 확인하지 않았습니다. "정해진 로컬 검증 명령"의 정확한 내용도 아직 정해지지 않았으며, 구현 단계에서 사람이 승인한 검증 명령으로 기록해야 합니다.
- Spotless를 "새로 만들거나 고친 파일에만" 적용하는 구체 방식(예: `ratchetFrom` 기준 브랜치 설정)은 구현 단계에서 정합니다. 기존 파일을 고칠 때 파일 전체가 다시 정렬되어 변경 범위가 커질 수 있습니다.
- JaCoCo·Spotless 도입이 어느 백로그 항목(이슈·PR)에 속할지는 아직 정해지지 않았습니다.
