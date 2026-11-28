# U6 보안 요구사항: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/functional-design/`(rules.md, functional-spec.md), `inception/requirements-analysis/requirements.md`(FR3.1, FR4.1, FR9, FR14.4, NFR3, NFR8), `inception/contract-design/contract-summary.md`(C2, C3), `inception/domain-design/decisions.md`(ADR-010, ADR-015), U5 NFR(같은 예약 행 잠금)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.60 | 만료 배치는 기존 배치 DB 계정·연결 설정을 그대로 씁니다. 새 권한·계정·비밀값을 더하지 않고, 코드·설정에 비밀값을 넣지 않습니다 | 코드 리뷰, 설정 파일 diff | 구현 단계 Security 규칙, project.md |
| NFR7.61 | 만료 로그에는 예약 ID, 결제 ID(이전 PENDING일 때), 결과 분류, 건수만 남기고 회원·금액·개인정보는 남기지 않습니다 | 로그 캡처 테스트 | 구현 단계 Security 규칙, U5 NFR7.50 |
| NFR7.62 | `ReservationExpired` 본문에는 계약 C2 두 필드(reservationId, cancelType)만 넣습니다 | yeogi-common 단위 테스트: 직렬화한 본문의 필드 목록이 계약과 같음 | C2, U2 본문 규칙 |
