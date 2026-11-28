# U4 확장성 요구사항: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/functional-design/`(BR5.1~BR5.5, functional-spec 4절), `inception/requirements-analysis/requirements.md`(FR8)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.16 | 잠금은 같은 객실 유형·같은 숙박일의 재고 행에만 걸립니다. 다른 객실 유형이나 겹치지 않는 날짜의 예약은 서로 기다리지 않습니다 | 통합 테스트: 한 트랜잭션이 날짜 A 재고를 잡은 동안 날짜 B 예약이 바로(1초 안) 성공 | BR5.1 |
| NFR7.17 | 잠금 상태를 앱 메모리나 Redis에 두지 않습니다. customer 앱 인스턴스를 늘려도 DB 행 잠금만으로 FR8이 지켜집니다 | 코드 리뷰(예약 생성에 Redis 잠금 없음), 동시성 테스트는 여러 스레드로 같은 DB에 요청 | BR5.5 |
| NFR7.18 | 같은 날짜·객실 유형에 요청 10건이 동시에 오면, 재고 수만큼만 성공하고 나머지는 404 r0002 또는 409 l0001입니다. 500은 0건이고, 모든 응답이 10초 안에 끝납니다(2박 기준, NFR8.4) | 동시성 통합 테스트(래치로 동시 출발, 2박) | FR8.2 Given/Then, BR5.4 |
