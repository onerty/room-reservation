-- U5 u5-payment-integrity: 결제 시도 분리(FR6.1, ADR-008), 결제 생성·수정 시각(FR4.2), 환불 기록 취소 유형(FR2.1)
-- U5 Functional Design entities.md "Flyway V7 데이터 처리"와 infrastructure-specification 1.1절(열 순서·이름)을 따릅니다.
-- 표 만들기, 행 복사(INSERT ... SELECT), UPDATE, 열 추가만 합니다. 기존 행은 지우지 않습니다(사람 결정 Q1, NFR5.5).

-- 1. 결제 시도 표. 열 순서는 Hibernate 기준 스키마(ID, 기본 속성 이름순, 참조 속성 이름순)와 같습니다.
CREATE TABLE IF NOT EXISTS `payment_attempt` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `attempted_at` datetime(6) DEFAULT NULL,
  `expected_amount` int DEFAULT NULL,
  `legacy_status` varchar(20) DEFAULT NULL,
  `requested_amount` int NOT NULL,
  `requested_by` bigint DEFAULT NULL,
  `result` enum('AMOUNT_MISMATCH','LEGACY_FAILED','LEGACY_PENDING','SUCCEEDED') NOT NULL,
  `payment_id` bigint DEFAULT NULL,
  `reservation_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `ix_payment_attempt_reservation` (`reservation_id`, `attempted_at`),
  KEY `fk_payment_attempt_payment` (`payment_id`),
  CONSTRAINT `fk_payment_attempt_payment` FOREIGN KEY (`payment_id`) REFERENCES `payment` (`id`),
  CONSTRAINT `fk_payment_attempt_reservation` FOREIGN KEY (`reservation_id`) REFERENCES `reservation` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 2. 기존 실패·대기 결제 행을 결제 시도로 복사합니다. 원래 결제 ID·예약 ID·상태·금액·시각을 그대로 남깁니다(BR4.1).
--    이미 복사한 원래 행은 다시 복사하지 않으므로, 이 구간을 다시 실행해도 행이 늘지 않습니다(NFR7.55 (3)).
-- legacy-copy:begin
INSERT INTO `payment_attempt` (`attempted_at`, `expected_amount`, `legacy_status`, `requested_amount`, `requested_by`, `result`, `payment_id`, `reservation_id`)
SELECT p.`paid_at`, NULL, p.`status`, p.`amount`, NULL,
       CASE p.`status` WHEN 'FAILED' THEN 'LEGACY_FAILED' ELSE 'LEGACY_PENDING' END,
       p.`id`, p.`reservation_id`
FROM `payment` p
WHERE p.`status` IN ('FAILED', 'PENDING')
  AND NOT EXISTS (SELECT 1 FROM `payment_attempt` a WHERE a.`payment_id` = p.`id` AND a.`result` IN ('LEGACY_FAILED', 'LEGACY_PENDING'));
-- legacy-copy:end

-- 3. 최종 실패(FAILED) 행만 예약 연결을 끊어 재결제를 허용합니다. PENDING은 연결을 유지하고 결제를 막습니다(BR4.2, BR1.4).
UPDATE `payment` SET `reservation_id` = NULL WHERE `status` = 'FAILED' AND `reservation_id` IS NOT NULL;

-- 4. 결제 생성·수정 시각과 환불 기록 취소 유형·생성 시각(NULL 허용). 위치는 Hibernate 기준 열 순서와 같습니다.
ALTER TABLE `payment`
  ADD COLUMN `created_at` datetime(6) DEFAULT NULL AFTER `amount`,
  ADD COLUMN `updated_at` datetime(6) DEFAULT NULL AFTER `status`;
ALTER TABLE `payment_cancel`
  ADD COLUMN `cancel_type` enum('CUSTOMER_CANCEL','UNPAID_EXPIRED') DEFAULT NULL AFTER `id`,
  ADD COLUMN `created_at` datetime(6) DEFAULT NULL AFTER `canceled_at`;

-- 5. 기존 행의 새 시각은 원래 시각으로 채웁니다(원래 시각이 NULL이면 NULL, NFR7.55 (5)).
UPDATE `payment` SET `created_at` = `paid_at`, `updated_at` = `paid_at` WHERE `created_at` IS NULL;
UPDATE `payment_cancel` SET `created_at` = `canceled_at` WHERE `created_at` IS NULL;
