# U9 관측성 요구사항: 원천 사건 수집 (u9-source-ingestion)

> 근거 문서: `construction/u9-source-ingestion/functional-design/`(functional-spec 3.1, BR9), `inception/contract-design/contract-summary.md`(1.1절 대사)
>
> 지표 수집 도구와 알림 시스템은 없습니다(기존 구성). 로그와 대사 API가 확인 수단입니다.

| ID | 요구사항 | 검증 방법 | 근거 |
|---|---|---|---|
| NFR7.36 | 수집 실행마다 INFO 한 줄을 남깁니다. 읽은 수, 반영·중복·무시·격리·보류 수, 새 빈틈 수, 미해결 대기·만료 빈틈 수, 확정 위치, 읽은 위치, 걸린 시간을 담습니다 | 로그 캡처 테스트 | functional-spec 3.1 9단계 |
| NFR7.37 | 만료 빈틈이나 미해결 격리·충돌이 있으면 실행마다 WARN 한 줄로 그 건수를 남깁니다. 실행 실패는 ERROR이고, 예외 종류와 실패 단계만 담습니다(본문 값 없음) | 로그 캡처 테스트 | NFR6.24, BR1.4, BR3 |
| NFR7.38 | 대사 API가 수집 상태의 기준 화면입니다. 확정 위치, 읽은 위치, 마지막 실행 시각, 범주별 건수, 불일치 목록을 돌려줍니다 | API 테스트 | BR9.1, C7 |
