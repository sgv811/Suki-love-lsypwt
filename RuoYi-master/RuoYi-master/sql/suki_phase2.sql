-- 在 suki_phase1.sql 后执行，适用于 MySQL 5.7。
CREATE TABLE IF NOT EXISTS suki_media (
  media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端生成的上传 UUID',
  couple_id BIGINT NOT NULL COMMENT '上传时所属情侣空间ID',
  owner_id BIGINT NOT NULL COMMENT '视频上传者的 App 用户ID',
  object_key VARCHAR(180) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '私有 OSS 视频对象键',
  thumbnail_key VARCHAR(220) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '视频首帧缩略图的私有 OSS 对象键',
  content_hash BINARY(32) NOT NULL COMMENT '视频内容的 SHA-256 摘要',
  size_bytes INT UNSIGNED NOT NULL COMMENT '视频文件字节数',
  duration_ms INT UNSIGNED NULL COMMENT '客户端报告的录像时长（毫秒）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '上传状态（0待完成 1已写入OSS）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功上传时间（UTC）',
  PRIMARY KEY (media_id),
  KEY idx_suki_media_owner (owner_id),
  CONSTRAINT fk_suki_media_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id),
  CONSTRAINT fk_suki_media_owner FOREIGN KEY (owner_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 私有视频';

CREATE TABLE IF NOT EXISTS suki_log_entry (
  couple_id BIGINT NOT NULL COMMENT '记录所属情侣空间ID',
  user_id BIGINT NOT NULL COMMENT '记录作者的 App 用户ID',
  log_date DATE NOT NULL COMMENT '按情侣空间时区计算的记录日期',
  mood VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '心情（Love心动 Happy开心 Sad伤心 Calm平静 Irritated烦躁 Tired心累 Angry生气 Excited兴奋）',
  note VARCHAR(500) NOT NULL DEFAULT '' COMMENT '随心情保存的文字',
  media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '关联的已上传视频 UUID',
  updated_at DATETIME(3) NOT NULL COMMENT '记录最后更新时间（UTC）',
  PRIMARY KEY (couple_id, user_id, log_date),
  KEY idx_suki_log_month (couple_id, log_date, user_id),
  KEY idx_suki_log_media (media_id),
  CONSTRAINT fk_suki_log_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id),
  CONSTRAINT fk_suki_log_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id),
  CONSTRAINT fk_suki_log_media FOREIGN KEY (media_id) REFERENCES suki_media (media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 每日心情和视频记录';
