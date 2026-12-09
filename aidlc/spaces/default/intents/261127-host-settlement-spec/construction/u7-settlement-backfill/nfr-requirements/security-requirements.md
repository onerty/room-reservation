# U7 보안 요구사항: 기존 데이터 초기 반영 (u7-settlement-backfill)

> 근거 문서: `construction/u7-settlement-backfill/functional-design/`(rules.md, functional-spec.md, reviews/review-01.md), `inception/requirements-analysis/requirements.md`(requirements, FR23, NFR1~NFR8), `inception/contract-design/contract-summary.md`(contract-summary 1.1~1.4절, C2, C3), `codekb/room-reservation-fork/technology-stack.md`(technology-stack)

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.76 | 기존 배치 DB 계정과 연결 설정을 그대로 씁니다. 새 권한·계정·비밀값이 없고, U9도 기존 읽기 권한만 씁니다 | 코드 리뷰, 설정 diff | 구현 단계 Security 규칙, project.md |
| NFR7.77 | 작업은 기본으로 꺼져 있고 외부에서 호출하는 API가 없습니다. 켜려면 배치 앱의 설정을 바꿔야 합니다. 절차에 인스턴스 하나에서만 켜고 끝나면 끄라고 적습니다 | 통합 시험: 기본 설정에서 실행 빈이 없음. 문서 확인 | BR1.1 |
| NFR7.78 | 로그에는 예약 ID, 건수, 사유 코드, 오류 분류, T, 운영 시작 월만 남깁니다. 금액·회원·호스트 정보는 남기지 않습니다 | 로그 캡처 시험 | BR5.2 |
| NFR7.79 | 사건 본문은 계약 C2의 필드만 담습니다 | 단위 시험: 직렬화한 필드 목록 | 계약 C2 |

NFR5.8: 이 작업에는 삭제·수정 경로가 없습니다. 예약·결제·환불 행을 바꾸지 않고 스키마도 바꾸지 않습니다(검증: 실행 전후 행 비교 시험, 코드 검색).
