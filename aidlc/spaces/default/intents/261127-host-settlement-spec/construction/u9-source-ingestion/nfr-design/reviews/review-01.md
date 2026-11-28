## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-29
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/reliability-design.md > 1. 트랜잭션과 저장점 | 사건 단위 격리가 "IntegrityError, DataError, 그 밖의 모든 Exception"을 MALFORMED(UNEXPECTED_ERROR)로 바꾸고, 되돌리는 예외는 OperationalError뿐입니다. 그런데 DB 연결·권한·스키마 문제는 OperationalError가 아닌 예외로도 나옵니다(권한 부족·열 없음은 ProgrammingError, 닫힌 커서·끊긴 연결은 InterfaceError나 InternalError, SQLAlchemy가 연결 무효화로 표시한 DBAPIError). 이런 오류가 사건 처리 중에 나면 최대 500건이 한 실행에서 전부 MALFORMED로 격리되고 처리 기록까지 남습니다. 그러면 각 사건은 자동으로 다시 시도되지 않고, 같은 예약의 이후 사건은 HELD가 되며, 관리자가 하나씩 재처리해야 합니다. 코드 버그도 같은 결과를 냅니다. 또 UNEXPECTED_ERROR 격리 행과 처리 기록 삽입 자체가 실패하면 어떻게 되는지 적혀 있지 않습니다. | 사건 데이터 때문에 생긴 오류의 종류(IntegrityError, DataError, 값 변환 오류 등)를 명시한 목록만 격리하고, 나머지 DBAPIError와 연결 무효화 오류는 OperationalError처럼 실행 전체를 롤백하도록 분류 기준을 적습니다. 한 실행에서 UNEXPECTED_ERROR가 연달아 일정 건수(설정값)를 넘으면 실행 전체를 롤백하고 ERROR 로그를 남기는 차단 규칙을 넣습니다. 격리 행 삽입이 실패하면 실행 롤백이라고 정합니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/reliability-design.md > 4. 끝단 간 검증 | 늦은 커밋 시나리오가 "Java 쪽이 파일 신호로 Python 첫 실행을 기다립니다"라는 한 문장뿐입니다. 이 시나리오는 아웃박스 낮은 순번 트랜잭션 A를 커밋하지 않은 채 높은 순번 B만 커밋한 상태에서 Python 첫 실행이 돌아야 합니다. 그런데 `scripts/verify.sh`의 `stage_e2e`는 현재 "건너뜀"뿐이고, Java(Gradle 테스트)와 pytest는 별도 프로세스입니다. 누가 누구를 띄우는지, 신호 파일 경로와 방향(Java가 "B 커밋 완료"를 알리고 Python이 "첫 실행 완료"를 알리는 양방향 신호인지), Python이 신호를 기다리는 한도와 Java가 기다리는 한도의 관계, 롤백될 순번을 어떻게 소비하는지, 이 일련의 흐름을 verify.sh가 동시 실행으로 조립하는지가 정해져 있지 않습니다. 구현자가 추측해야 하는 부분이며, 이 단위의 워킹 스켈레톤 승인(NFR7.35)이 여기에 달려 있습니다. | 끝단 간 절차를 단계별로 적습니다. 프로세스를 띄우는 주체, 신호 파일 두 개(이름·경로·방향), 각 대기 한도와 한도 초과 시 동작, 롤백 순번 소비 방법, 정리(`trap`) 순서를 정합니다. 상세 단계는 infrastructure-design으로 미룰 수 있지만 그 사실과 넘기는 항목 목록을 이 문서에 명시합니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/performance-design.md > 4. 반영 지연 / scalability-design.md > 1 | 늦은 커밋을 놓치지 않는다는 보장은 "잠금 행 FOR UPDATE를 먼저 잡고, 그 뒤 첫 일반 SELECT가 스냅샷을 만들며, 빈틈 재조회·범위 읽기·보류 재시도가 모두 그 스냅샷 하나에서 일어난다"는 순서에 달려 있습니다(REPEATABLE READ). 이 설계는 이 순서와 격리 수준 가정을 명시하지 않고 SET SESSION과 db_utc_now 호출 위치도 적지 않았습니다. 확인한 바로는 이 순서면 안전합니다. 스냅샷 안에서 본 빈틈이 다음 실행에서 해소되고, scannedPosition 이후에 커밋된 순번은 다음 실행에서 읽습니다. 하지만 락 대기 뒤 이미 열린 읽기 뷰가 있으면 오래된 스냅샷으로 판단하게 됩니다. | 실행 순서를 못박습니다. 트랜잭션 첫 문장 SET SESSION, 그다음 acquire_lock, 그 뒤에 첫 일반 SELECT입니다. 이 실행 안에서는 격리 수준을 READ COMMITTED로 바꾸지 않는다는 점도 적습니다. 실행 B가 잠금을 기다리는 동안 실행 A가 커밋해도 B가 A의 결과를 보는지 확인하는 통합 테스트를 목록에 넣습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/scalability-design.md > 1. 직렬 실행과 잠금 대기 | `innodb_lock_wait_timeout`을 "끝나면 DEFAULT로 되돌린다"고만 했습니다. 오류·롤백·연결 끊김 경로에서 복원이 어떻게 보장되는지, 복원에 실패하면 풀의 연결을 버리는지가 없습니다. 종료 절차도 "최대 30초 기다린다" 뒤가 비어 있습니다. 중단 신호를 사건 사이에서 확인하는지, 30초 후 스레드가 남아 있으면 엔진을 어떻게 정리하는지, 스레드가 데몬인지가 없습니다. | try/finally로 복원하고, 복원 실패 시 그 연결을 무효화해 풀에서 버립니다. 중단 신호는 사건마다 확인하고, 30초 초과 시 동작(롤백 후 엔진 정리, 데몬 스레드)을 적습니다. | New |
| R-05 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/security-design.md > 3. 기존 스키마 읽기 전용 | 읽기 전용을 모듈의 `text()` 문장 목록 검사와 행 변화 확인으로 지킵니다(DB 계정 권한을 만들지 않는 결정은 타당합니다). 다만 검사 대상이 어떻게 모이는지(f-string으로 스키마 이름을 넣는 문장을 정적으로 어떻게 수집하는지)가 없고, 런타임 방어는 없습니다. | 문장을 한 곳의 상수나 레지스트리로만 만들게 하고 테스트가 그 레지스트리를 읽도록 적습니다. 추가로 SQLAlchemy `before_cursor_execute` 훅으로 기존 스키마 이름이 들어간 문장이 SELECT가 아니면 즉시 예외를 던지는 방어를 권합니다. 계정이나 권한 변경이 필요 없습니다. | New |
| R-06 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u9-source-ingestion/nfr-design/performance-design.md > 1. 수집 한 번의 비용, 2. 대사 비용 | (1) 미해결 빈틈 재조회가 `sequence IN (...)` 하나인데, 롤백으로 생긴 EXPIRED 빈틈은 관리자가 확인하기 전까지 계속 쌓이고 매 실행에서 조회됩니다. 목록 길이 상한이 없습니다. (2) KST 날짜 묶기는 정산 쪽 `occurred_at + 9시간`만 설명하고, 원천 쪽 열(`paid_at`, `canceled_at`, `updated_at`)도 UTC로 저장되므로(기존 서비스 설정 `connectionTimeZone: UTC`) 같은 변환이 필요하다는 점이 없습니다. 원천의 결제 시각과 아웃박스 occurred_at이 같은 순간이 아니면 KST 자정 근처에서 거짓 불일치가 납니다. tech-stack은 `zoneinfo` 변환이라 쓰고 이 문서는 SQL +9시간이라 써서 방법도 갈립니다. | (1) IN 목록을 일정 크기(예: 500)로 나눠 조회하고 상한을 적습니다. (2) 원천 쪽에도 같은 +9시간 변환을 쓴다고 적고, 두 시각의 차이로 자정 경계에서 어긋나는 경우의 처리(허용 오차 또는 테스트)를 정합니다. 변환 방법을 한 가지로 통일합니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| sensors (traceability, required sections, claim sources) | PASS (reported by the brief) | The traceability.json coverage list matches the NFR IDs used in the design documents. I did not run the validators again. |
| Code spot-check: `settlement-service/src/settlement/db.py` | `acquire_lock` is `SELECT ... FOR UPDATE`, UTC session, `db_utc_now` is `utc_timestamp(6)`. | Matches what the design assumes of U8. The outbox `occurred_at` is stored as UTC (`JdbcSettlementEventStore`), so the `+9h` grouping on the settlement side is consistent. |
| `scripts/verify.sh` `stage_e2e` | It currently prints only "끝단 간 검증 단계 건너뜀". | Confirms the finding about the end-to-end procedure. Nothing is implemented yet. |

### Summary

The core ingestion design holds up. Reading the outbox in one REPEATABLE READ snapshot after the lock is safe for late commits, and scannedPosition and gap handling are consistent with that. Two Major gaps remain. The per-event catch-all can hide infrastructure failures as per-event quarantines, and the end-to-end late-commit procedure is underspecified. Neither blocks implementation if the design is amended, so the verdict is READY with two Major findings, which fit within the READY limit.
