-- U2 u2-settlement-outbox: 정산 아웃박스 표 (계약 C1, U2 Functional Design entities.md)
-- 추가만 하는 표입니다. 이 파일은 표 생성만 담고 데이터 변경 구문을 두지 않습니다(NFR7.3).
CREATE TABLE `settlement_event` (
  `sequence` bigint NOT NULL AUTO_INCREMENT,
  `event_id` char(36) NOT NULL,
  `event_type` varchar(50) NOT NULL,
  `schema_version` int NOT NULL DEFAULT 1,
  `aggregate_type` varchar(30) NOT NULL,
  `aggregate_id` bigint NOT NULL,
  `occurred_at` datetime(6) NOT NULL,
  `payload` json NOT NULL,
  PRIMARY KEY (`sequence`),
  UNIQUE KEY `uq_settlement_event_event_id` (`event_id`),
  KEY `idx_settlement_event_aggregate` (`aggregate_type`, `aggregate_id`),
  CONSTRAINT `chk_settlement_event_schema_version` CHECK (`schema_version` >= 1),
  CONSTRAINT `chk_settlement_event_aggregate_type` CHECK (`aggregate_type` IN ('RESERVATION', 'PAYMENT')),
  CONSTRAINT `chk_settlement_event_aggregate_id` CHECK (`aggregate_id` > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
