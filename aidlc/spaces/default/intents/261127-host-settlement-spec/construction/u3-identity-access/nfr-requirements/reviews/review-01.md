## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:34:40Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-requirements/security-requirements.md > NFR8.1 | NFR8.1 says only the signing method, sub and lifetime change. But NFR6.5 also adds the typ=REFRESH split, and the old HS512 tokens stop working, so every logged-in customer must log in again at deploy. In the current code `AuthService.refreshToken` and `logout` read the token's sub as an email (`findByUserIdentifier(getUserIdFromToken(...))`). With sub=user_id, refresh breaks unless that lookup changes. Neither the lookup change nor the forced re-login is stated or verified. | Reword NFR8.1 to list every visible change: typ split, forced re-login on deploy, sub changing from email to user_id. Add a verification item that refresh and logout work with the new sub (a refresh token issued at login yields a new access token) and that CA3 stays PASS in the baseline kit. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-requirements/security-requirements.md > NFR6.4 | NFR6.4 says "로그인 실패는 모두 같은 401" without saying it covers host and admin login only. Customer login (`AuthService.login`) still returns different errors for an unknown email (USER_NOT_FOUND) and a wrong password (INVALID_PASSWORD), and does no dummy compare. Under NFR8.1 that behavior is unchanged, so the two NFRs read as contradicting each other. | State in NFR6.4 that it covers host and admin login. Add the customer login's account enumeration (USER_NOT_FOUND vs INVALID_PASSWORD) to the known limits, unchanged under NFR8.1. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-requirements/security-requirements.md > NFR6.1, NFR6.5 (and reliability-requirements.md) | NFR6.5 and the U8 verifier both use exp leeway 0, and `auth.py` accepts iat only up to 30 seconds ahead. Tokens are issued by three apps and checked by the settlement service on other hosts. No requirement covers clock sync between hosts or this iat tolerance, so a skewed issuer clock gives intermittent 401s from the settlement service. | Add a requirement or recorded assumption: issuing and verifying hosts keep clock skew well under 30 seconds. Cite the verifier's iat tolerance of 30 seconds and add a cross-check test case that issues a token with iat inside that window. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-requirements/reliability-requirements.md and security-requirements.md > key rotation | BR3.2 holds the old public key for 7 days after rotation, because the customer app also verifies 7-day refresh tokens. This is the only rule that keeps customer refresh working through a rotation, yet no NFR states or tests it. NFR6.6 and NFR6.13 cover only startup validation. | Add an NFR and a test: with two public keys loaded, a token signed by the old kid still verifies, and a token whose kid has been removed gets 401. State the 7-day overlap as a requirement. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/nfr-requirements/scalability-requirements.md > NFR6.12 | NFR6.12 claims several instances starting at once create one account. Its test only runs the seed twice in a row, which does not exercise the unique-violation path. The seed password minimum of 8 bytes (BR5.2) is also weak for the ADMIN account, which gates every settlement management API, and there is no stated way to change a seeded password later. | Change the test to start two seeders in parallel, or force the unique-violation path. Record that the 8-byte floor and no password-change path are accepted risks for this stage, or raise the floor. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| Fact check: `settlement-service/src/settlement/auth.py` | RS256 only, exp leeway 0, iat tolerance 30 seconds, typ outside CUSTOMER/HOST/ADMIN rejected | NFR6.1 and NFR6.5 match the verifier. The iat tolerance is not mentioned in the NFRs (Minor finding above). |
| Fact check: `yeogi-customer` `JwtTokenProvider`, `AuthService`, `build.gradle` | HS512 with hardcoded key, 1 hour and 7 days, jjwt 0.9.1 and jaxb, sub is the email | Threat table and the tech-stack removal rationale are accurate. The sub change affects refresh and logout (Minor finding above). |
| Fact check: `verification/baseline-existing-features.md` | CA2 and CA4 are FAIL, CA3 and CU* are PASS | NFR8.1's "pre-existing FAIL stays" claim is correct. |
| Fact check: `contract-summary.md` C4 | RS256, claims and exp as quoted, typ enum is CUSTOMER\|HOST\|ADMIN | NFR6.1 matches. REFRESH is outside the enum, so rejection is 401 (bad_typ), consistent with NFR6.1. |
| Fact check: `yeogi-common/build.gradle` | `spring-security-crypto` is `implementation` | The tech-stack claim that host and admin need the dependency added is right. |
| `traceability.json` cross-check | NFR1 to NFR8 each covered or N/A with a reason, and NFR6.1 to NFR6.17 all appear in the artifacts | Coverage is complete with no orphans. |

### Summary

The NFRs are measurable, trace to NFR6 and NFR8 and to C4 and C5, and match the existing customer code, the U8 verifier and the baseline record. I found no Critical or Major issues. The five Minor findings are gaps in verification and in stating the changes (refresh and logout under the new sub, host/admin-only scope of NFR6.4, clock skew, key-rotation overlap, seed concurrency and password floor). They are worth fixing but do not block implementation.
