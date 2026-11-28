# 모니터링 설계: U1 u1-schema-migration

> 근거 문서: `construction/u1-schema-migration/nfr-design/security-design.md` (8절 실패 복구), `inception/domain-design/components.md`, `inception/contract-design/contract-summary.md`
>
> U1은 `packaging` 단위라 관측성 설계(observability-design)가 없습니다. 운영 환경이 없으므로 상시 지표나 경보 대신, 마이그레이션 실행 결과를 확인하는 방법만 정합니다.

## Metrics & KPIs

| Metric | Source | Threshold | Why it matters |
|---|---|---|---|
| 마이그레이션 종료 코드 | `yeogi-migration` 프로세스 | 0이 아니면 실패 | 실패하면 앱을 띄우지 않습니다 |
| 적용된 최신 버전 | `flyway_schema_history` (`success = 1`인 최대 `version`) | 저장소의 최신 버전 파일과 같아야 함 | 적용 누락 확인 |
| 실패 기록 수 | `flyway_schema_history`의 `success = 0` 행 | 0 | 일부만 적용된 상태 확인(security-design 8절) |
| 동등성 비교 차이 수 | `scripts/migration/compare-schema.sh` 출력 | 0 | 기준선과 엔티티 스키마의 차이 |

## Alerts

| Alert | Condition | Severity | Routes to |
|---|---|---|---|
| 검증 실패 | `verify.sh` 단계 1 실패 | 차단 | PR 작성자(로컬), GitHub Actions 실패 표시(CI) |

운영 환경이 없으므로 별도 경보 경로를 두지 않습니다.

## SLIs / SLOs

| SLI | SLO target | Measurement window |
|---|---|---|
| 해당 없음 | 운영 환경이 없어 정하지 않습니다 | - |

## Logs & Tracing

- `yeogi-migration`은 Flyway 기본 로그(적용 버전, 소요 시간, 실패 구문)를 표준 출력으로 남깁니다. 접속 정보는 출력하지 않습니다(NFR6.1).
- `verify.sh`는 단계별 시작, 결과, 건너뛴 이유를 한 줄씩 출력합니다. CI에서는 작업 로그로 남습니다.
- 추적(tracing)과 대시보드는 없습니다.
