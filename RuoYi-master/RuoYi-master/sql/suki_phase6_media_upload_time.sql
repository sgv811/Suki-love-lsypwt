-- 将 suki_media.created_at 的注释同步为该 UUID 最近一次成功上传的时间。
ALTER TABLE suki_media
  MODIFY COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功上传时间（UTC）';
