# U5 보안 설계: 결제·환불 정합성 (u5-payment-integrity)

> 근거 문서: `construction/u5-payment-integrity/nfr-requirements/`(전체), `construction/u5-payment-integrity/functional-design/`(BR1~BR6), `inception/contract-design/contract-summary.md`(C2, C3, C6), 기존 코드(`yeogi-customer` payment·reservation·security, `yeogi-common` reservation·settlement.outbox)

## 1. 인증 (NFR7.46)

- `JwtAuthenticationFilter.shouldNotFilter`의 적용 경로에 `/api/payment`를 더합니다(#63이 `/api/reservation`에 한 것과 같음). typ=CUSTOMER 접근 토큰만 통과합니다.
- `SecurityConfig`에 `requestMatchers(HttpMethod.POST, "/api/payment").authenticated()`와 `requestMatchers(HttpMethod.DELETE, "/api/payment").authenticated()`를 `/api/**` 허용보다 앞에 둡니다.
- 시험: POST·DELETE 각각 토큰 없음·만료·위조·로그아웃 토큰 401.

## 2. 본인 확인 (NFR7.47)

- 컨트롤러가 `@AuthenticationPrincipal`의 회원 ID를 서비스에 넘깁니다. 본문에 userId가 있어도 쓰지 않습니다(요청 DTO에 필드를 두지 않음).
- 서비스는 예약 행을 잠근 뒤 `reservation.user.id`와 비교하고, 다르면 p0002입니다. 시도도 남기지 않습니다.

## 3. 데이터 노출 (NFR7.48~NFR7.50, NFR5.5)

- 결제 시도에는 결제 수단 정보를 두지 않습니다. 열 목록은 entities.md 그대로입니다.
- 사건 본문은 `record` 두 개(계약 필드만)로 만듭니다. 시험은 직렬화한 JSON의 키 집합을 비교합니다.
- 로그는 `payment.pay`·`payment.cancel` 한 줄이고, 예약·결제·환불 ID와 결과 분류만 남깁니다. 금액과 본문은 남기지 않습니다.
- 삭제 메서드를 만들지 않습니다. V7은 `check-destructive.sh`를 통과합니다.
- 오류 응답은 기존 공통 형식(`BaseResponse` 실패)이고, 예외 메시지·스택은 넣지 않습니다.
