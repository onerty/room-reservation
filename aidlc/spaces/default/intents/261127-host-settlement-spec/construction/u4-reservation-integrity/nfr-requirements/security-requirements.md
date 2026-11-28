# U4 보안 요구사항: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/functional-design/`(BR1~BR5, functional-spec 7절), `inception/requirements-analysis/requirements.md`(FR5.1, FR7.1, FR8, NFR6, NFR7), `inception/contract-design/contract-summary.md`(C2), 구현 단계 Security 규칙(`memory/phases/construction.md`)
>
> U4는 인증·권한을 새로 만들거나 바꾸지 않습니다. 보안 요구사항은 데이터 무결성(예약 귀속과 재고), 입력 검증, 사건과 로그의 개인정보, 그리고 기존 보안 파일을 건드리지 않는 것에 관한 것입니다.

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.10 | 예약의 귀속 스냅샷(accommodationId·hostId)은 서버가 객실 유형에서 정합니다. 요청 본문으로 받지 않으며, 생성 뒤에는 어떤 API로도 바꿀 수 없습니다 | 통합 테스트: 요청 형식이 바뀌지 않음(필드 추가 없음), 숙소의 호스트를 바꾼 뒤에도 기존 예약의 hostId 그대로. 코드 리뷰: 스냅샷 설정 경로가 생성 하나뿐 | BR1.1, FR5.1(귀속 위조·변경 방지) |
| NFR7.11 | 재고는 0 미만이 되지 않고, 객실 행은 두 예약에 배정되지 않습니다. 잠금 경로를 거치지 않는 기존 쓰기가 섞여도 이 두 조건은 지켜집니다 | 동시성 통합 테스트(RS2 재현 10회, 기존 취소·만료와 겹침): 재고 ≥ 0, 객실당 예약 ≤ 1 | BR5.3, FR8.1, FR8.2. 알려진 한계: 기존 취소·만료 코드는 잠금 없이 읽은 값에 1을 더해 저장합니다. 그래서 U5·U6이 바꾸기 전까지는 재고가 실제보다 크거나 작게 어긋날 수 있습니다(음수와 이중 배정은 아님, functional-spec 7절) |
| NFR7.12 | 상태 변경 사건 본문에는 예약 ID, 이전·이후 상태, 원인만 넣습니다. 고객 ID·이메일·전화번호 같은 개인정보는 넣지 않습니다 | 단위 테스트: 기록한 본문의 필드가 정확히 네 개 | C2 ReservationStatusChanged, U2 본문 규칙 |
| NFR7.13 | 예약 생성 로그에는 예약 ID, 결과, 거부 사유 분류만 남깁니다. 요청 본문, 사용자 이메일·전화번호는 남기지 않습니다 | 로그 캡처 테스트 | 구현 단계 Security 규칙 |
| NFR7.14 | 잘못된 요청(없는 객실 유형·사용자, 재고 없음, 호스트 없음)은 기존 공통 오류 형식의 4xx로 끝납니다. 예외 메시지·스택은 응답에 넣지 않습니다. 잠금 실패는 500이 아니라 409입니다 | API 테스트: 각 경우의 상태 코드, 오류 코드(r0001, b0001, r0002, r0006, l0001), 메시지. r0001·r0002는 기존 `ErrorType`에서 다른 오류와 코드가 겹치므로, 메시지와 DB 상태까지 확인합니다. r0006(`ACCOMMODATION_HOST_NOT_FOUND`, 409)은 새로 추가합니다 | BR1.2, BR5.1, BR5.4, 입력 검증 규칙 |
| NFR7.15 | 고객 보안 설정 파일(`JwtAuthenticationFilter`, `SecurityConfig`)은 바꾸지 않습니다. 예약 API의 인증 여부는 지금 그대로입니다(알려진 한계) | `git diff`에 두 파일 없음 | Main 지시(#18·#19 병렬 수정), functional-spec 7절 |
