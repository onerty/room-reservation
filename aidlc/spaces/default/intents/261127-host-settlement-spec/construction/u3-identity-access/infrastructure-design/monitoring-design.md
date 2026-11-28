# U3 모니터링 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-design/observability-design.md`(NFR6.16, NFR6.17)
>
> 운영 국면(관측성 설정, 경보)은 이번 범위에서 제외됐습니다. 아래는 기존 앱 로그에 남는 신호와, 운영 국면에서 쓸 기준입니다.

## Metrics & KPIs

| Metric | Source | Threshold | Why it matters |
|---|---|---|---|
| 로그인 실패 수(종류별) | `identity.login result=failure` 로그 줄 수 | 운영 국면에서 정함 | 무차별 대입 징후(시도 제한이 없음, 알려진 한계) |
| 로그인 응답 시간 | 로그인 API 테스트 측정값(검증 때) | 1초 목표, 10초 실패 | NFR6.9 |

## Alerts

| Alert | Condition | Severity | Routes to |
|---|---|---|---|
| (운영 국면) 키 적재 실패 | 앱 시작 실패 로그 `IdentityKeyException` | P1 | 운영 국면에서 정함 |

## SLIs / SLOs

| SLI | SLO target | Measurement window |
|---|---|---|
| 해당 없음 | 운영 국면 범위 밖 | - |

## Logs & Tracing

- 로그는 기존 Slf4j/Logback 콘솔 출력입니다. 기준선 키트와 `verify.sh`는 앱 로그를 `build/` 아래 파일로 남깁니다.
- `identity.login`, `identity.key`, `identity.seed` 로그 줄 형식은 observability-design.md를 따릅니다. 비밀번호·토큰·키 내용은 남기지 않습니다.
- 분산 추적은 두지 않습니다(기존 앱에 없음).
