# U6 인프라 명세: 미결제 예약 만료 (u6-reservation-expiry)

> 근거 문서: `construction/u6-reservation-expiry/nfr-design/`(전체), `construction/u6-reservation-expiry/functional-design/functional-spec.md`(7절 구현 순서), `inception/domain-design/components.md`(ReservationExpiry), `construction/github-tracking.md`(구현 단계 실행 기준), `scripts/verify.sh`, `scripts/baseline/run-batch.sh`, `scripts/e2e/run-e2e.sh`

## 1. 저장소

- 스키마 변경이 없습니다. Flyway V8, Hibernate 기준 스키마 되돌림 문장, 표 목록 파일은 바꾸지 않습니다. 그래서 `verify.sh`의 두 스키마 비교와 Flyway 이력 기대값(1~7)은 그대로입니다.
- 쓰는 표는 기존 공유 스키마의 `reservation`, `room`, `room_type_stock`, `payment`(읽기), `settlement_event`, `BATCH_*`(V2)입니다.

## 2. 앱 설정 (yeogi-batch)

| 설정 키 | 기본값 | 뜻 |
|---|---|---|
| `yeogi.batch.reservation-expiry.enabled` | `true` | 주기 실행을 켬. 배치 시험 기본값은 `false`(`src/test/resources/application.yaml`) |
| `yeogi.batch.reservation-expiry.initial-delay` | `PT0S` | 기동 러너가 끝난 뒤 첫 실행까지 |
| `yeogi.batch.reservation-expiry.fixed-delay` | `PT5M` | 직전 실행이 끝난 뒤 다음 실행까지(FR9.1) |
| `yeogi.batch.reservation-expiry.grace` | `PT15M` | 생성 후 만료까지(FR9.2) |
| `yeogi.batch.reservation-expiry.page-size` | `200` | 키셋 한 페이지 |
| `yeogi.batch.reservation-expiry.max-per-run` | `10000` | 한 실행의 전체 상한(NFR8.17의 1,000 이상) |

- 비밀값은 없습니다. 기존 DB·Redis 환경 변수를 그대로 씁니다. 새 환경 변수가 없으므로 `.env.sample`(사람의 파일)을 바꾸지 않습니다.
- 운영에서 배치 앱은 지금처럼 하나만 띄웁니다. 둘을 띄워도 결과는 같습니다(scalability-design 1절).

## 3. 정산 서비스 쪽

- 정산 서비스 코드는 바꾸지 않습니다. U9의 `ReservationExpired` 처리(`_reservation_expired`)와 대사 질의를 그대로 씁니다.
- 끝단 간 시험에 Python 시험 1건을 더하고, `scripts/e2e/run-e2e.sh`의 Python 최소 건수를 8에서 9로 올립니다.
