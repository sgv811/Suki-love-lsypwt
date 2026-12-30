-- MySQL 8 增量升级：Suki 数据库 v9 → v10。
-- 在现有 Suki 数据库中执行。此脚本可重复执行。
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS suki_user_avatar (
  user_id BIGINT NOT NULL COMMENT '头像所属用户',
  revision BIGINT NOT NULL COMMENT '头像版本',
  normal_image MEDIUMBLOB NOT NULL COMMENT '512×512 JPEG',
  thumbnail_image BLOB NOT NULL COMMENT '128×128 JPEG 缩略图',
  PRIMARY KEY (user_id),
  CONSTRAINT fk_suki_avatar_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户头像';

INSERT INTO suki_schema_version (version) VALUES (10)
  ON DUPLICATE KEY UPDATE version = suki_schema_version.version;
