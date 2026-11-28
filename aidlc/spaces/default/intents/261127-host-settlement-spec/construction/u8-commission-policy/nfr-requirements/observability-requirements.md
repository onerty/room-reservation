# 관측성 요구사항: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1, WF4), `construction/u8-commission-policy/functional-design/rules.md`(BR2.7, BR4.3), `inception/requirements-analysis/requirements.md`(NFR5, NFR6), `inception/contract-design/contract-summary.md`(C4, C7), 같은 폴더의 `security-requirements.md`
>
> 배포와 모니터링 도구는 범위 밖입니다. 로그와 상태 확인 경로만 정하고, U9~U11이 같은 방식을 씁니다.

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR5.3 | 수수료율 등록이 성공하면 INFO 로그 1줄을 남깁니다: versionId, rate, effectiveFrom, createdBy, 요청 ID | 테스트: 등록 후 로그 레코드의 필드 확인 | NFR5(감사), BR2.7 |
| NFR6.8 | 인증·권한 실패는 WARNING 로그로 사유 분류(서명, 만료, iss, typ 등)와 요청 경로를 남깁니다. 토큰 원문과 서명은 남기지 않습니다 | 테스트: 401·403 요청 후 로그에 사유가 있고 토큰 문자열이 없음 | NFR6, security NFR6.7(세부 사유는 로그에만) |
| NFR3.7 | 처리되지 않은 오류는 ERROR 로그에 스택과 요청 ID를 남기고, 응답에는 같은 요청 ID만 돌려줍니다(`X-Request-ID` 헤더) | 테스트: 500 응답의 헤더 요청 ID가 로그와 같음 | BR4.3, 구현 단계 Error Handling 규칙(조용한 실패 금지) |
| NFR3.8 | 인증 없이 부르는 상태 확인 경로 `GET /health`를 둡니다. DB에 연결되면 200, 아니면 503이며 본문에는 상태 값만 담습니다. 업무 API(`/api/v1`) 밖에 있어 토큰 검증(BR4.2) 대상이 아닙니다 | 테스트: DB 정상 200, DB 연결 실패 503 | Operation 국면 규칙(구성 요소마다 상태 지표 1개 이상)을 앞당겨 최소한만 둡니다 |

## 해당 없음

- 지표 수집, 분산 추적, 알림, 대시보드: 운영 국면을 이번 실행에서 제외했습니다. 로그 형식은 사람이 읽는 한 줄 형식으로 두고, 구조화 로그는 운영을 정할 때 다룹니다.
