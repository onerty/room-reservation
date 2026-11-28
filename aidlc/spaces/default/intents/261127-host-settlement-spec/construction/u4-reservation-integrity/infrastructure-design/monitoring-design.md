# U4 모니터링 설계: 예약 귀속·취소 유형·재고 정합성 (u4-reservation-integrity)

> 근거 문서: `construction/u4-reservation-integrity/nfr-design/observability-design.md`(NFR7.23, NFR7.24), `performance-design.md`(NFR8.3, NFR8.4)
>
> 지표 수집 도구와 알림 시스템은 없습니다(기존 구성, 운영 국면 범위 밖). 로그와 아웃박스 사건이 확인 수단입니다.

## Metrics & KPIs

| 항목 | 출처 | 확인 방법 |
|---|---|---|
| 예약 생성 응답 시간(2박, 경합 없음) | 통합 테스트 출력 `[perf] reservation create` | 1초 목표, 10초 실패(NFR8.3) |
| 잠금 실패 수 | 로그 `reservation.create result=rejected reason=lock_timeout` | 로그 검색 |
| 매진 거부 수 | 로그 `reason=no_stock` | 로그 검색 |

## Alerts

알림 시스템이 없어 알림 규칙은 두지 않습니다. 잠금 실패는 WARN 로그로 남깁니다. 운영 국면에서 알림을 만들 때는 이 로그의 빈도를 기준으로 삼습니다.

## SLIs / SLOs

이 단위는 SLO를 새로 정하지 않습니다. 검증 기준은 NFR8.3(1초), NFR8.4(행당 3초), NFR7.18(동시 10건 모두 10초 안, 500 0건)입니다.

## Logs & Tracing

| 로그 | 수준 | 내용 | 근거 |
|---|---|---|---|
| `reservation.create` | INFO·WARN | 결과, 예약 ID 또는 사유 분류. 사용자 정보·요청 본문 없음 | NFR7.13, NFR7.23 |
| 상태 이력 | 아웃박스 | `RESERVATION_STATUS_CHANGED` 사건(예약 ID, 이전·이후 상태, 원인) | NFR7.24 |

분산 추적은 없습니다(기존 구성).
