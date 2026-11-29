## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/infrastructure-design/monitoring-design.md > SLIs(정합성 항목) | "운영에서는 필요할 때 관리자가 같은 함수(`check_disputes`)를 부를 수 있다"고 적었지만, 이 단위에는 그 함수를 부르는 경로가 없습니다. 라우터는 세 개(제기, 결정, 목록)뿐이고 명령줄 진입점이나 주기 작업도 없다고 했습니다. 설계 문서를 읽은 사람이 운영 점검 수단이 있다고 오해할 수 있습니다. 데이터 정합성 점검이 시험 시점에만 돈다는 사실이 흐려집니다. | 운영에서 부르는 경로가 없고 시험에서만 쓰며, 운영 점검이 필요하면 후속 작업이라고 한 줄로 고쳐 적으십시오. | New |
| R-02 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u11-settlement-dispute/infrastructure-design/cicd-pipeline.md > 1. 바뀌는 것(`0004_settlement_dispute.py` 행, `test_migrations.py` 행) | 기존 파괴적 문장 검사(`tests/test_migrations.py`)는 `upgrade` 본문에서 대소문자 구분 없이 `drop_table`, `drop_column`, 단어 `DELETE`, `TRUNCATE`를 찾습니다. 0004의 `upgrade`에 `ON DELETE …` 같은 원시 SQL 문자열을 쓰면 검사가 실패합니다. `ondelete="RESTRICT"` 인자는 단어 경계가 없어 통과합니다. 리비전 식별자도 파일 이름만 적혀 있습니다. 실제 코드는 0003이 `revision="0003"`, `down_revision="0002"`를 씁니다. 구현에서 만날 함정이라 한 줄 적어 두면 좋습니다. | 0004 `upgrade`는 외래 키를 `ondelete` 인자나 기본값으로 만들고 원시 SQL의 `DELETE` 단어를 쓰지 않는다고 적으십시오. 리비전 식별자는 `"0004"`, `down_revision`은 `"0003"`이라고 적으십시오. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| `scripts/verify.sh` 단계 2와 `scripts/verify-settlement.sh` 대조(코드 읽기) | PASS | `stage_python`이 `verify-settlement.sh`를 부르고, 이 스크립트가 `ruff check`, `ruff format --check`, `alembic upgrade head`, `pytest --cov=settlement --cov-fail-under=80`을 순서대로 돕니다. 새 시험은 `tests/` 아래 두면 `testpaths`로 수집되어 스크립트를 바꿀 필요가 없습니다. `alembic upgrade head`가 0004를 적용한 뒤 pytest가 돕니다. 문서의 "단계는 바꾸지 않는다"는 맞습니다. |
| `pyproject.toml` 마커·커버리지 설정 | PASS | `perf`와 `allow_inconsistency` 마커가 이미 등록되어 있고 `--strict-markers`에 걸리지 않습니다. 기본 `-m 'not e2e'`라 `perf` 시험도 매 검증에서 돕니다. 커버리지는 명령줄 인자뿐이라 설정 변경이 필요 없습니다. `tests/db/**` 규칙이 하위 폴더 `dispute/`에도 적용되어 린트 예외 추가가 필요 없습니다. |
| `tests/test_migrations.py` | PASS(Minor 1건) | 기대 목록에 0004 파일 이름을 더해야 하는 위치와 `upgrade`에만 적용되는 검사 범위를 문서가 맞게 짚었습니다. downgrade의 `drop_table`은 검사 대상이 아닙니다. 함정은 위 Minor에 적었습니다. |
| `tests/db/test_schema.py`, `migrations/env.py` | PASS | `env.py`와 `test_schema.py`는 모델 모듈을 임포트해 메타데이터에 등록하는 방식이라 U11 모델 임포트 한 줄씩이 맞는 변경입니다. `compare_metadata` 비교에 U11 표가 들어갑니다. 인덱스 이름·열이 모델과 0004에서 같아야 비교가 비어 있습니다. 구현 때 확인할 사항입니다. |
| `tests/db/conftest.py`의 정리 순서 | PASS | `_clear`는 고정 목록으로 `DELETE FROM`을 하고 `TRUNCATE`는 없습니다. `settlement_dispute`는 정산서와 조정을 외래 키로 참조하고 이력 표는 이의를 참조하므로, `dispute_status_history`, `settlement_dispute` 순으로 목록 맨 앞에 두는 것이 맞습니다. 이 목록 밖에서 정산서·조정 표를 지우는 코드는 저장소에 없습니다(grep 확인). NFR 설계 리뷰의 시험 정리 Major와 `__init__.py`·`allow_inconsistency` Minor가 모두 반영되었습니다. |
| 하위 시험 폴더(`tests/db/statement/dispute/`) | PASS | U10 `tests/db/statement/conftest.py`의 픽스처와 자동 점검은 하위 폴더에 상속됩니다. U11 conftest가 `allow_inconsistency` 표시를 따른다고 적혀 있어 위반을 일부러 만드는 시험이 실패하지 않습니다. |
| `startup.py` | PASS | `_configure`에서 `include_router` 두 줄을 더하면 되고, 시작 시 리비전 확인은 `head_revision()`을 쓰므로 0004가 자동으로 head가 됩니다. 새 환경 변수와 설정 클래스가 필요 없다는 문서의 판단이 맞습니다. |
| Spring 쪽 영향(Flyway, `verify.sh` Flyway 기대값, Hibernate 비교) | PASS | 새 표는 정산 격리 스키마(`_stl`)에만 생기고 Flyway 파일은 추가되지 않습니다. `verify.sh`의 기대 이력(`1`, `1.1`, `2`~`7`)과 두 스키마 비교는 그대로 맞습니다. Java 변경이 없어 줄 커버리지 검사는 영향이 없습니다. 변경이 필요하지 않습니다. |
| `settlement-service/README.md` | PASS | API 절에 U10까지 경로가 한 줄씩 적혀 있어 U11 경로 세 개와 오류 코드를 같은 방식으로 더할 수 있습니다. 환경 변수 절은 바꿀 필요가 없습니다. 첫머리 소개 문장에 U11을 더하는 정도는 구현 때 처리할 사항입니다. |
| 격리 값·실행 순서(`github-tracking.md` 대조) | PASS | `VERIFY_DB_NAME=yeogi_verify_u11`, `VERIFY_REDIS_DB=1`(1~15 범위), 기준선 `BASELINE_REDIS_DB=1`은 앞선 단위와 같은 방식입니다. 단위별 검증과 요구사항별 결과 기록, 계약 변경을 Main 문서 PR로 요청한다는 규칙이 지켜집니다. |
| 모니터링과 NFR 설계 관측 설계 대조 | PASS | 로그 결과 값(`submitted`, `rejected`, `approved`, `rejected_decision`, `decision_refused`)과 사유 값이 `observability-design.md`와 같습니다. `traceability.json`의 NFR 16개는 모두 NFR 설계 추적표에 있고, 빠진 NFR1.6·6.26·6.27·6.30은 U10 요구사항으로 NFR 설계에서도 N/A입니다. |

### Summary

U11은 정산 서비스 스크립트와 설정을 바꾸지 않고 새 시험을 `verify-settlement.sh`의 pytest 단계에서 그대로 실행할 수 있고, Spring 쪽(Flyway, 검증 기대값, Hibernate 비교)에는 변경이 필요 없습니다. 데이터 정합성·금전·구현 가능성에 걸리는 문제는 없고 Minor 두 건(운영 점검 경로 오해 소지, 0004 파괴적 문장 검사 함정)만 남습니다.
