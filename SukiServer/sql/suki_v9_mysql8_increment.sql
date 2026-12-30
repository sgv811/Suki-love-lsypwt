-- MySQL 8 增量升级：Suki 数据库 v8 → v9。
-- 先选中现有的 Suki 数据库再执行。此脚本可重复执行。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS suki_couple_background (
  couple_id BIGINT NOT NULL COMMENT '情侣空间ID',
  target VARCHAR(8) NOT NULL COMMENT 'home 首页，space 情侣空间',
  revision BIGINT NOT NULL COMMENT '当前版本，重置默认背景也递增',
  image MEDIUMBLOB NULL COMMENT '裁剪后的 JPEG，NULL 表示恢复默认',
  PRIMARY KEY (couple_id, target),
  CONSTRAINT fk_suki_background_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='情侣空间共享背景';

INSERT INTO suki_schema_version (version) VALUES (9)
  ON DUPLICATE KEY UPDATE version = suki_schema_version.version;
