-- U4 u4-reservation-integrity: 예약 시점 귀속 스냅샷(FR5.1)과 취소 유형(FR3.1) (U4 Functional Design entities.md 물리 타입)
-- 열과 외래 키 추가만 합니다. 기존 행의 값은 채우지 않습니다(BR1.3, BR2.2). 외래 키를 만들면 MySQL이 같은 이름의 인덱스를 만듭니다.
-- 열 위치는 Hibernate 기준 스키마(verify.sh 비교)와 같게 둡니다(U4 cicd-pipeline 3절).
ALTER TABLE `reservation`
  ADD COLUMN `cancel_type` enum('CUSTOMER_CANCEL','UNPAID_EXPIRED') DEFAULT NULL AFTER `updated_at`,
  ADD COLUMN `accommodation_id` bigint DEFAULT NULL AFTER `version`,
  ADD COLUMN `host_id` bigint DEFAULT NULL AFTER `accommodation_id`,
  ADD CONSTRAINT `fk_reservation_accommodation` FOREIGN KEY (`accommodation_id`) REFERENCES `accommodation` (`id`),
  ADD CONSTRAINT `fk_reservation_host` FOREIGN KEY (`host_id`) REFERENCES `host` (`host_id`);
