# 보안 요구사항: U1 u1-schema-migration

> 근거 문서: `inception/requirements-analysis/requirements.md` (FR10.1, NFR5, NFR6, NFR8), `inception/contract-design/contract-summary.md`, `inception/domain-design/decisions.md` (ADR-009 보안, ADR-015 보안), `codekb/room-reservation-fork/technology-stack.md`, 같은 폴더의 `tech-stack-decisions.md`
>
> U1은 기존 서비스 스키마의 마이그레이션 체계만 다룹니다. 인증·인가 API는 없으므로, 접속 정보, DB 권한, 스키마 변경 통제, 데이터 보존을 중심으로 정합니다.

## 요구사항

| ID | 요구사항 | 측정·확인 방법 | 근거 |
|---|---|---|---|
| NFR8.1 | 마이그레이션 적용 후에도 기존 테스트가 모두 통과하고, 4개 앱이 `ddl-auto: validate`로 기동합니다. 기준선 스키마가 엔티티와 다르면 기동이 실패해야 합니다 | `./scripts/verify.sh` 단계 1 통과. 컨텍스트 기동 테스트(common, admin, customer)와 host·batch 기동 확인. 기준선 키트 회귀 0건 | NFR8, bolt-plan B1 |
| NFR8.2 | 기존 DB(`yeogi-v2`)의 데이터는 마이그레이션 도입으로 지워지거나 바뀌지 않습니다. 기존 DB는 기준선을 다시 적용하지 않고 기준 버전 1로 표시만 합니다 | 데이터가 있는 격리 스키마에 테이블을 만든 뒤 마이그레이션을 실행했을 때 행 수와 값이 같음 | NFR8, ADR-009, TS-U1-4 |
| NFR5.1 | 마이그레이션 파일에는 `DROP TABLE`, `TRUNCATE`, 데이터 `DELETE`를 넣지 않습니다. 이미 적용된 버전 파일은 고치지 않고 새 버전으로만 바꿉니다 | 코드 리뷰. Flyway 체크섬 검증(`validate-on-migrate` 기본값 유지) | NFR5(삭제하지 않고 보존), FR10.1 |
| NFR6.1 | DB 접속 정보는 환경 변수로만 받고, 저장소·스크립트·로그에 값을 남기지 않습니다. 마이그레이션 실행 계정은 `MIGRATION_DB_USERNAME`·`MIGRATION_DB_PASSWORD`로 따로 줄 수 있고, 없으면 `DB_USERNAME`·`DB_PASSWORD`를 씁니다 | 저장소 검색에서 비밀값 0건. `verify.sh`가 접속 정보를 출력하지 않음 | 구현 단계 Security 규칙, ADR-009 보안(실행 계정 분리 권장) |
| NFR6.2 | 앱이 실행 중에 스키마를 바꾸지 않습니다. 스키마 변경은 `yeogi-migration`만 합니다. 앱 계정의 DDL 권한 회수는 권장 사항으로 문서에 남기고, 이번에 강제하지 않습니다 | 4개 앱 `ddl-auto: validate`, Flyway 의존성 없음 | ADR-009, TS-U1-2 |
| NFR6.3 | `verify.sh`와 마이그레이션 테스트는 개발 스키마(`yeogi-v2`)가 아니라 격리 스키마에서 실행하고, 대상이 개발 스키마 이름이면 멈춥니다 | 스키마 이름 검사 테스트 | 기준선 키트의 격리 규칙(#13), project.md |
| NFR8.3 | DB 세션 시간대가 UTC로 고정되어, 실행 환경(로컬 KST, CI UTC)과 관계없이 같은 시각 값이 저장됩니다 | 로컬과 CI에서 `SELECT @@session.time_zone`이 UTC이고, 같은 시각을 저장·조회한 값이 같다는 테스트 | ADR-015, TS-U1-6 |

## 위협과 대응

| 위협 | 대응 |
|---|---|
| 잘못된 마이그레이션이 기존 데이터를 지움 | NFR5.1(파괴적 구문 금지), NFR8.2(기존 DB 기준선 표시만), 격리 스키마 검증(NFR6.3) |
| 적용된 버전 파일을 몰래 고침 | Flyway 체크섬 검증으로 기동 시 실패 |
| 접속 정보 유출 | NFR6.1 |
| 앱이 실수로 스키마를 바꿈 | NFR6.2 |

## 해당 없음

- 성능, 확장성, 가용성, 관측성 요구사항은 `packaging` 단위에 해당하지 않습니다(stage `produces_kinds`). 마이그레이션 실행 시간은 기준선 한 번이라 목표를 두지 않습니다.
- NFR1~NFR4, NFR7은 정산 계산과 연동에 관한 것으로 U1에는 해당하지 않습니다(`traceability.json`).
