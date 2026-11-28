# 신뢰성 요구사항: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1~WF4, 5절), `construction/u8-commission-policy/functional-design/rules.md`(BR2, BR3.2), `inception/requirements-analysis/requirements.md`(NFR3, NFR5, NFR8), `inception/contract-design/contract-summary.md`(5절 오류·재시도 규칙), 같은 폴더의 `tech-stack-decisions.md`
>
> 배포와 운영은 이번 범위 밖이라 가용성 목표(SLO)는 두지 않습니다. 대신 실패했을 때 데이터가 틀리지 않고, 실패가 숨겨지지 않는 것을 요구합니다.

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR3.3 | 등록은 하나의 DB 트랜잭션입니다. 검증부터 저장까지 중간에 실패하면 아무것도 남지 않습니다 | 테스트: 저장 직전 DB 오류를 일으키면 500, 저장 건수 변화 없음 | NFR3, WF1 |
| NFR3.4 | 유효 수수료율 조회의 DB 오류는 감추지 않고 호출한 쪽으로 올립니다. NoEffectiveRate와 DB 오류는 서로 다른 오류로 구분합니다 | 테스트: 버전 없음 → NoEffectiveRate, DB 연결 끊김 → DB 오류 | 계약 5절(수집은 다음 주기에 재시도), BR3.2, 구현 단계 Error Handling 규칙 |
| NFR3.5 | 서비스는 시작할 때 필수 설정(DB URL, 공개 키)이 없거나 DB 스키마가 Alembic 최신 리비전이 아니면 시작하지 않고 원인을 출력합니다 | 테스트: 설정 누락, 미적용 리비전에서 시작 실패 | 구현 단계 Error Handling 규칙(치명적 오류는 빨리 실패) |
| NFR3.6 | DB 세션 시간대를 UTC로 고정합니다. 실행 환경(로컬 KST, CI UTC)과 관계없이 같은 시각이 저장·비교됩니다 | 테스트: 세션 `@@session.time_zone`이 UTC. 로컬과 CI에서 같은 effectiveFrom 값 | ADR-015(Python: SQLAlchemy 연결의 세션 시간대 UTC) |
| NFR5.2 | 수수료율 버전 데이터는 마이그레이션으로 지우거나 바꾸지 않습니다. Alembic 리비전에 테이블 삭제·데이터 삭제 구문을 넣지 않고, 다운그레이드를 운영 절차로 쓰지 않습니다 | 코드 리뷰. U1의 파괴적 구문 검사(`scripts/migration/check-destructive.sh`)를 정산 리비전에도 적용할 수 있으면 적용 | NFR5 |
| NFR8.1 | U8 변경 후에도 기존 검증 단계(Spring 단계)와 기준선 키트가 그대로 통과합니다. U8은 기존 Java 코드와 기존 스키마를 바꾸지 않습니다 | `./scripts/verify.sh` 전체 통과, 기준선 키트 회귀 0건 | NFR8, project.md(모든 PR에 기준선 키트) |

## 해당 없음

- 가용성·복구 목표(SLO, RTO): 운영 국면을 이번 실행에서 제외했습니다.
- 백업: 기존 MySQL 서버의 백업 정책을 따르며 U8에서 따로 정하지 않습니다.
