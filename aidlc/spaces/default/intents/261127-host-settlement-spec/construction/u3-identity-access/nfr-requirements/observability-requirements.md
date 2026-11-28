# U3 관측성 요구사항: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/functional-design/functional-spec.md`, 기존 앱 로그 방식(Slf4j, `codekb/room-reservation-fork/technology-stack.md`)
>
> 운영 국면(관측성 설정)은 이번 범위에서 제외됐으므로, 기존 앱 로그 안에서 최소한만 둡니다.

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.16 | 로그인마다 한 줄 로그를 남깁니다: `identity.login result=<success\|failure> type=<HOST\|ADMIN\|CUSTOMER>`, 성공 시 `subject=<계정 id>`. 실패 사유 분류(`reason=unknown_or_mismatch\|invalid_format\|too_long`)는 로그에만 남기고 응답에는 넣지 않습니다. 비밀번호, 토큰, loginId 원문은 남기지 않습니다 | 로그 캡처 테스트 | NFR6.4, NFR6.7 |
| NFR6.17 | 시작할 때 키 적재 결과를 INFO 한 줄로 남깁니다(kid와 공개 키 개수만). 시드 결과도 한 줄입니다(`identity.seed type=ADMIN created=<true\|false>`) | 로그 캡처 테스트 | BR3.1, BR5.1 |
