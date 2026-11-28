# U4 신뢰성 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/reliability-requirements.md`(NFR7.19~NFR7.22, NFR8.5~NFR8.7), `performance-requirements.md`(NFR8.8), `functional-design/`(BR4, BR5, functional-spec 5절)

## 1. 원자성 (NFR7.19, NFR7.20)

- `reserveRoom`은 `@Transactional(isolation = READ_COMMITTED)` 하나입니다. 재고·객실 UPDATE, 예약 INSERT, 사건 INSERT(U2 기록 기능, 같은 연결)가 한 커밋입니다.
- 사건 기록은 예약 저장 뒤, 커밋 전에 합니다. 기록이 실패하면 예외가 전파되어 전체가 롤백됩니다.
- 전이 기능(`ReservationLifecycle`)은 `@Transactional(propagation = MANDATORY)`입니다. 호출한 쪽 트랜잭션에 참여하고, 트랜잭션이 없으면 예외입니다(NFR7.21).

## 2. 잠금 실패와 교착 (NFR8.4, NFR8.8)

- 자동 재시도는 하지 않습니다(BR5.4). 고객 요청은 409로 끝나고, 롤백 뒤 아무것도 남지 않습니다.
- InnoDB는 교착을 감지하면 한쪽 트랜잭션 전체를 롤백합니다. 대기 초과(1205)는 기본 설정에서 그 문장만 되돌립니다. 하지만 예외가 전파되므로 Spring이 트랜잭션 전체를 롤백합니다.
- 세션 대기 설정 복원은 두 경우 모두 `finally`에서 합니다(performance-design 1절).

## 3. 재취소와 경합 (NFR7.22)

- 전이 기능은 먼저 현재 상태를 확인합니다. CANCELED에서 다시 취소하면 거부하고, 재고를 바꾸지 않습니다.
- 만료(U6)와 결제(U5)의 경합은 예약의 기존 `@Version` 낙관적 잠금이 판정합니다(ADR-010). 전이 기능은 예약 엔티티를 변경해 버전을 올립니다.

## 4. 특성 테스트 순서 (NFR8.5, NFR8.6, NFR8.7)

Code Generation 계획의 첫 단계로 다음을 합니다.
1. 코드 변경 없이 특성 테스트를 작성하고 통과시킵니다. 대상은 RS1(정상), r0001, r0002이고, 응답 필드도 확인합니다.
2. 같은 상태에서 RS2·RS3 재현 테스트(래치로 동시 출발, 10회)를 실행합니다. 실패 횟수를 기록합니다. 테스트는 실패하는 것이 정상이므로 이 단계는 커밋하지 않고 실행 기록만 남깁니다.
3. 구현한 뒤 1·2를 다시 실행합니다. 모두 통과해야 합니다. 기준선 키트로 RS2·RS3 FAIL→PASS와 회귀 0건을 확인합니다.
