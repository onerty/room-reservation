# U3 신뢰성 요구사항: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/functional-design/`(rules.md BR3·BR5), `inception/contract-design/contract-summary.md`(5절), 구현 단계 Error Handling 규칙

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.13 | 발급하는 앱(customer, host, admin)은 키 설정이 없거나 틀리면 시작하지 않고 원인(어느 설정이 왜 틀렸는지)을 출력합니다. batch 앱은 키가 없어도 시작합니다 | 시작 테스트: 키 없음·잘못된 파일·짝 불일치에서 시작 실패와 메시지. batch 문맥은 키 없이 기동 | BR3.1, BR3.2, WF4 |
| NFR6.14 | 시드 변수가 일부만 있거나 형식이 틀리면 시작하지 않습니다. 시드는 한 트랜잭션이며, 실패하면 계정을 남기지 않습니다 | 시드 테스트: 일부 설정, 짧은 비밀번호, 없는 Host에서 시작 실패와 0건 | BR5.1, BR5.2, BR4.3 |
| NFR6.15 | 로그인 중 DB 오류는 401로 감추지 않고 500(공통 오류 처리)으로 돌려주고 로그에 남깁니다 | API 테스트(DB 오류 주입) | 구현 단계 Error Handling 규칙(인증 실패와 장애 구분) |
