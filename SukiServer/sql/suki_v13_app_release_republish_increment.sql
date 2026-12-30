-- MySQL 5.7 / 8 增量升级（v12 → v13）。每次上传保留独立的发布记录和 APK 对象键。
SET NAMES utf8mb4;

SELECT GROUP_CONCAT(CONCAT('DROP INDEX `', REPLACE(INDEX_NAME, '`', '``'), '`') ORDER BY INDEX_NAME SEPARATOR ', ')
INTO @suki_release_drop_unique FROM (
  SELECT INDEX_NAME FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='suki_app_release' AND NON_UNIQUE=0 AND INDEX_NAME<>'PRIMARY'
  GROUP BY INDEX_NAME HAVING COUNT(*)=1 AND MAX(COLUMN_NAME)='version_code'
) version_indexes;
SET @suki_release_ddl = IF(@suki_release_drop_unique IS NULL, 'SELECT 1 WHERE 1=0',
  CONCAT('ALTER TABLE suki_app_release ', @suki_release_drop_unique,
    ', MODIFY COLUMN version_code BIGINT NOT NULL COMMENT ''APK 内部版本号，用于判断更新，允许多次上传'''));
PREPARE suki_release_stmt FROM @suki_release_ddl;
EXECUTE suki_release_stmt;
DEALLOCATE PREPARE suki_release_stmt;

INSERT INTO suki_schema_version (version) VALUES (13)
  ON DUPLICATE KEY UPDATE version=suki_schema_version.version;
