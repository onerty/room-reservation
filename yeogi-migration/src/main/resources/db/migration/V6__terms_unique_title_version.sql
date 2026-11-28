-- #72 약관 (title, version) 고유 제약. updateTermContent는 새 버전을 새 행으로 넣으므로, 동시 수정이 같은 버전 행을
-- 둘 만들지 않게 DB가 막습니다(위반은 앱이 409 TERM_CONFLICT로 바꿈). 엔티티 매핑(Term @UniqueConstraint)과 이름을 맞춥니다.
--
-- 이미 중복 행이 있는 DB에서는 행을 지우지 않고 여기서 멈춥니다. 아래 검사 표의 CHECK 제약 이름이 오류 메시지에 나옵니다:
--   "Check constraint 'terms_has_duplicate_title_version_rows_resolve_before_V6' is violated."
-- 그때는 중복 행을 사람이 정리한 뒤 다시 실행합니다. title·version이 NULL인 행은 고유 제약이 막지 않으므로 세지 않습니다.
CREATE TEMPORARY TABLE `v6_terms_duplicate_guard` (
  `duplicate_groups` bigint NOT NULL,
  CONSTRAINT `terms_has_duplicate_title_version_rows_resolve_before_V6` CHECK (`duplicate_groups` = 0)
);
INSERT INTO `v6_terms_duplicate_guard` (`duplicate_groups`)
  SELECT COUNT(*) FROM (
    SELECT 1 FROM `terms` WHERE `title` IS NOT NULL AND `version` IS NOT NULL
    GROUP BY `title`, `version` HAVING COUNT(*) > 1
  ) AS `duplicates`;

ALTER TABLE `terms` ADD CONSTRAINT `uk_terms_title_version` UNIQUE (`title`, `version`);
