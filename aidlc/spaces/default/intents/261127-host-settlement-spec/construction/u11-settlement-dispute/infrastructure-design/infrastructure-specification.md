# U11 인프라 명세: 정산 이의 제기 (u11-settlement-dispute)

> 근거 문서: `construction/u11-settlement-dispute/nfr-design/`(전체), `construction/u11-settlement-dispute/functional-design/functional-spec.md`(6절), `inception/domain-design/components.md`(SettlementDispute, 외부 의존성), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/verify-settlement.sh`, `settlement-service/tests/db/conftest.py`, `settlement-service/tests/test_migrations.py`

## 1. 저장소

- **정산 서비스 DB**: Alembic `0004_settlement_dispute`가 표 두 개를 만듭니다. downgrade는 역순 삭제입니다.
  - `settlement_dispute`: 외래 키 정산서·조정, 인덱스 `(statement_id, status)`·`(status, submitted_at)`, 상태·결정 필드 조합 CHECK
  - `dispute_status_history`: 외래 키 이의
- **기존 서비스 스키마**(Flyway): 바꾸지 않습니다(V8 없음). `verify.sh`의 Flyway 이력 기대값과 두 스키마 비교는 그대로입니다.

## 2. 환경 변수

- 새 환경 변수는 없습니다. 정산 서비스의 기존 DB·토큰 검증 설정을 그대로 씁니다.
- 비밀값도 없습니다. `.env.sample`과 `settlement-service/README.md`의 환경 변수 절은 바꾸지 않습니다.

## 3. 실행

- 정산 서비스 앱에 라우터 두 개가 늘어납니다(`startup.py`). 주기 작업은 없습니다.
- `settlement-service/README.md`의 API 절에 U11 경로 세 개와 오류 코드를 한 줄씩 더합니다(U10이 이 절을 만든 방식과 같음).

## 4. 보안 구성

- 권한은 기존 토큰 검증(`require_host`·`require_admin`)입니다. CORS·포트 설정은 바뀌지 않습니다.
