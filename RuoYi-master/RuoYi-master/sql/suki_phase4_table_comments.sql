-- 修复旧数据库中 SukiLog 字段乱码备注，并补充视频首帧缩略图对象键。
SET NAMES utf8mb4;

ALTER TABLE suki_log_entry
  MODIFY COLUMN couple_id BIGINT NOT NULL COMMENT '记录所属情侣空间ID',
  MODIFY COLUMN user_id BIGINT NOT NULL COMMENT '记录作者的 App 用户ID',
  MODIFY COLUMN log_date DATE NOT NULL COMMENT '按情侣空间时区计算的记录日期',
  MODIFY COLUMN mood VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '心情（Love心动 Happy开心 Sad伤心 Calm平静 Irritated烦躁 Tired心累 Angry生气 Excited兴奋）',
  MODIFY COLUMN note VARCHAR(500) NOT NULL DEFAULT '' COMMENT '随心情保存的文字',
  MODIFY COLUMN media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '关联的已上传视频 UUID',
  MODIFY COLUMN updated_at DATETIME(3) NOT NULL COMMENT '记录最后更新时间（UTC）';

ALTER TABLE suki_media
  MODIFY COLUMN media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端生成的上传 UUID',
  MODIFY COLUMN couple_id BIGINT NOT NULL COMMENT '上传时所属情侣空间ID',
  MODIFY COLUMN owner_id BIGINT NOT NULL COMMENT '视频上传者的 App 用户ID',
  MODIFY COLUMN object_key VARCHAR(180) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '私有 OSS 视频对象键',
  ADD COLUMN thumbnail_key VARCHAR(220) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '视频首帧缩略图的私有 OSS 对象键' AFTER object_key,
  MODIFY COLUMN content_hash BINARY(32) NOT NULL COMMENT '视频内容的 SHA-256 摘要',
  MODIFY COLUMN size_bytes INT UNSIGNED NOT NULL COMMENT '视频文件字节数',
  MODIFY COLUMN duration_ms INT UNSIGNED NULL DEFAULT NULL COMMENT '客户端报告的录像时长（毫秒）',
  MODIFY COLUMN status TINYINT NOT NULL DEFAULT 0 COMMENT '上传状态（0待完成 1已写入OSS）',
  MODIFY COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功上传时间（UTC）';
