# U9 신뢰성 설계: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/nfr-requirements/reliability-requirements.md`(NFR7.31~NFR7.35, NFR3.9, NFR2.1, NFR5.1, NFR8.9), `functional-design/`(BR1~BR9, functional-spec 3·5·6절)

## 1. 트랜잭션과 저장점 (NFR3.9, NFR7.32, NFR7.33)

- 실행 한 번 = 트랜잭션 하나입니다. 순서는 다음과 같습니다.
  1. 잠금 대기 설정
  2. 이름 잠금(`FOR UPDATE`)
  3. 첫 일반 SELECT. REPEATABLE READ의 읽기 스냅샷이 여기서 정해집니다.
  4. 빈틈 재조회, 범위 읽기, 처리, 보류 재시도
  5. 빈틈·위치 갱신
  6. 커밋
  - 잠금을 잡은 뒤에 스냅샷이 정해지므로, 앞 실행이 커밋한 결과를 늘 봅니다. 통합 테스트로 확인합니다: 잠금을 기다린 실행이 앞 실행의 위치·처리 기록을 봐야 합니다.
- 사건마다 `session.begin_nested()` 저장점을 둡니다. 어떤 오류를 그 사건만 격리할지는 명시 목록으로 정합니다.
  - 형식 오류와 규칙상 격리(충돌·보류)는 예외가 아니라 결과값입니다. 저장점을 되돌리지 않고 격리 행을 넣습니다.
  - **사건만 격리하는 오류**는 그 사건의 값 때문에 난 저장 오류입니다. `DataError`(범위·길이 초과)와, 그 사건이 쓰는 행의 `IntegrityError`(유일·검사 제약)가 해당합니다.
    - 저장점까지 되돌리고, 새 저장점 안에서 MALFORMED(UNEXPECTED_ERROR) 행과 처리 기록을 넣습니다.
  - **실행 전체를 롤백하는 오류**는 사건 값과 무관한 오류입니다.
    - DB 쪽: `OperationalError`(연결 끊김·잠금 대기 초과·교착), `ProgrammingError`(권한·열 없음), `InterfaceError`, `InternalError`, 연결이 무효화된 `DBAPIError`
    - 코드 쪽: 그 밖의 모든 예외(코드 결함 포함). 결함 하나 때문에 사건 수백 건을 잘못 격리하지 않습니다. 실행은 ERROR로 실패하고, 고칠 때까지 같은 위치에서 다시 시도합니다.
  - **차단 규칙**: 한 실행에서 UNEXPECTED_ERROR 격리가 5건을 넘으면 실행 전체를 롤백하고 ERROR로 남깁니다(데이터 오류가 아닐 가능성이 큼).
  - **격리 행 삽입 자체가 실패**하면 실행 전체를 롤백합니다.
- 멱등은 유일 제약이 마지막 방어선입니다. 처리 기록 eventId, 원천 거래 paymentId·reservationId, 원천 환불 refundId, 만료 reservationId, backfill_marker reservationId가 대상입니다.

## 2. 빈틈 처리 순서 (NFR7.31)

1. 미해결 빈틈 순번 조회 → 있는 사건 처리 → RESOLVED
2. 새 범위 읽기 → 처리 → scannedPosition 갱신
3. 새 빈틈 기록(PENDING)
4. 대기 초과 PENDING → EXPIRED(DB 시각 비교)
5. 확정 위치 갱신(BR1.3)

빈틈 해결과 확정 위치는 같은 커밋입니다. 그래서 늦게 도착한 사건이 처리됐는데 빈틈은 대기로 남는 식의 상태가 없습니다.

## 3. 보류 재시도 (BR3.4)

- 실행 끝에 OPEN HELD 행을 순번 순서로 다시 처리합니다.
- 관리자 처리와 귀속 지정 뒤에는 그 예약의 HELD만 다시 처리합니다.
- 다시 처리는 같은 처리 함수를 쓰고, 그 사건의 처리 기록 행을 갱신합니다. eventId 멱등 검사(BR2.1)는 HELD 행에 한해 건너뜁니다.

## 4. 끝단 간 검증 (NFR7.35)

`scripts/verify.sh` `stage_e2e`는 "건너뜀" 대신 다음을 실행합니다. 프로세스 순서, 신호 파일 경로와 방향, 양쪽 대기 한도, 롤백 순번을 만드는 방법, 정리 순서는 Infrastructure Design의 `cicd-pipeline.md`에서 정합니다. 이 단계의 넘기는 항목입니다.
- 생산(Java, 실제 Spring 트랜잭션): 예약 API, `PaymentCompleted` 기록, 늦은 커밋 쌍, 롤백되는 기록 하나
- 수집과 검증(pytest, `tests/e2e/`, 5건 이상)
  - 원천 거래 1건(사건 값, 수수료율 고정)과 상태 이력 1건을 확인합니다.
  - 늦은 커밋은 PENDING이었다가 RESOLVED가 됩니다.
  - 롤백 순번은 빈틈으로 남고 사건이 없습니다.
  - 같은 실행을 다시 해도 변화가 없습니다.
  - 확정 위치를 확인합니다.
- 늦은 커밋은 Java 쪽이 파일 신호로 Python 첫 실행을 기다립니다. 대기는 최대 30초이고, 넘으면 실패합니다.

## 5. 정수 금액과 삭제 금지 (NFR2.1, NFR5.1)

- 금액은 파이썬 `int`이고, 합계는 SQL `SUM`(정수 열)입니다. 실수형 변환은 없습니다.
- 삭제 금지: 코드에 `delete`·`DELETE` 문이 없습니다. 테스트가 패키지 소스를 검색합니다. 마이그레이션에는 `drop`이 없습니다(downgrade 함수는 Alembic 관례상 표 삭제를 두되, 검증 경로에서는 실행하지 않음. U8과 같음).
