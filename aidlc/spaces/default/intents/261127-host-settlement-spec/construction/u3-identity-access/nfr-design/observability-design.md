# U3 관측성 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/observability-requirements.md`(NFR6.16, NFR6.17)

| 로그 | 로거 | 수준 | 형식 | 근거 |
|---|---|---|---|---|
| 로그인 성공 | `identity.login` | INFO | `identity.login result=success type=HOST subject=12` | NFR6.16 |
| 로그인 실패 | `identity.login` | INFO | `identity.login result=failure type=ADMIN reason=unknown_or_mismatch` (reason: `unknown_or_mismatch`, `invalid_format`, `too_long`) | NFR6.16 |
| 키 적재 | `identity.key` | INFO | `identity.key loaded kid=dev-1 publicKeys=1` | NFR6.17 |
| 시드 | `identity.seed` | INFO | `identity.seed type=ADMIN created=true` | NFR6.17 |

- 로그 값에 loginId, 비밀번호, 토큰, PEM 내용을 넣지 않습니다(NFR6.7).
- 기존 앱의 로그 설정(Slf4j, Logback 기본)을 따르고, 수집·경보는 운영 국면이 범위 밖이라 두지 않습니다.
