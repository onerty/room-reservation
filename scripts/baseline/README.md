# 기존 기능 기준선 검증 키트

기존 숙박 서비스의 전체 API와 배치 작업을 실제로 실행해 HTTP 응답, DB, Redis 상태를 확인합니다.
구현 단위(U1~U11)가 끝날 때마다 같은 검증을 다시 돌려 회귀 오류를 확인하는 데 씁니다.
결과 해석과 기준선은 [`verification/baseline-existing-features.md`](../../aidlc/spaces/default/intents/261127-host-settlement-spec/verification/baseline-existing-features.md)에 있습니다.

## 전제

- 저장소 루트의 `.env` (값은 출력하지 않음, git worktree에 없으면 메인 체크아웃의 `.env`를 씀), `compose.yaml`의 MySQL 컨테이너 실행 중
- `.env`의 `REDIS_HOST`/`REDIS_PORT`가 가리키는 Redis(`compose.yaml`의 Redis 컨테이너) 실행 중
- `docker`, `redis-cli`, `jq`, `curl`, `lsof`, JDK 17 이상

## 실행 순서

```bash
bash scripts/baseline/reset.sh          # 격리 스키마 초기화, 이전 실행의 테스트 Redis 키 삭제
bash scripts/baseline/start-apps.sh     # boot jar 빌드, Flyway 적용, admin(8082)·customer(8083)·host(8084) 기동
bash scripts/baseline/run-scenarios.sh  # seed.sql 적용 후 API 시나리오 실행
bash scripts/baseline/run-batch.sh      # batch 앱을 한 번 띄워 두 Job이 모두 끝난 뒤 검증
bash scripts/baseline/stop-apps.sh      # 앱 종료
bash scripts/baseline/compare.sh        # 직전 결과와 비교: FAIL→PASS(개선), PASS→FAIL(회귀) 출력
```

결과는 `build/baseline/results.tsv`(항목별 기대·실제·판정)와 앱 로그 `build/baseline/*.log`에 남습니다. `run-scenarios.sh`는 실행 전에 직전 결과를 `results.prev.tsv`로 옮깁니다. `build/`는 git에 올라가지 않습니다.

`compare.sh [이전 결과] [현재 결과]`로 다른 브랜치의 `results.tsv`와 비교할 수 있습니다. 회귀가 있으면 종료 코드 1을 돌려줍니다.

## 여러 브랜치 동시 검증

브랜치마다 git worktree를 만들어 각 worktree에서 키트를 실행합니다. 결과 디렉터리(`build/baseline/`)는 worktree마다 따로 생깁니다.

| 자원 | 분리 방법 | 기본값 |
|---|---|---|
| DB 스키마 | `BASELINE_DB` | `yeogi_baseline_<브랜치 이름의 첫 / 앞부분>` (예: `bugfix-13/x` → `yeogi_baseline_bugfix_13`) |
| 앱 포트 | `BASELINE_PORT_OFFSET` (네 앱 포트에 함께 더함, `SERVER_PORT`로 전달) | `0` (8082~8085) |
| 테스트 전화번호·이메일 | 실행마다 자동 생성 (`0109XXXXXXX`, `blXXXXXXX-n@baseline.test`, `build/baseline/run-tag`) | - |
| Redis DB 번호 | `BASELINE_REDIS_DB` (앱에 `SPRING_DATA_REDIS_DATABASE`로 전달) | 스키마 이름에서 정한 1~15 (개발용 DB 0은 쓰지 않음) |
| 결과 디렉터리 | `BASELINE_OUT` (같은 worktree에서 두 실행을 함께 돌릴 때만) | `build/baseline` |

```bash
# 예: 두 번째 worktree에서 포트를 100 옮겨 실행
export BASELINE_PORT_OFFSET=100
bash scripts/baseline/reset.sh && bash scripts/baseline/start-apps.sh && ...
```

- `start-apps.sh`는 쓸 포트를 이미 다른 프로세스가 쓰고 있으면 멈춥니다.
- 테스트 키와 예약 잠금 키(`lock:room:<객실 id>`)는 실행마다 다른 Redis DB에 저장되므로 서로 겹치지 않습니다(#14). 두 브랜치가 같은 DB 번호를 받으면(`start-apps.sh`가 번호를 출력) 한쪽에 `BASELINE_REDIS_DB`를 직접 지정합니다.

## 격리와 부작용

- **DB**: 개발 스키마(`yeogi-v2`) 대신 브랜치별 격리 스키마(`yeogi_baseline_<브랜치 요약>`)를 씁니다. Flyway가 테이블을 만들고 각 앱은 기동 시 스키마를 검증합니다. `BASELINE_DB` 환경 변수로 이름을 바꿀 수 있고(영문·숫자·`_`만), 개발 스키마 이름이면 실행을 멈춥니다.
- **Redis**: 앱(customer)은 `.env`의 `REDIS_HOST`/`REDIS_PORT`와 `BASELINE_REDIS_DB` 번호의 DB를 씁니다. 키트는 테스트용 키(실행마다 다른 전화번호, 테스트 중 로그아웃한 토큰)만 만들고, `build/baseline/redis-keys`에 기록한 키만 `reset.sh`에서 지웁니다. 예약 잠금 키(`lock:room:*`)는 요청 중에만 생깁니다. RD1 항목은 앱이 예전 고정 주소(`localhost:6379` DB 0)가 아니라 지정한 Redis에 쓰는지 확인합니다.
- **외부 연동**: SMS 발송과 결제 대행사(PG) 연동 코드가 없습니다. 인증번호는 Redis에만 저장되고, 결제는 금액 비교만 합니다. 외부로 나가는 호출은 없습니다.
- **batch**: 격리 스키마를 가리키는 `P6SPY_DB_URL`을 넘깁니다. Spring Batch 메타 테이블은 Flyway V2에서 만듭니다. 기동 시 두 Job(`ReservationExpireJob`, `RoomGenerationJob2`)의 실행 순서가 매번 달라서, `run-batch.sh`는 두 Job의 `completed` 로그를 모두 확인한 뒤(또는 기동 실패·앱 종료·120초 초과 시) 앱을 내립니다(#25).

## 테스트 데이터

- `seed.sql`: API로 만들 수 없는 데이터만 넣습니다. 호스트 1명(호스트 생성 API 없음), 닉네임 사전 6개, 보조 고객 1명(`user_id` 900, 비밀번호 `Seed1234!`의 BCrypt 해시). 예약 생성에 토큰이 필요해(#63) 가입 고객과 보조 고객 모두 로그인 API로 토큰을 받아 예약합니다.
- 나머지는 API로 만듭니다. 약관 3종과 개정(admin), 회원가입 고객(customer), 숙소·객실 2개(host)를 만듭니다.
- 날짜는 실행일 기준 상대 날짜입니다(+3일 ~ +22일). 숙소 등록은 다음 달 말까지 객실을 만들므로, 월말에 실행해도 범위 안에 들어갑니다.
- FL1(#83)은 +19일 1박을 따로 씁니다. 객실 2개를 모두 예약해 매진시킨 뒤 결제한 예약을 취소하고, 같은 날짜를 다시 예약해 풀린 객실이 연결되고 재고가 0→1→0으로 바뀌는지 확인합니다.
- 만료 배치 대상은 `run-scenarios.sh`가 예약을 만든 뒤 생성·수정 시각을 20분 앞당겨 준비합니다.

## 판정 기준

각 항목의 "기대"는 기능이 올바를 때의 동작입니다. 현재 동작이 기대와 다르면 FAIL입니다. 구현 단위가 결함을 고치면 해당 항목이 PASS로 바뀌는지 확인하고, 다른 항목이 FAIL로 바뀌지 않았는지 확인합니다.
