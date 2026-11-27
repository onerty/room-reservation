# 외부 의존성 지도: 숙소 운영자 정산 기능

> 근거 문서: `bolt-plan.md`, `inception/contract-design/contract-summary.md` (contract-summary), `inception/requirements-analysis/requirements.md` (requirements), codekb `code-quality-assessment.md`
>
> **Bolt**는 작업 단위를 묶어 한 번에 만들고 실행해 보는 단위입니다.

외부 팀, 외부 API, 외부 승인은 없습니다. 실제 송금과 PG 연동은 범위 밖입니다. 대신 아래 내부 준비 사항이 해당 Bolt를 막을 수 있습니다.

| 항목 | 담당 | 소요 | 막히는 Bolt | 늦어질 때 대응 |
|------|------|------|-------------|----------------|
| 기존 빌드가 Java 17 툴체인에서 통과하는지 확인 (배치의 Java 21 API 사용) | 본인 | 짧음 | B1 이후 전체 Spring Bolt | 실패하면 해당 코드만 최소 수정(정산과 무관한 결함이므로 범위 밖 개선은 하지 않음) |
| MySQL과 Redis 개발 환경 (`compose.yaml`) | 본인 | 짧음 | B1, B2 | 기존 compose 파일 사용 |
| RS256 키 쌍 생성과 주입 방식 (C4) | 본인 | 짧음 | B3(발급), B2(검증 테스트는 테스트 키로 가능) | B2는 테스트 키로 먼저 진행 |
| 서비스별 DB 계정과 권한 (ADR-002, C1) | 본인 | 짧음 | B2 | 개발 중에는 단일 계정으로 진행하고 B7 전에 분리 |
| 호스트·관리자 시드 계정 (C5) | 본인 | 짧음 | B3 데모, B6 | 마이그레이션 시드로 생성 |
| 운영 시작 월 결정 (FR23.1, OQ6) | 본인 | 결정만 | B7 | B7 실행 직전까지 미룰 수 있음 |
