-- 为已存在的 Suki 数据库增加视频首帧缩略图对象键；每个数据库执行一次。
ALTER TABLE suki_media
  ADD COLUMN thumbnail_key VARCHAR(220) CHARACTER SET ascii COLLATE ascii_bin NULL
  COMMENT '视频首帧缩略图的私有 OSS 对象键' AFTER object_key;
