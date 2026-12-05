# 작업 방식 인터뷰 (Practices Discovery)

## Sources

- [desc] Initial description: "docs/reservation-cancellation-spec.md 기반으로 기존 숙박 예약 시스템의 예약 취소 기능을 개선하고싶어"
- [scope] Workflow-selected scope: `feature`.
- 작업 방식 초안 `team-practices.md`, 근거 `evidence.md` (같은 폴더) — git 이력, CI·저장소 설정, 기존 코드 분석, 지난 AI-DLC 시도 브랜치의 기록을 살펴본 결과
- 각 질문의 "추천"은 근거에 가장 가까운 선택지일 뿐이며, 결정은 직접 하시면 됩니다. 여기서 정한 내용은 승인 시 팀 규칙(`team.md`)으로 옮겨져 이후 모든 작업에 적용됩니다.

## Q1. [개발 담당] 이번 작업이 최종적으로 모이는 브랜치(통합 브랜치)는 어디인가요?

현재 브랜치 `feature-try-ai-dlc-v2`는 `dev` 끝에서 갈라져 나왔고, fork의 `main`에는 실제 코드가 없습니다(초기 커밋과 CI 파일 되돌림뿐). 이 값이 정해지지 않으면 구현 단계 작업 공간이 빈 `main`에서 시작될 수 있습니다.

A. `feature-try-ai-dlc-v2` (현재 브랜치) — 추천. 지난 시도와 같은 구조이고, 지금까지의 기록 커밋도 여기에 쌓여 있음
B. `dev`
C. `main`
X. Other (please specify)

[Answer]: A

## Q2. [개발 담당] 백로그 항목(기능) 작업은 어떤 브랜치·PR 흐름으로 진행하나요?

범위 정의에서 "백로그 항목 하나 = 이슈 하나 = PR 하나"로 정했습니다.

A. 이슈마다 통합 브랜치에서 `feature-<이슈번호>/<이름>` 브랜치를 만들고, 통합 브랜치 대상 PR을 직접 검토·병합 — 추천 (지난 시도와 같음)
B. AI-DLC가 만드는 구현 작업 공간 브랜치를 그대로 쓰고, PR 없이 통합 브랜치에 병합
C. 통합 브랜치에 바로 커밋 (브랜치·PR 없음)
X. Other (please specify)

[Answer]: A

## Q3. [개발 담당] PR은 어떤 방식으로 병합하나요?

upstream 시절과 지난 시도 모두 병합 커밋("Merge pull request …")을 썼고, squash 흔적은 없습니다.

A. 병합 커밋(merge commit) — 추천
B. squash 병합 (PR 하나 = 커밋 하나)
X. Other (please specify)

[Answer]: A

## Q4. [개발 담당] 지난 시도에서 정한 AI 금지 사항을 이번에도 강제 규칙으로 둘까요?

지난 시도(2026-11-28)에 직접 정하신 규칙입니다: `main`·`dev`·upstream에 직접 push·병합하지 않음, AI는 PR을 병합하지 않음, 앞 PR이 병합되기 전에는 다음 항목을 시작하지 않음. 강제 규칙으로 두면 이후 모든 단계가 이를 반드시 지킵니다.

A. 모두 유지해 강제 규칙으로 기록 — 추천
B. 일부만 유지 (어느 것인지 적어 주세요)
C. 유지하지 않음
X. Other (please specify)

[Answer]: A

## Q5. [개발 담당] AI-DLC 기록(단계 산출물·상태·감사 로그) 커밋은 어디에 하나요?

A. 지금처럼 통합 브랜치에 단계마다 바로 커밋하고 push는 하지 않음 — 추천 (이번 작업의 현재 방식)
B. 지난 시도처럼 `docs-<이슈번호>/<이름>` 브랜치의 문서 PR로 분리
X. Other (please specify)

[Answer]: A

## Q6. [개발 담당] 커밋 메시지 규칙은 무엇인가요?

A. Conventional 접두어(+선택적 범위) + 한국어 제목 (예: `fix(customer): …`), 이슈 번호는 PR 본문(`Closes #n`)에만 — 추천 (fork 이후 방식)
B. upstream 방식 `#<이슈번호> feat: …`
X. Other (please specify)

[Answer]: A

## Q7. [개발 담당] 얇은 끝단 간 묶음을 먼저 만들까요? 워킹 스켈레톤은 전체 흐름을 처음부터 끝까지 관통하는 최소 버전으로, 실제 기능을 채우기 전에 각 부분이 연결되는지 먼저 증명하려고 만듭니다.

범위 정의에서 "결제 완료 예약의 고객 셀프 취소"를 최소 동작 묶음으로 먼저 완성하기로 했습니다.

A. 예 — 첫 단위를 그 최소 동작 묶음(동시 요청 포함 불일치 0건 검증까지)으로 잡고, 로컬 검증 명령으로 끝단 간 동작을 확인한 뒤 직접 승인 — 추천
B. 아니요 — 이 절차 없이 단위를 순서대로 진행 (지난 시도의 선택)
X. Other (please specify)

[Answer]: A

## Q8. [개발 담당] 포매터·린터를 들일까요?

현재 포매터·린터 설정 파일이 하나도 없습니다.

A. 들이지 않고 기존 코드 관례(패키지 구조, record DTO, `BaseResponse`, `YeogiException`/`ErrorType`, Lombok, 짧은 한국어 주석)를 따름 — 추천
B. 이번에 Spotless(google-java-format 등)나 `.editorconfig` 도입
X. Other (please specify)

[Answer]: B

## Q9. [품질 담당] 테스트는 언제 쓰나요?

지금까지의 이력에서는 테스트가 기능 커밋 뒤에 따로 들어왔고, 테스트를 먼저 쓴 흔적은 없습니다.

A. 계층을 구현한 뒤 그 계층의 테스트를 쓰고 실행 (test-after) — 추천
B. 실패하는 테스트를 먼저 쓰고 구현 (TDD)
C. 취소 시나리오(Given/When/Then)를 먼저 테스트로 쓰고, 하위 단위 테스트는 구현 뒤에 (혼합)
X. Other (please specify)

[Answer]: A

## Q10. [품질 담당] 커버리지 기준은 어떻게 할까요?

이 워크플로 범위(`feature`)의 기본값은 "80% 라인 커버리지 하한"입니다. 현재 측정 도구(JaCoCo 등)가 없고, 테스트 범위는 "변경 지점 한정"으로 정했습니다. 여기서 정한 기준은 빌드·테스트 단계에서 낮출 수 없습니다.

A. JaCoCo를 들여, 변경한 모듈의 새·변경 코드에 80% 하한 적용
B. JaCoCo를 들이되 수치 하한 없이 보고만 하고, 취소 시나리오·동시성·정합성 테스트 목록을 모두 통과하는 것을 기준으로 — 추천
C. 커버리지 측정 없이 시나리오 충족만
X. Other (please specify)

[Answer]: B

## Q11. [품질 담당] "병합 전 자동 검사(CI) 통과" 조건을 어떻게 채울까요?

현재 CI는 `main`·`dev` 대상 PR에서만 돌고, Redis가 없고 존재하지 않는 compose 파일을 참조해 실패할 구조입니다. 실행 환경은 "로컬에서만"으로 정했습니다.

A. 정해진 로컬 검증 명령(전체 테스트) 통과를 병합 조건으로 삼고, 결과를 PR 본문에 붙임 — 추천
B. CI 워크플로를 고쳐 통합 브랜치 대상 PR에서도 돌게 함 (CI 수정을 이번 범위에 추가)
X. Other (please specify)

[Answer]: A

## Q12. [품질 담당] DB·Redis가 필요한 테스트는 어떻게 실행하나요?

A. 지금처럼 `compose.yaml`로 띄운 로컬 MySQL·Redis에 붙여 실행 — 추천 (새 의존성 없음)
B. Testcontainers를 도입해 테스트가 스스로 컨테이너를 띄움
X. Other (please specify)

[Answer]: A

## Q13. [운영 담당] 배포와 "완료"의 기준은 무엇인가요?

CD(자동 배포)는 없고, 배포 시도 브랜치는 병합되지 않았습니다.

A. 배포 없음 — 통합 브랜치에 PR이 병합되고 로컬 검증이 통과하면 완료. 운영 단계 산출물은 로컬 실행·되돌리기 절차 수준으로 축소 — 추천
B. 로컬 Docker 이미지 빌드·실행까지 완료 조건에 포함
X. Other (please specify)

[Answer]: A

## Q14. [운영 담당] 데이터베이스 스키마 변경은 어떻게 다룰까요?

현재는 애플리케이션이 시작할 때 스키마를 자동 갱신(`ddl-auto: update`)하고, 마이그레이션 도구가 없습니다.

A. 지금처럼 자동 갱신에 맡기고, 되돌리기 절차에 수동 스키마 정리를 적음 — 추천 (기존 구조 유지)
B. Flyway 등 마이그레이션 도구 도입 (지난 시도에서 도입한 전례 있음)
X. Other (please specify)

[Answer]: A

## Q15. [개발 담당] 포매터는 무엇을, 어디까지 적용할까요?

Q8에서 포매터·린터를 이번에 들이기로 하셨습니다. 도구 종류와 적용 범위를 정해야 합니다. 특히 기존 코드 전체를 한 번에 정렬하면 거의 모든 파일이 바뀌어, 기능 변경과 섞인 큰 변경이 생기고 "기존 구조 유지·회귀 방지" 제약과 부딪힐 수 있습니다.

A. Spotless(google-java-format) + `.editorconfig`, 이번 작업에서 새로 만들거나 고친 파일에만 적용 (기존 코드는 손대지 않음)
B. Spotless(google-java-format) + `.editorconfig`, 기능 작업 전에 기존 코드 전체를 정렬하는 별도 PR을 먼저 진행
C. `.editorconfig`만 도입 (들여쓰기·줄 끝 등 기본 규칙만, 코드 정렬 도구는 쓰지 않음)
X. Other (please specify)

[Answer]: A

## Consolidated Summary Confirmation

- 통합 브랜치 (Q1): `feature-try-ai-dlc-v2`
- 브랜치·PR 흐름 (Q2): 이슈마다 통합 브랜치에서 `feature-<이슈번호>/<이름>` 브랜치를 만들고, 통합 브랜치 대상 PR을 직접 검토·병합
- 병합 방식 (Q3): 병합 커밋(merge commit)
- 강제 규칙 (Q4): `main`·`dev`·upstream에 직접 push·병합하지 않음, AI는 PR을 병합하지 않음, 앞 PR이 병합되기 전에는 다음 항목을 시작하지 않음 — 모두 강제 규칙으로 기록
- AI-DLC 기록 커밋 (Q5): 통합 브랜치에 단계마다 바로 커밋, push 없음
- 커밋 메시지 (Q6): Conventional 접두어(+선택적 범위) + 한국어 제목, 이슈 번호는 PR 본문(`Closes #n`)에만
- 워킹 스켈레톤 (Q7): 예 — 첫 단위를 결제 완료 예약의 고객 셀프 취소(동시 요청 포함 불일치 0건 검증까지)로 잡고, 로컬 검증 명령으로 끝단 간 동작을 확인한 뒤 직접 승인
- 포매터·린터 (Q8, Q15): Spotless(google-java-format) + `.editorconfig` 도입, 이번 작업에서 새로 만들거나 고친 파일에만 적용 (기존 코드는 손대지 않음)
- 테스트 시점 (Q9): test-after — 계층을 구현한 뒤 그 계층의 테스트를 쓰고 실행
- 커버리지 (Q10): JaCoCo를 들이되 수치 하한 없이 보고만, 취소 시나리오·동시성·정합성 테스트 목록을 모두 통과하는 것이 기준
- 병합 전 검사 (Q11): 정해진 로컬 검증 명령(전체 테스트) 통과를 병합 조건으로 삼고 결과를 PR 본문에 붙임
- DB·Redis 테스트 (Q12): `compose.yaml`로 띄운 로컬 MySQL·Redis에 붙여 실행
- 배포·완료 기준 (Q13): 배포 없음 — 통합 브랜치에 PR이 병합되고 로컬 검증이 통과하면 완료. 운영 단계 산출물은 로컬 실행·되돌리기 절차 수준으로 축소
- 스키마 변경 (Q14): `ddl-auto: update` 자동 갱신 유지, 되돌리기 절차에 수동 스키마 정리를 적음
- 구현 단계 브랜치·PR (Q16): AI가 항목마다 `feature-<이슈번호>/<이름>` 브랜치에서 작업·커밋하고, 그 브랜치를 push한 뒤 통합 브랜치 대상 PR 생성까지 함. 검토·병합은 사람이 함 (AI-DLC 기본 방식인 작업 브랜치 바로 병합은 쓰지 않음)

Does this all look correct before I generate the artifact?

- Looks correct
- Request changes

[Answer]: Looks correct

## Requested Changes Feedback

승인 단계에서 수정 요청: "구현 단계 브랜치 충돌 지금 정하기" — AI-DLC 구현 단계의 작업 브랜치(`bolt-<id>_<이름>`, PR 없이 바로 병합)와 팀 규칙(`feature-<이슈번호>/<이름>` 브랜치, 사람이 PR 병합, AI는 PR 병합 금지)을 잇는 방식을 지금 정함.

[Answer]: 구현 단계 브랜치 충돌 지금 정하기

## Q16. [개발 담당] 구현 단계의 작업 브랜치와 PR 흐름을 어떻게 잇나요?

AI-DLC는 구현 단계에서 단위마다 `bolt-<id>_<이름>` 작업 브랜치를 만들고 끝나면 PR 없이 통합 브랜치에 바로 병합하는 것이 기본입니다. 이는 팀 규칙(Q2, Q4)과 부딪힙니다.

A. AI가 항목마다 `feature-<이슈번호>/<이름>` 브랜치에서 작업·커밋하고, 브랜치 push와 통합 브랜치 대상 PR 생성까지 함. 검토·병합은 사람이 함
B. AI는 `feature-<이슈번호>/<이름>` 브랜치에 커밋까지만 하고, push·PR 생성·병합은 모두 사람이 함
C. AI-DLC 작업 브랜치는 그대로 두고, 단위가 끝나면 사람이 그 내용을 feature 브랜치로 옮겨 PR을 엶 (AI는 통합 브랜치에 병합하지 않음)
X. Other (please specify)

[Answer]: A
