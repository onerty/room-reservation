## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29T00:00:00Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | yeogi-customer/src/main/java/com/onerty/yeogi/customer/security/JwtAuthenticationFilter.java > `loadUserById(Long.valueOf(verified.get().subject()))` | 검증을 통과한 CUSTOMER 토큰의 sub가 숫자가 아니면 `NumberFormatException`으로 500이 됩니다. 우리 키로 서명한 토큰만 통과하므로 지금 발급기로는 생기지 않지만, 키가 공유되는 U8·다른 앱이 CUSTOMER 토큰을 만들면 닿을 수 있습니다. | 숫자가 아닌 sub는 인증 주체를 두지 않고 지나가게 하거나, 검증기에서 CUSTOMER·REFRESH의 sub 형식을 검사합니다. 막지 않아도 됩니다. | New |
| R-02 | Minor | yeogi-common/src/main/java/com/onerty/yeogi/common/identity/token/TokenVerifier.java > iat 처리 | Python 검증기는 iat가 정수가 아니면 거부하지만(auth.py), Java는 `getIssueTime()`으로 소수 iat도 받습니다. 지금 발급기는 정수 초만 쓰므로 실제 불일치는 없고, "정산 서비스와 같은 기준"이라는 설명보다 약간 느슨합니다. | 같은 기준이 필요하면 iat 원래 값이 정수인지 확인하는 검사를 추가하거나, 차이를 code-summary의 한계에 한 줄 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/code-generation/code-summary.md > 요구사항별 테스트 표, NFR6.10 | NFR6.10(키는 시작 때 한 번만 적재)은 "리뷰로 확인"으로 기록되어 테스트 근거가 없습니다. 코드에서는 `IdentityConfiguration.identityKeys` 빈 한 곳에서만 적재하고, 발급기와 검증기는 메모리 키만 써서 주장은 맞습니다. | 현 상태로 충분합니다. 원하면 적재 호출이 한 번뿐임을 확인하는 짧은 테스트를 더합니다. | New |
| R-04 | Minor | scripts/verify.sh > 기준선 경로의 `post-baseline-entity-tables.txt` 삭제 루프 | 기준선 경로 변경은 타당합니다. 첫 비교(신규 Flyway 대 Hibernate)가 엔티티와 V4의 동등성을 이미 확인하고, 삭제는 격리 스키마에만 적용되며, 두 번째 비교(`--all-tables`)와 Flyway 이력(`4:SQL:1`)이 V4 적용 결과를 확인합니다. 다만 이후 단위가 엔티티 표를 더하면 목록 파일을 직접 고쳐야 하고, 빠뜨리면 "이미 있음" 오류로 바로 드러나므로 조용히 통과하지는 않습니다. | 이후 단위(예: U4 이상)가 새 엔티티 표를 만들 때 이 목록에 추가해야 한다는 점을 다음 단위의 계획에 남깁니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| `build/verify-u3.log` 마지막 부분(`./scripts/verify.sh`) | Python 189 passed, 커버리지 97.18% (기준 80%). 로그 끝에 종료 코드 0 기록 | 제출된 근거로 확인. 전체 스위트는 다시 돌리지 않았습니다. |
| 비밀 유출 점검(`grep "PRIVATE KEY"`, `git check-ignore build`) | 추적·추가 예정 소스에서 PEM 헤더는 테스트 키 생성기(`TestKeys.java`, `SigningKeyLoaderTest`)와 문서·툴 문자열뿐입니다. 키 쌍은 Gradle과 `dev-keys.sh`가 `build/`(gitignore)에 실행 중 생성합니다. 시드 비밀번호는 `IDENTITY_SEED_*` 환경 변수로만 읽고 해시만 저장합니다. | 개인 키와 시드 비밀번호가 코드·설정·커밋에 없습니다. |
| 범위 밖 변경 점검(`git status`, `git diff`) | `.env.sample`, `.gitignore`, 루트 `README.md` 변경 없음. 로그아웃 토큰 `/me`(#18)와 토큰 없는 `/me` 500(#19)을 고치는 변경 없음(필터는 기존 흐름 그대로 검증기만 교체) | 제약을 지켰습니다. |
| 고객 동작 보존(`git diff yeogi-customer`) | 달라진 것은 서명 방식, sub=user_id, 접근 토큰 30분, REFRESH 분리의 네 가지(NFR8.1)와 그에 따른 내부 호출뿐입니다. 응답 DTO와 경로는 그대로이고 로그아웃 블랙리스트 TTL 방식도 유지됩니다. | NFR8.1과 일치합니다. |
| 검증 규칙 대조(`TokenVerifier.java` 대 `settlement/auth.py`) | RS256만, kid 필수, iss, exp 여유 0초, iat 미래 30초, 필수 클레임(jti 포함), sub 1~64, HOST의 hostId 양의 정수, 기대 typ 확인이 같습니다. | 위 iat 정수 여부만 다릅니다(Minor). |

### Summary

토큰·키·로그인·시드 코드는 설계와 정산 서비스 검증기에 일치하고, 비밀 유출과 범위 밖 변경이 없으며, 계획과 다른 점(`DataIntegrityViolationException` 처리와 verify.sh 기준선 경로 변경)도 근거가 타당합니다. 시드는 중복 후 재조회로 "이미 있음"만 정상 처리하고 외래 키 위반은 그대로 실패시킵니다. 막는 문제는 없고 Minor 네 건만 있습니다.
