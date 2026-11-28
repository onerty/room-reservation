# 기존 기능 기준선 검증 키트

기존 숙박 서비스의 전체 API와 배치 작업을 실제로 실행해 HTTP 응답, DB, Redis 상태를 확인합니다.
구현 단위(U1~U11)가 끝날 때마다 같은 검증을 다시 돌려 회귀 오류를 확인하는 데 씁니다.
결과 해석과 기준선은 [`verification/baseline-existing-features.md`](../../aidlc/spaces/default/intents/261127-host-settlement-spec/verification/baseline-existing-features.md)에 있습니다.

## 전제

- 저장소 루트의 `.env` (값은 출력하지 않음), `compose.yaml`의 MySQL 컨테이너 실행 중
- 앱이 실제로 쓰는 Redis가 `localhost:6379`에 떠 있음 (`RedissonConfig`에 고정된 주소)
- `docker`, `redis-cli`, `jq`, `curl`, JDK 17 이상

## 실행 순서

```bash
bash scripts/baseline/reset.sh          # 격리 스키마 yeogi_baseline 초기화, 이전 테스트 Redis 키 삭제
bash scripts/baseline/start-apps.sh     # boot jar 빌드 후 admin(8082)·customer(8083)·host(8084) 기동
bash scripts/baseline/run-scenarios.sh  # seed.sql 적용 후 API 시나리오 실행
bash scripts/baseline/run-batch.sh      # batch 앱을 한 번 띄워 두 Job 검증
bash scripts/baseline/stop-apps.sh      # 앱 종료
```

결과는 `build/baseline/results.tsv`(항목별 기대·실제·판정)와 앱 로그 `build/baseline/*.log`에 남습니다. `build/`는 git에 올라가지 않습니다.

## 격리와 부작용

- **DB**: 개발 스키마(`yeogi-v2`) 대신 `yeogi_baseline` 스키마를 씁니다. 테이블은 각 앱의 자동 스키마 갱신으로 만들어집니다. `BASELINE_DB` 환경 변수로 이름을 바꿀 수 있고, 개발 스키마 이름이면 실행을 멈춥니다.
- **Redis**: 앱은 `.env`의 `REDIS_HOST/REDIS_PORT`를 쓰지 않고 `localhost:6379` DB 0을 씁니다. 코드를 고치지 않고는 격리할 수 없습니다. 그래서 키트는 테스트용 키(전화번호 `01099990001`, 테스트 중 로그아웃한 토큰)만 만들고, `build/baseline/redis-keys`에 기록한 키만 `reset.sh`에서 지웁니다. 예약 잠금 키(`lock:room:*`)는 요청 중에만 생깁니다.
- **외부 연동**: SMS 발송과 결제 대행사(PG) 연동 코드가 없습니다. 인증번호는 Redis에만 저장되고, 결제는 금액 비교만 합니다. 외부로 나가는 호출은 없습니다.
- **batch**: `P6SPY_DB_URL`과 `SPRING_BATCH_JDBC_INITIALIZE_SCHEMA=always`는 실행할 때만 환경 변수로 넘깁니다. 설정 파일은 바꾸지 않습니다.

## 테스트 데이터

- `seed.sql`: API로 만들 수 없는 데이터만 넣습니다. 호스트 1명(호스트 생성 API 없음), 닉네임 사전 6개, 보조 고객 1명(`user_id` 900).
- 나머지는 API로 만듭니다. 약관 3종과 개정(admin), 회원가입 고객(customer), 숙소·객실 2개(host)를 만듭니다.
- 날짜는 실행일 기준 상대 날짜입니다(+3일 ~ +22일). 숙소 등록은 다음 달 말까지 객실을 만들므로, 월말에 실행해도 범위 안에 들어갑니다.
- 만료 배치 대상은 `run-scenarios.sh`가 예약을 만든 뒤 생성·수정 시각을 20분 앞당겨 준비합니다.

## 판정 기준

각 항목의 "기대"는 기능이 올바를 때의 동작입니다. 현재 동작이 기대와 다르면 FAIL입니다. 구현 단위가 결함을 고치면 해당 항목이 PASS로 바뀌는지 확인하고, 다른 항목이 FAIL로 바뀌지 않았는지 확인합니다.
