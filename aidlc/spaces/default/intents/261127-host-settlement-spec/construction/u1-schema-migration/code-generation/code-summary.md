# 코드 생성 결과 — U1 스키마 마이그레이션

## 구현

- `yeogi-migration/`에서 Flyway를 단독 실행합니다. V1은 기존 `yeogi-v2` 업무 테이블 13개를 보존하며, V1.1은 기존 시각을 UTC로 변환하고 V2는 Spring Batch 메타 테이블 9개를 생성합니다.
- 서비스와 공통 모듈의 Hibernate 설정은 `ddl-auto: validate`입니다. Batch의 `spring.batch.jdbc.initialize-schema`는 `never`입니다.
- `scripts/verify.sh`에서 신규 설치와 기존 DB baseline 경로의 전체 23개 테이블을 비교합니다. CI에서 같은 검증을 실행합니다.
- 검증 시작 전 호스트 CLI 또는 Docker CLI가 조회한 서버 UUID를 마이그레이션 및 앱 JDBC 연결 결과와 대조합니다. Docker 경로는 컨테이너의 공개 포트를 JDBC 포트와 먼저 비교합니다. 불일치하면 스키마를 변경하기 전에 중단합니다.

## 검증

- MySQL 8.0.41·8.4.13에서 각각 테스트 27건 통과, 변경 Java 라인 커버리지 81.8%(9/11). 기능 기준선 세부 결과는 22 PASS·12 FAIL로 기존과 같으며 신규 회귀는 0건입니다.
- 서버 대조 수정 후 MySQL 8.4.13에서 호스트 CLI 및 호스트 CLI를 숨긴 Docker 경로로 `./scripts/verify.sh`를 각각 실행했습니다. 두 경로에서 Gradle 테스트 27건과 변경 Java 라인 커버리지 81.8%가 통과했습니다. Docker 포트 불일치 및 호스트 CLI 서버 UUID 불일치는 스키마 변경 전에 종료 코드 2로 중단했습니다.
- 실제 `yeogi-v2` 적용 전 백업을 별도 스키마에 복원하고 13개 테이블의 구조와 행 수를 대조했습니다. 변환 대상은 0건이었습니다.
- 적용 후 Flyway 이력은 `1 BASELINE`, `1.1 SQL`, `2 SQL` 모두 성공입니다. 재실행 시 적용 0건이며 최종 23개 테이블은 마이그레이션한 복원본과 일치합니다. 업무 테이블 13개 구조 및 행 수는 적용 전과 같습니다.
- admin·customer·host가 `yeogi-v2`에 연결해 기동했습니다. Batch는 두 사용자 정의 작업 runner를 제외한 기동 검증에서 Hibernate 검증과 UTC 세션을 확인했습니다. 실제 개발 DB에서 배치 작업 실행은 하지 않았습니다. 격리 기준선에서는 예약 만료가 성공했고, 객실 생성의 기존 실패를 재현했습니다.
- Flyway 10.20.1은 MySQL 8.4에 공식 테스트 범위 경고를 출력합니다. 이번 격리 및 개발 DB 실행에서 이를 검증했습니다.

## 계획 결정

- V1 생성 기준을 Hibernate `create`에서 실제 개발 DB로 변경했습니다. 기존 컬럼·복합 PK·인덱스 순서를 보존하는 변경입니다.
- ADR-015의 시각 변환은 승인된 V1.1에 포함했습니다. 변환 실패 시 변경이 롤백되고 성공 이력이 남지 않는 것을 검증했습니다.
- 백업 파일은 `build/backup/yeogi-v2-20261128T093156Z.sql`이며 저장소에는 포함하지 않습니다. 운영 절차는 `scripts/migration/README.md`에 정리했습니다.
