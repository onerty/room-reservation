# U4 성능 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/performance-requirements.md`(NFR8.3, NFR8.4, NFR8.8), `scalability-requirements.md`(NFR7.16), `functional-design/rules.md`(BR5)

## 1. 잠금 대기 한도를 예약 생성 트랜잭션에만 거는 방법 (NFR8.4)

1. 예약 생성 트랜잭션의 첫 문장으로 `SET SESSION innodb_lock_wait_timeout = 3`을 실행합니다.
   - Hibernate `Session.doWork`로 트랜잭션의 JDBC 연결에서 `Statement`를 직접 씁니다.
   - JPA 네이티브 질의를 쓰지 않는 이유는 실행 전 자동 flush가 일어나기 때문입니다.
2. 메서드의 `finally`에서 같은 방식(`doWork`, flush 없음)으로 `SET SESSION innodb_lock_wait_timeout = DEFAULT`를 실행합니다(전역 값으로 복원).
   - 성공, 거부, 잠금 실패 모두 연결이 풀로 돌아가기 전에 복원됩니다.
3. 복원이 실패하면 원래 예외를 바꾸지 않습니다.
   - 복원 예외는 원래 예외의 suppressed로 붙이고, 원래 예외가 없으면 그대로 던집니다.
   - 그 연결은 Hikari `evictConnection`으로 풀에서 뺍니다. 그래서 대기 한도 3초가 남은 연결이 다른 흐름에 재사용되지 않습니다.
4. 세션 변수는 트랜잭션에 묶이지 않습니다. 그래서 롤백 뒤에도 복원 문장이 필요하고, 위 2번이 그 역할을 합니다.

질의별 힌트(`jakarta.persistence.lock.timeout`)는 쓰지 않습니다. MySQL Hibernate 방언이 대기 시간 값을 질의에 붙이지 못하기 때문입니다(BR5.4). 연결 전체 설정(`sessionVariables`)도 쓰지 않습니다. 다른 흐름의 대기 시간까지 바꾸기 때문입니다(NFR8.4).

## 2. 잠금 범위를 좁히는 방법 (NFR7.16)

- 재고 행은 숙박일마다 기본 키(`date`, `room_type_id`) 한 건 조회를 배타 잠금(`PESSIMISTIC_WRITE`)으로 날짜 오름차순으로 차례로 실행합니다. 잠기는 행은 그 숙박일의 행뿐입니다.
  - 목록 조건 질의 하나(`IN … ORDER BY`)를 쓰지 않는 이유가 있습니다. 옵티마이저가 보조 인덱스를 고르면 잠금 순서가 날짜 순서라는 보장이 없습니다. 한 건씩 차례로 잠그면 순서가 코드로 정해집니다.
- 예약 생성 트랜잭션의 격리 수준은 읽기 커밋(READ COMMITTED)입니다.
  - 반복 읽기(기본값)에서는 잠금 조회가 범위 틈(gap)까지 잠가 이웃 날짜를 막을 수 있습니다.
  - 또 첫 일반 조회 시점의 스냅샷이 남아, 앞 예약이 커밋한 객실 배정을 못 볼 수 있습니다. 이 경우 정상 요청이 거짓 거부됩니다.
- 객실 행은 잠금 조회하지 않습니다.
  - `room` 표에는 (객실 유형, 날짜) 인덱스가 없습니다. 그래서 잠금 조회를 하면 같은 객실 유형의 모든 날짜 객실 행이 잠깁니다.
  - 대신 재고 행 잠금이 같은 (객실 유형, 날짜)의 생성자를 차례로 세웁니다. 객실은 일반 조회로 고른 뒤 기본 키 조건부 UPDATE(`status = AVAILABLE AND reservation_id IS NULL`)로 배정합니다(BR5.3). 기본 키 UPDATE는 그 행 하나만 잠급니다.
- 표 구조와 인덱스는 바꾸지 않습니다(entities.md).

## 3. 응답 시간 예산 (NFR8.3)

2박 기준 질의 수는 다음과 같습니다.
- 객실 유형 1건, 사용자 1건
- 재고 잠금 조회 1건, 날짜별 객실 조회 2건
- 조건부 UPDATE 4건, 예약 INSERT 1건, 사건 INSERT 1건
- SET 2건

로컬 MySQL에서 수십 ms 수준이라 1초 목표 안입니다. 측정은 통합 테스트 1회 출력입니다.
