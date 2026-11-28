# 모니터링 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-design/observability-design.md`(1~3절), `construction/u8-commission-policy/nfr-design/reliability-design.md`(4절), `construction/u8-commission-policy/nfr-design/logical-components.md`(2절 실패 영역), `construction/u8-commission-policy/nfr-design/security-design.md`, `construction/u8-commission-policy/nfr-design/performance-design.md`, `construction/u8-commission-policy/nfr-design/scalability-design.md`, `inception/domain-design/components.md`, `inception/contract-design/contract-summary.md`, `construction/u8-commission-policy/functional-design/functional-spec.md`
>
> 모니터링 도구와 알림은 운영 국면 범위 밖입니다. 로컬과 검증에서 쓰는 최소 장치만 정합니다.

## Metrics & KPIs

| Metric | Source | Threshold | Why it matters |
|---|---|---|---|
| `/health` 상태 | `GET /health` | 503이면 이상 | DB 연결 실패를 바로 확인(NFR3.8) |
| 수수료율 버전 등록 건수 | `commission_rate.registered` 로그 줄 수 | 기준 없음(확인용) | 정책 변경 추적(NFR5.3) |
| 인증 거부 건수 | `auth.rejected` 로그 줄 수와 reason | 기준 없음(확인용) | 키 교체 실수나 잘못된 토큰 확인(NFR6.8) |
| 유효 수수료율 조회 시간 | pytest 성능 측정 출력 | 1,000회 2초 목표, 20초 초과 시 실패 | performance-design 3절 |

## Alerts

| Alert | Condition | Severity | Routes to |
|---|---|---|---|
| 해당 없음 | 알림 도구 없음 | - | 운영 국면에서 정함 |

## SLIs / SLOs

| SLI | SLO target | Measurement window |
|---|---|---|
| 해당 없음 | 배포 환경이 없어 목표를 두지 않음(reliability-requirements 해당 없음) | - |

## Logs & Tracing

- 로그는 표준 출력으로 내보냅니다. 로컬은 터미널, 검증은 pytest가 붙잡은 로그로 확인합니다. 로그 수집 도구는 두지 않습니다.
- 형식과 사건 목록은 observability-design 1·2절을 따릅니다. 웹 서버 접근 로그는 메서드, 경로, 상태 코드만 남깁니다.
- 분산 추적은 두지 않습니다. 요청 ID(`X-Request-ID`, 서비스가 생성)로 응답과 로그를 연결합니다.
- 대시보드는 두지 않습니다.
