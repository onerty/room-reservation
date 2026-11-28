-- Undo column-level changes that later migrations add to V1 tables (U4 onwards). verify.sh runs this file only on the
-- isolated Hibernate reference schema, selected as the default database, before the existing-database Flyway run,
-- because the pre-Flyway database (yeogi-v2 at V1) never had these columns. Append statements for each new migration.
-- Order per migration: drop foreign keys, then their indexes, then the columns.

-- V5__reservation_attribution_cancel_type.sql (U4)
ALTER TABLE `reservation` DROP FOREIGN KEY `fk_reservation_accommodation`, DROP FOREIGN KEY `fk_reservation_host`;
ALTER TABLE `reservation` DROP INDEX `fk_reservation_accommodation`, DROP INDEX `fk_reservation_host`;
ALTER TABLE `reservation` DROP COLUMN `cancel_type`, DROP COLUMN `accommodation_id`, DROP COLUMN `host_id`;

-- V6__terms_unique_title_version.sql (#72)
ALTER TABLE `terms` DROP INDEX `uk_terms_title_version`;

-- V7__payment_attempt.sql (U5). payment_attempt 표는 post-baseline-entity-tables.txt에서 먼저 지웁니다.
ALTER TABLE `payment` DROP COLUMN `created_at`, DROP COLUMN `updated_at`;
ALTER TABLE `payment_cancel` DROP COLUMN `cancel_type`, DROP COLUMN `created_at`;
