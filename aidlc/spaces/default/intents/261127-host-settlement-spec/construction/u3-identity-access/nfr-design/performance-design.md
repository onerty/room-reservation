# U3 성능 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/performance-requirements.md`(NFR6.9, NFR6.10)

| 항목 | 설계 | 근거 |
|---|---|---|
| 로그인 비용 | 요청당 DB 조회 1회(`login_id` 유일 인덱스), BCrypt 비교 1회(실패·없는 계정 포함), RSA 서명 1회. BCrypt 강도 10은 로컬에서 약 50~100ms라 목표 1초 안에 들어갑니다 | NFR6.9 |
| 측정 | 로그인 API 테스트에서 성공·실패 각 1회 응답 시간을 출력하고, 10초를 넘으면 실패(U8 방식) | NFR6.9 |
| 키 | 시작할 때 한 번 읽어 불변 객체로 보관. 서명기·검증기도 재사용 | NFR6.10 |
| 고객 필터 | 검증은 메모리의 공개 키로 하고, 검증 후 고객 조회는 1회(기존 이메일 조회를 id 조회로 바꿈) | NFR8.2 |
