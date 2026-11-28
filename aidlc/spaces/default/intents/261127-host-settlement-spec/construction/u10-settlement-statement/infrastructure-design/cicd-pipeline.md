# U10 CI/CD 구성: 정산서 (u10-settlement-statement)

> 근거 문서: `construction/u10-settlement-statement/nfr-design/`(전체), `construction/u10-settlement-statement/nfr-requirements/`, `construction/u10-settlement-statement/functional-design/functional-spec.md`(2절 API, 3절 흐름), `inception/domain-design/components.md`(외부 의존성), U8·U9 구성(`settlement-service/`, `scripts/verify.sh`, `scripts/verify-settlement.sh`)

## 1. 검증 스크립트

- `scripts/verify.sh`의 단계는 바꾸지 않습니다. U10 시험은 단계 2(`stage_python` → `scripts/verify-settlement.sh`)에서 함께 실행됩니다.
  - pytest 전체(`db` 포함), 커버리지 80% 하한(NFR8.11), 린트·형식 검사
- 격리 값(이번 단위, Main 배정 2026-11-29): `VERIFY_DB_NAME=yeogi_verify_u10`, `BASELINE_PORT_OFFSET=10`, `BASELINE_REDIS_DB=1`, `VERIFY_REDIS_DB=1`
  - `VERIFY_REDIS_DB`는 #51(PR #77)이 `verify.sh`에 더한 값입니다. PR 전에 최신 통합 브랜치를 병합한 뒤에 쓰고, 병합 전이면 `SPRING_DATA_REDIS_DATABASE=1`을 씁니다. 둘 다 주면 같은 값이어야 합니다.
  - project.md의 Feature Redis DB 0보다 Main의 이번 배정(1)을 따릅니다. U10 코드는 Redis를 쓰지 않으므로 기준선 키트만 영향을 받습니다.
- 단계 3(끝단 간, U9)은 그대로 실행되고 U10은 손대지 않습니다.

## 1.1 시험 분류 (단계 2에서 실행, 요구사항별 결과는 code-summary에 기록)

| 분류 | 확인 내용 | 요구사항 |
|---|---|---|
| 계산 단위 시험(DB 없음) | FR15 예시, 경계값, 부호 → 상태, KST 월·지급 예정일, 소스에 float·Decimal 없음 | NFR2.2, BR2, BR3.5 |
| 설정 시험(DB 없음) | 환경 변수 엄격 해석: 불리언 아닌 값, 정수 아닌 주기, 범위 밖(59, 3601), 시간대 없는 운영 시작 시각 → 설정 오류 | infrastructure-specification 2 |
| 권한 시험 | 라우터의 관리자 경로 전부 × (토큰 없음 401, HOST·CUSTOMER 403), 호스트 경로 × (ADMIN·CUSTOMER 403, hostId 없음 401), 다른 호스트·초안 404, 목록 분리, FR11.3 소유 변경 | NFR6.26, NFR6.27 |
| 입력 검증 시험 | 모르는 필드, If-Match 없음·형식 오류, 대상 월 형식, 공백만 사유, memo 501자, limit 201 → 400 | NFR6.29 |
| 이력·감사 시험 | 확정·지급·조정·생성 이력의 actorType·actorId·changedAt·reason, 주기 작업은 SYSTEM·system | NFR6.28, FR19.3 |
| 동시성 시험 | 같은 version 두 번 확정(하나만 200), 지급 기록과 반영 작업 동시(지급 먼저면 조정은 다음 정산서), 서로 다른 두 연결로 동시 생성(중복 0), 잠금 쥔 동안 생성 API 409 | NFR3.10~NFR3.13 |
| 대사 점검 시험 | 관련 격리 사건·귀속 확인 건이 있으면 사유 없이 409, 사유 있으면 확정·이력, 전역 경고만 있으면 확정, 대사 조회 실패 503, 수집 설정 없음 | NFR7.39 |
| 늦은 반영 시험 | 확정 직후 환불·늦은 거래, 처리 완료 뒤 이월, 이월 대기 중 연속 부분 환불, 생성 전 달은 건드리지 않음 | NFR7.40, NFR4.3 |
| 실패 격리 시험 | 정산서 하나 실패 주입 → 나머지 계속, RUNNING 달 재시도 | NFR7.41 |
| 정합성 시험 | 모든 시나리오 끝 점검 결과 비어 있음, 일부러 어긋난 값·중복을 점검이 잡음 | NFR4.1~NFR4.3 |
| 로그 시험 | 생성·반영·기한 초과·실패 줄의 필드, 금액·본문 없음 | NFR6.30, NFR7.42~NFR7.44 |
| 주기 작업 시험 | 작업 함수를 직접 부름(주기 최소 60초라 기다리지 않음), 꺼짐이면 실행 안 함, 겹침 건너뜀, 종료 대기 | NFR3.10, BR5.5 |

## 2. 성능 시험 (NFR1.4~NFR1.7)

- 표시 `perf`, 출력은 `[perf]` 줄(U8 방식)입니다. 실패 상한은 NFR 값입니다.
- NFR1.4(10만 건)는 데이터 준비와 실행에 몇 분이 걸릴 수 있어, 기본 실행에서는 축소판으로 돌립니다.
  - 축소판: 호스트 100명, 원천 거래 1만 건, 실패 상한 1분(목표의 비례값)
  - 전체 규모: `SETTLEMENT_PERF_FULL=1`이면 호스트 1,000명, 10만 건, 실패 상한 10분
- 축소판의 `[perf]` 줄에는 `scale=reduced`를 붙이고, 축소판 통과만으로 NFR1.4·NFR1.5를 충족했다고 기록하지 않습니다.
- **전체 규모 실행은 U10 완료 조건**입니다. 단위 확인 전에 한 번 실행하고, 결과가 없으면 PR을 열지 않습니다.
  - 명령: `SETTLEMENT_PERF_FULL=1 VERIFY_DB_NAME=yeogi_verify_u10 bash scripts/verify-settlement.sh`(격리 스키마 `yeogi_verify_u10_stl`, 끝나면 지움). 시험 선택은 `-k "perf and generation"` 대신 전체 실행입니다.
  - 기록: code-summary "성능 측정" 절에 `[perf] scale=full` 줄(생성 시간, 재생성 시간, version 불변)과 실행 시각·커밋을 남깁니다.
- 축소판은 매 검증에서 실행됩니다. NFR1.6·NFR1.7은 축소 없이 매 검증에서 실행합니다(미반영 환불 1,000건, 상세 항목 1,000건, 목록 1,000건).

## 3. 시험 데이터와 정리

- 시험은 U9 시험 픽스처의 정산 격리 스키마(`${VERIFY_DB_NAME}_stl`)를 씁니다. 원천 거래·원천 환불·격리 사건·귀속 확인은 시험이 정산 스키마에 직접 넣습니다. U5·U6 이전이라 실제 사건 대신 쓰는 시험용 데이터입니다(bolt-plan B6).
- 시험마다 표를 비웁니다(`tests/db/conftest.py` `_clear`). 순서는 U10 표 → U9 표 → 수수료율 버전입니다. U10 표가 U9 원천 거래·원천 환불과 수수료율 버전을 참조하기 때문입니다.
  - U10 표 안의 순서: 반영 기록 → 이월 대기 조정 → 조정 → 지급 기록 → 상태 이력 → 항목 → 정산서 → 생성 실행
  - `settlement_lock`의 `statement_jobs` 행은 지우지 않습니다. 시험 정리는 잠금 행을 남깁니다.
- 개발 스키마는 쓰지 않습니다.
- 0003의 downgrade는 0002와 같은 방식입니다. 위 순서의 반대로 표를 지우고 `statement_jobs` 잠금 행을 지웁니다(마이그레이션 시험에서만 실행).

## 4. 기준선과 배포

- 기준선 키트(reset → start-apps → run-scenarios → run-batch → stop-apps)와 `compare.sh`로 회귀 0건을 확인합니다(NFR8.10).
- 배포 변경은 없습니다. `.github/workflows/main.yml`은 바꾸지 않습니다.
