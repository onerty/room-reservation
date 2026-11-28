# U4 확장성 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-requirements/scalability-requirements.md`(NFR7.16~NFR7.18), `nfr-design/performance-design.md`

| 요구사항 | 설계 |
|---|---|
| NFR7.16 잠금은 같은 객실 유형·숙박일만 | 기본 키 조건 재고 잠금, 읽기 커밋 격리(틈 잠금 없음), 객실 행은 기본 키 조건부 UPDATE만(performance-design 2절) |
| NFR7.17 앱 인스턴스 수와 무관 | 잠금 상태는 DB 행 잠금뿐. 앱 메모리·Redis에 잠금이나 재고 사본을 두지 않음. 여러 인스턴스가 같은 DB를 쓰면 같은 규칙이 적용됨 |
| NFR7.18 동시 10건 | 재고 행 잠금이 요청을 차례로 처리. 재고를 다 쓴 뒤의 요청은 잠금을 얻은 즉시 stock < 1로 404. 대기는 앞선 트랜잭션 시간(수십 ms)만큼이라 3초 한도에 걸리지 않음. 2박이면 행 2개, 최악 6초 |

용량 한계: 같은 객실 유형·같은 날짜의 예약은 직렬입니다. 앞선 트랜잭션이 수십 ms 걸리면 초당 수십 건까지 처리합니다. 이 서비스 규모(사이드 프로젝트)에 충분하다고 보고, 부하 시험은 하지 않습니다.
