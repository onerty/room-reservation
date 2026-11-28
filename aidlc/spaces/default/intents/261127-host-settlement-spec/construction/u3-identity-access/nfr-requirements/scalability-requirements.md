# U3 확장성 요구사항: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/functional-design/functional-spec.md`, `inception/contract-design/contract-summary.md`(C4), `inception/domain-design/decisions.md`(ADR-005)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.11 | 토큰 발급·검증은 서버 상태를 갖지 않습니다. 같은 키를 쓰는 앱 인스턴스를 늘려도 어느 인스턴스가 발급한 토큰이든 다른 인스턴스와 정산 서비스가 검증합니다. 고객 로그아웃 블랙리스트(Redis)는 기존 구성 그대로입니다 | 단위 테스트: 같은 키 파일로 만든 두 발급기·검증기가 서로의 토큰을 검증함 | C4, ADR-005("정산 서비스는 인증 상태를 갖지 않음"), BR3.3 |
| NFR6.12 | 시드는 여러 인스턴스가 동시에 시작해도 계정이 하나만 생기고, 나중 인스턴스도 정상 시작합니다 | 통합 테스트: 시드를 두 번 연속 실행해 1건. 단위 테스트: 저장에서 유일 위반이 나면 "이미 있음"으로 처리하고 시작을 계속함(실제 동시 경쟁은 재현하지 않음) | BR5.1, NFR3 |
