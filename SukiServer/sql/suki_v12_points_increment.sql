-- MySQL 5.7 / 8 增量升级：v11 → v12。已有账号从 0 分起计，旧打卡不回填。
SET NAMES utf8mb4;

SET @suki_points_ddl = IF(
  EXISTS (SELECT 1 FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='suki_user' AND COLUMN_NAME='points'),
  'SELECT 1 WHERE 1=0',
  'ALTER TABLE suki_user ADD COLUMN points BIGINT NOT NULL DEFAULT 0 COMMENT ''账号当前积分余额''');
PREPARE suki_points_stmt FROM @suki_points_ddl;
EXECUTE suki_points_stmt;
DEALLOCATE PREPARE suki_points_stmt;

CREATE TABLE IF NOT EXISTS suki_points_entry (
  id BIGINT NOT NULL AUTO_INCREMENT COMMENT '积分流水ID',
  user_id BIGINT NOT NULL COMMENT '积分所属用户',
  kind VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '打卡、删除扣回或后台发放',
  delta BIGINT NOT NULL COMMENT '积分变动，扣回为负数',
  reason VARCHAR(200) NOT NULL COMMENT '用户可见的积分变动原因',
  check_in_key VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '打卡来源节点',
  admin_id BIGINT NULL COMMENT '发放管理员ID',
  request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '后台发放幂等请求ID',
  created_at DATETIME(3) NOT NULL COMMENT '积分入账时间（UTC）',
  PRIMARY KEY (id),
  KEY idx_suki_points_user (user_id, id),
  KEY idx_suki_points_check_in (user_id, check_in_key, id),
  UNIQUE KEY uk_suki_points_request (user_id, request_id),
  CONSTRAINT fk_suki_points_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户积分流水';

INSERT INTO suki_schema_version (version) VALUES (12)
  ON DUPLICATE KEY UPDATE version=suki_schema_version.version;
