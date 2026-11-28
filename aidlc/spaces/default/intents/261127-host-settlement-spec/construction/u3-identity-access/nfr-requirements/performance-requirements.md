# U3 성능 요구사항: 인증과 계정 (u3-identity-access)

> 근거 문서: `construction/u3-identity-access/functional-design/functional-spec.md`, `inception/requirements-analysis/requirements.md`(NFR6), `codekb/room-reservation-fork/technology-stack.md`
>
> inception의 성능 요구사항(NFR1)은 정산서 초안 생성에 관한 것이라 U3에 해당하지 않습니다. 아래는 로그인이 접근 통제(NFR6)의 입구라서 두는 느슨한 기준이며, NFR6의 하위 번호를 씁니다.

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR6.9 | 호스트·관리자 로그인 요청 1건은 로컬에서 1초 안에 응답합니다. 실패 조건은 10배(10초)입니다. BCrypt 강도는 공통 PasswordEncoder 기본값(10)을 그대로 씁니다 | API 테스트에서 성공 1회·실패 1회 응답 시간을 측정해 출력(U8 성능 테스트와 같은 방식) | BR1.3(더미 비교로 실패도 같은 비용), #16 |
| NFR6.10 | 토큰 서명·검증은 요청당 개인 키·공개 키를 다시 읽지 않습니다. 키는 시작할 때 한 번 메모리에 적재합니다 | 코드 리뷰, 키 적재 단위 테스트 | BR3.1, BR3.2 |
