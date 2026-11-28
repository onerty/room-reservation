# 논리 구성 요소: U8 u8-commission-policy

> 근거 문서: `construction/u8-commission-policy/nfr-requirements/tech-stack-decisions.md`(TS-U8-1~TS-U8-13), `construction/u8-commission-policy/functional-design/functional-spec.md`(WF1~WF4), `inception/contract-design/contract-summary.md`(C4, C7, C9), 같은 폴더의 다른 설계 문서
>
> 파일·패키지 이름은 Code Generation에서 정하며, 여기서는 책임 경계만 정합니다.

## 1. 구성 요소

| 구성 요소 | 책임 | 사용하는 곳 | 관련 설계 |
|---|---|---|---|
| 설정 | 환경 변수 읽기와 필수 값 확인, 비밀번호 가림 | 시작, DB, 인증 | reliability 4절, security 5절 |
| DB 기반 | 엔진·연결 풀, 세션 시간대 UTC, 요청 단위 세션과 트랜잭션, UTC 시각 타입, DB 현재 시각 읽기, 이름 잠금 행 | 모든 영속 구성 요소(U9~U11 포함) | reliability 1·2·5절, scalability 1절 |
| 인증 | 공개 키 표 적재, 토큰 검증, 요청자 값, 관리자 확인 | 모든 `/api/v1` 경로 | security 1·2절 |
| 오류·요청 문맥 | 오류 → `{code, message}` 변환, 요청 ID 생성과 로그 필터 | 모든 경로 | security 4절, observability 1절 |
| 상태 확인 | `GET /health` | 운영 확인 | observability 3절 |
| 수수료율 정책 | 수수료율 값 객체, 등록·목록 처리, `effective_rate_at`, 저장소(추가·조회만) | 관리자 API, U9(모듈 호출) | functional-spec WF1~WF3 |
| 마이그레이션 | Alembic 리비전: `settlement_lock`(잠금 행 포함), `commission_rate_version` | 배포 전 실행 | reliability 4·6절 |

- 공통 구성 요소(설정, DB 기반, 인증, 오류·요청 문맥, 상태 확인, 마이그레이션)는 U9~U11이 그대로 씁니다. U8은 이 구성 요소의 첫 사용자입니다.
- 수수료율 정책은 공통 구성 요소에만 의존하고, 다른 정산 구성 요소에 의존하지 않습니다(components.md CommissionPolicy의 depends_on은 IdentityAccess 토큰 계약뿐).

## 2. 실패 영역과 영향 범위

| 실패 | 영향 | 영향 밖 |
|---|---|---|
| MySQL 정지 | 정산 서비스 전체(API 500, `/health` 503, U9 수집 다음 주기 재시도) | 기존 Spring 서비스는 같은 MySQL을 쓰므로 함께 영향을 받지만, 정산 서비스가 원인이 되지는 않습니다 |
| 공개 키 누락·교체 실수 | 정산 서비스 API 전체 401 또는 시작 실패 | 기존 서비스 인증 |
| 정산 서비스 정지 | 수수료율 관리와 이후 수집·정산 지연 | 기존 예약·결제 흐름(아웃박스에 계속 기록됨, ADR-003) |
| IdentityAccess(U3) 정지 | 새 토큰 발급 불가. 이미 발급된 토큰 검증은 계속됨 | 정산 서비스 동작(런타임 호출 없음, ADR-005) |

## 3. 공유 자원

| 자원 | 공유 대상 | 분리 방법 |
|---|---|---|
| MySQL 서버 | 기존 서비스 스키마와 정산 전용 스키마 | 스키마와 계정 분리(ADR-002, Infrastructure Design) |
| 검증용 격리 스키마 | `verify.sh`의 Spring 단계와 Python 단계 | Python 단계는 `VERIFY_DB_NAME`에서 파생한 별도 정산 스키마를 씁니다. 이름과 `SETTLEMENT_*` 변수 주입 방법은 Infrastructure Design에서 정합니다 |
| `settlement_lock` 표 | 정산 서비스 안의 직렬화가 필요한 작업 | 잠금 이름으로 구분 |

## 4. 구조도

```mermaid
flowchart LR
    Admin["관리자 클라이언트"] -->|"REST /api/v1/admin/commission-rates"| API
    subgraph SS["정산 서비스 (settlement-service)"]
        API["API 경로"] --> Auth["인증"]
        API --> Err["오류·요청 문맥"]
        API --> CP["수수료율 정책"]
        U9["U9 수집 (이후 단위)"] -->|"effective_rate_at"| CP
        CP --> DB["DB 기반"]
        Health["상태 확인"] --> DB
    end
    Keys["공개 키 파일"] -.->|"시작 시 적재"| Auth
    DB --> MySQL[("MySQL 정산 전용 스키마")]
```

텍스트 대체: 관리자 클라이언트 → 정산 서비스 API 경로 → (인증, 오류·요청 문맥, 수수료율 정책). U9 수집은 수수료율 정책의 `effective_rate_at`을 모듈 호출합니다. 수수료율 정책과 상태 확인은 DB 기반을 거쳐 MySQL 정산 전용 스키마에 접근합니다. 공개 키 파일은 시작할 때 인증 구성 요소가 읽습니다.
