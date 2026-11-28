# U3 확장성 설계: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/nfr-requirements/scalability-requirements.md`(NFR6.11, NFR6.12)

| 항목 | 설계 | 근거 |
|---|---|---|
| 무상태 발급·검증 | 토큰을 저장하지 않습니다. 같은 키 파일을 쓰는 인스턴스는 서로의 토큰을 검증합니다. 고객 블랙리스트만 기존 Redis에 있습니다 | NFR6.11, BR3.3 |
| 시드 동시 실행 | 유일 인덱스(`login_id`, `host_id`)가 중복을 막습니다. 저장은 별도 트랜잭션입니다. `DuplicateKeyException`(유일 위반)일 때만 다시 조회해 같은 loginId가 있으면 "이미 있음"으로 처리하고 시작을 계속합니다. 외래 키 위반 등 다른 오류는 시작 실패입니다(security-design.md 6절) | NFR6.12 |
