# 신뢰성 설계: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/reliability-requirements.md`(NFR3.3~NFR3.6, NFR5.2, NFR8.1), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1, WF3, 5절), `construction/u8-commission-policy/functional-design/rules.md`(BR2.2, BR3.2), `inception/contract-design/contract-summary.md`(4절 시각, 5절 오류·재시도)

## 1. 트랜잭션 경계 (NFR3.3)

- 요청마다 DB 세션 하나를 열고, 처리가 정상으로 끝나면 커밋, 예외가 나면 롤백한 뒤 세션을 닫습니다. 커밋 실패도 500이며 저장은 남지 않습니다.
- 등록의 검증·잠금·저장은 이 한 트랜잭션 안에 있습니다(scalability-design 1절).
- 모듈 인터페이스 `effective_rate_at`은 호출한 쪽(U9)의 세션을 받아 읽기만 합니다. 트랜잭션을 직접 열거나 커밋하지 않으므로, U9는 수수료율 고정과 원천 거래 저장을 자기 트랜잭션 하나로 묶을 수 있습니다.

## 2. 시각 기준 (NFR3.6, BR2.2)

- **세션 시간대**: 연결을 만들 때마다 `time_zone = '+00:00'`을 설정합니다(연결 생성 이벤트). ADR-015의 Python 적용 방법입니다.
- **저장 형식**: DB에는 시간대 없는 UTC 값(마이크로초까지)을 저장하고, 애플리케이션 경계에서 시간대가 있는 UTC 값으로만 주고받는 공통 시각 타입을 둡니다. 시간대 없는 값을 저장하려 하면 바로 오류입니다.
- **등록 시각(now)**: 애플리케이션 시계가 아니라 등록 트랜잭션 안에서 읽은 DB 서버의 UTC 시각을 씁니다. 정산 서비스 프로세스가 여럿이어도, 어느 PC에서 실행해도 기준 시계가 하나입니다. 이 값이 BR2.2 비교 기준이자 createdAt입니다.
- **남는 한계**: 결제 완료 시각(paidAt)은 Spring 앱의 JVM 시계로 정해집니다. DB 서버와 Spring 앱이 같은 호스트(로컬 Docker)라 차이는 작지만 없다고 보장하지 않습니다. 이는 functional-spec 5절의 알려진 한계로 남깁니다.

## 3. 오류 구분과 전파 (NFR3.4)

| 오류 | 종류 | 처리 |
|---|---|---|
| `NoEffectiveRate` | 업무 오류(복구 가능) | `effective_rate_at`이 던집니다. U9가 보류 후 재시도 등으로 처리합니다 |
| `RegistrationConflict(code)` | 업무 오류 | 409로 바뀝니다 |
| DB 연결·질의 오류 | 일시 오류 | 감추지 않고 그대로 올립니다. API에서는 500, U9 수집에서는 다음 주기 재시도(계약 5절) |
| 설정·키·스키마 버전 오류 | 치명 오류 | 시작 시 멈춤(4절) |

- 재시도와 회로 차단기는 U8에 두지 않습니다. API는 관리자가 직접 다시 요청하고, 수집 재시도는 U9의 주기가 맡습니다.

## 4. 시작 시 확인 (NFR3.5)

서비스가 요청을 받기 전에 다음을 차례로 확인하고, 하나라도 실패하면 원인을 출력하고 종료합니다.

1. 필수 환경 변수(`SETTLEMENT_DB_URL`, `SETTLEMENT_JWT_PUBLIC_KEYS_DIR`)
2. 공개 키 적재(security-design 2절)
3. DB 연결(`SELECT 1`, 연결 대기 5초)
4. DB의 Alembic 리비전이 코드의 최신 리비전(head)과 같음

- 마이그레이션은 서비스가 시작하면서 자동으로 적용하지 않습니다. `alembic upgrade head`를 먼저 실행합니다. U1이 기존 스키마에서 "마이그레이션 실행과 앱 기동을 분리"한 방식과 같습니다.

## 5. 연결 풀

- 크기 5, 초과 허용 5, 연결 꺼내기 전 확인(pre-ping) 켬, 1시간 지난 연결 교체. MySQL의 유휴 연결 끊김 뒤 첫 요청이 실패하지 않게 합니다.
- 연결 대기 5초, 질의 대기 시간은 MySQL 기본값을 따릅니다.

## 6. 마이그레이션 보존 (NFR5.2)

- Alembic 리비전 파일에 테이블·컬럼 삭제, `DELETE`, `TRUNCATE`를 넣지 않습니다. `downgrade`는 개발 중 되돌리기용으로만 두고 운영 절차로 쓰지 않습니다.
- 검사: 리비전 파일을 읽어 `drop_table`, `drop_column`, `DELETE`, `TRUNCATE`가 `upgrade` 함수 안에 있으면 실패하는 테스트를 둡니다. U1의 `check-destructive.sh`는 SQL 파일용이라 Python 리비전 파일에는 이 테스트로 대신합니다.

## 7. 기존 검증 유지 (NFR8.1)

- `scripts/verify.sh`의 `stage_spring`은 고치지 않고 `stage_python`만 채웁니다. U8 PR에서 `verify.sh` 전체와 기준선 키트를 실행합니다.
- 기존 Java 코드와 기존 스키마는 바꾸지 않습니다.

## 8. 확인 방법

| 요구사항 | 테스트 |
|---|---|
| NFR3.3 | 저장 직전 DB 오류 주입 → 500, 저장 건수 변화 없음 |
| NFR3.4 | 버전 없음 → `NoEffectiveRate`. 닫힌 연결로 조회 → DB 오류(서로 다른 예외 타입) |
| NFR3.5 | 환경 변수 누락, 키 없음, DB 접속 불가, 리비전 미적용 각각 시작 실패 |
| NFR3.6 | `SELECT @@session.time_zone` = `+00:00`. KST 오프셋으로 보낸 effectiveFrom이 UTC로 저장·조회됨 |
| NFR5.2 | 리비전 파일 검사 테스트 |
| NFR8.1 | `./scripts/verify.sh` 전체, 기준선 키트 회귀 0건 |
