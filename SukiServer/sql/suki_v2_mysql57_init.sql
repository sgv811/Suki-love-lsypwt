-- Suki 后端 MySQL 5.7 空库初始化（结构版本 13）。
-- 先在宝塔创建并选中目标空库，再导入此文件。
-- 已有 Suki 数据库升级时，备份后使用 suki_v2_full_init.sql。
SET NAMES utf8mb4;
SET time_zone = '+00:00';

CREATE TABLE suki_user (
  user_id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'App 用户ID',
  username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '小写登录账号',
  `role` ENUM('USER','ADMIN') NOT NULL DEFAULT 'ADMIN' COMMENT '后台角色：USER 普通用户，ADMIN 管理员',
  password_hash VARCHAR(120) CHARACTER SET ascii NOT NULL COMMENT 'PBKDF2 密码哈希及独立随机盐',
  nickname VARCHAR(64) NOT NULL COMMENT 'App 内显示昵称',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '账号状态（0停用 1启用）',
  points BIGINT NOT NULL DEFAULT 0 COMMENT '账号当前积分余额',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '账号创建时间',
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_suki_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki App 用户账号';

CREATE TABLE suki_points_entry (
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

CREATE TABLE suki_user_avatar (
  user_id BIGINT NOT NULL COMMENT '头像所属用户',
  revision BIGINT NOT NULL COMMENT '头像版本',
  normal_image MEDIUMBLOB NOT NULL COMMENT '512×512 JPEG',
  thumbnail_image BLOB NOT NULL COMMENT '128×128 JPEG 缩略图',
  PRIMARY KEY (user_id),
  CONSTRAINT fk_suki_avatar_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户头像';

CREATE TABLE suki_couple (
  couple_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '情侣空间ID',
  time_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai' COMMENT '日记归档使用的 IANA 时区',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '情侣空间创建时间',
  PRIMARY KEY (couple_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣空间';

CREATE TABLE suki_couple_background (
  couple_id BIGINT NOT NULL COMMENT '情侣空间ID',
  target VARCHAR(8) NOT NULL COMMENT 'home 首页，space 情侣空间',
  revision BIGINT NOT NULL COMMENT '当前版本，重置默认背景也递增',
  image MEDIUMBLOB NULL COMMENT '裁剪后的 JPEG，NULL 表示恢复默认',
  PRIMARY KEY (couple_id, target),
  CONSTRAINT fk_suki_background_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='情侣空间共享背景';

CREATE TABLE suki_couple_member (
  user_id BIGINT NOT NULL COMMENT '空间成员的 App 用户ID',
  couple_id BIGINT NOT NULL COMMENT '成员所在的情侣空间ID',
  member_slot TINYINT NOT NULL COMMENT '成员位置（1邀请方 2接受方）',
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_suki_couple_slot (couple_id, member_slot),
  CONSTRAINT fk_suki_member_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id),
  CONSTRAINT fk_suki_member_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣空间成员';

CREATE TABLE suki_log_check_in_stats (
  couple_id BIGINT NOT NULL COMMENT '情侣空间ID',
  member1_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '邀请方现有打卡视频条数',
  member2_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '接受方现有打卡视频条数',
  shared_days BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '双方均有打卡记录的归档日期数',
  PRIMARY KEY (couple_id),
  CONSTRAINT fk_suki_check_in_stats_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 情侣空间累计打卡统计';

CREATE TABLE suki_couple_invite (
  code_hash BINARY(32) NOT NULL COMMENT '四位邀请码的 SHA-256 摘要',
  issuer_id BIGINT NOT NULL COMMENT '发起邀请的 App 用户ID',
  expires_at DATETIME NOT NULL COMMENT '邀请码到期时间（UTC）',
  PRIMARY KEY (code_hash),
  UNIQUE KEY uk_suki_invite_issuer (issuer_id),
  CONSTRAINT fk_suki_invite_issuer FOREIGN KEY (issuer_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣绑定待使用邀请码';

CREATE TABLE suki_media (
  media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '客户端生成的上传 UUID',
  couple_id BIGINT NOT NULL COMMENT '上传时所属情侣空间ID',
  owner_id BIGINT NOT NULL COMMENT '视频上传者的 App 用户ID',
  object_key VARCHAR(180) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '私有 OSS 视频对象键',
  thumbnail_key VARCHAR(220) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '视频首帧缩略图的私有 OSS 对象键',
  content_hash BINARY(32) NOT NULL COMMENT '视频内容的 SHA-256 摘要',
  size_bytes INT UNSIGNED NOT NULL COMMENT '视频文件字节数',
  duration_ms INT UNSIGNED NULL DEFAULT NULL COMMENT '客户端报告的录像时长（毫秒）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '上传状态（0待完成 1已写入OSS）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功上传时间（UTC）',
  PRIMARY KEY (media_id),
  KEY idx_suki_media_owner (owner_id),
  CONSTRAINT fk_suki_media_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id),
  CONSTRAINT fk_suki_media_owner FOREIGN KEY (owner_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 私有视频';

CREATE TABLE suki_log_entry (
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

CREATE TABLE suki_album (
  album_id CHAR(36) NOT NULL COMMENT '相册 UUID',
  couple_id BIGINT NOT NULL COMMENT '所属情侣空间 ID',
  name VARCHAR(80) NOT NULL COMMENT '相册名称',
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '相册创建时间',
  PRIMARY KEY (album_id),
  KEY idx_suki_album_couple (couple_id, created_at),
  CONSTRAINT fk_suki_album_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 恋爱相册';

CREATE TABLE suki_album_photo (
  photo_id CHAR(36) NOT NULL COMMENT '客户端生成的照片 UUID，同一照片重试使用同一 ID',
  album_id CHAR(36) NOT NULL COMMENT '所属相册 UUID',
  uploader_id BIGINT NOT NULL COMMENT '上传照片的 App 用户 ID',
  capture_date DATE NOT NULL COMMENT '用于相册排序分组的拍摄日期',
  uploaded_at DATETIME(6) NULL COMMENT '照片上传完成的 UTC 时间',
  size_bytes INT NOT NULL COMMENT 'JPEG 文件大小，单位字节',
  content_sha256 CHAR(64) NOT NULL COMMENT 'JPEG 文件 SHA-256 摘要，用于核对重复上传',
  object_key VARCHAR(200) NOT NULL COMMENT '阿里云 OSS 私有对象键',
  thumbnail_key VARCHAR(200) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '阿里云 OSS 私有缩略图对象键，空值表示待生成',
  thumbnail_retry_at DATETIME(6) NOT NULL DEFAULT '1970-01-01 00:00:00' COMMENT '下次可尝试生成缩略图的 UTC 时间',
  upload_retry_at DATETIME(6) NOT NULL DEFAULT '1970-01-01 00:00:00' COMMENT '上传预占下次允许重试的 UTC 时间',
  state TINYINT NOT NULL COMMENT '照片状态：0 上传预占，1 可见，2 待删除',
  updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT '最近状态更新时间，用于重试和回收',
  PRIMARY KEY (photo_id),
  KEY idx_suki_photo_album (album_id, state, capture_date, uploaded_at, photo_id),
  KEY idx_suki_photo_cleanup (state, updated_at),
  KEY idx_suki_photo_thumbnail (state, thumbnail_key, thumbnail_retry_at, photo_id),
  CONSTRAINT fk_suki_photo_album FOREIGN KEY (album_id) REFERENCES suki_album (album_id),
  CONSTRAINT fk_suki_photo_uploader FOREIGN KEY (uploader_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 相册照片与 OSS 清理状态';

CREATE TABLE suki_album_object_cleanup (
  object_key VARCHAR(200) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '待清理的私有 OSS 对象键',
  cleanup_at DATETIME(6) NOT NULL COMMENT '允许下次尝试清理的 UTC 时间',
  PRIMARY KEY (object_key),
  KEY idx_suki_album_object_cleanup_at (cleanup_at, object_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='相册未采用对象与已删除照片的持久化清理队列';

CREATE TABLE suki_auth_session (
  session_id            CHAR(36)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '认证会话UUID，同时作为访问令牌sid与刷新令牌前缀',
  user_id               BIGINT      NOT NULL COMMENT '会话所属的App用户ID',
  purpose ENUM('APP','ADMIN') NOT NULL DEFAULT 'APP' COMMENT '会话用途：APP 安卓客户端，ADMIN 管理后台',
  refresh_hash          CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '当前刷新令牌的SHA-256十六进制摘要，不保存明文',
  previous_refresh_hash CHAR(64)    CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL COMMENT '上一次轮换前的刷新令牌摘要，用于60秒内同requestId重放识别',
  rotation_request_id   CHAR(36)    CHARACTER SET ascii COLLATE ascii_bin NULL DEFAULT NULL COMMENT '最近一次成功轮换的请求UUID，用于幂等重放判定',
  rotation_key          CHAR(43)    CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '刷新令牌派生用HMAC-SHA256密钥（Base64URL编码32字节），服务端机密',
  rotation_until        BIGINT      NULL DEFAULT NULL COMMENT '重放窗口截止时间（UTC Unix秒），超过后同requestId重试视为会话失效',
  access_expires_at     BIGINT      NOT NULL COMMENT '最近一次签发的访问令牌到期时间（UTC Unix秒），重放时复用',
  refresh_expires_at    BIGINT      NOT NULL COMMENT '当前刷新令牌到期时间（UTC Unix秒），决定会话可存活时长',
  revoked               TINYINT     NOT NULL DEFAULT 0 COMMENT '会话吊销标记（0正常 1已吊销，退出登录或判定失效时置1）',
  created_at            DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '会话创建时间（UTC）',
  last_used_at          DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最近一次登录或轮换成功时间（UTC）',
  PRIMARY KEY (session_id),
  KEY idx_suki_auth_session_user (user_id),
  KEY idx_suki_auth_session_expiry (refresh_expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki App JWT认证会话与刷新令牌轮换状态';
CREATE TABLE suki_schema_version (
  version INT NOT NULL PRIMARY KEY COMMENT '已应用的数据库结构版本号',
  applied_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '该版本首次应用的时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 数据库已应用的结构版本';
-- Version 5: time slots are stored separately from the original daily records.
CREATE TABLE suki_log_timeline_mode (
  couple_id BIGINT NOT NULL COMMENT '设置拍摄模式的情侣空间 ID',
  effective_log_date DATE NOT NULL COMMENT '模式开始生效的记录日期，按情侣空间时区计算',
  mode ENUM('HOURLY','PERIODS') NOT NULL COMMENT '拍摄模式：HOURLY 每小时，PERIODS 六时段',
  changed_by BIGINT NOT NULL COMMENT '设置此模式的 App 用户 ID',
  updated_at DATETIME(3) NOT NULL COMMENT '模式设置最后更新时间（UTC）',
  PRIMARY KEY (couple_id, effective_log_date),
  CONSTRAINT fk_timeline_mode_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id),
  CONSTRAINT fk_timeline_mode_user FOREIGN KEY (changed_by) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 拍摄时间线模式历史';

CREATE TABLE suki_log_timeline_entry (
  couple_id BIGINT NOT NULL COMMENT '记录所属情侣空间 ID',
  log_date DATE NOT NULL COMMENT '节点所属记录日期，按情侣空间本地时区和模式边界归档',
  slot_index TINYINT UNSIGNED NOT NULL COMMENT '模式内节点序号：每小时 0 至 23，六时段 0 至 5',
  user_id BIGINT NOT NULL COMMENT '拍摄并提交此节点的 App 用户 ID',
  mode ENUM('HOURLY','PERIODS') NOT NULL COMMENT '记录采用的模式：HOURLY 每小时，PERIODS 六时段',
  captured_at DATETIME(3) NOT NULL COMMENT '视频实际拍摄时间（UTC）',
  mood VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '心情枚举代码，与 App 的心情选项对应',
  note VARCHAR(500) NOT NULL DEFAULT '' COMMENT '随视频记录保存的文字',
  media_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '关联的已上传视频 UUID',
  revision BIGINT NOT NULL COMMENT '记录修订号，用于检测并发替换',
  updated_at DATETIME(3) NOT NULL COMMENT '节点最后一次更新时间（UTC）',
  layout_version TINYINT UNSIGNED NOT NULL DEFAULT 2 COMMENT '节点归档版本：1 旧布局，2 自然日小时布局',
  PRIMARY KEY (couple_id, log_date, slot_index, user_id, mode),
  KEY idx_timeline_media (media_id, couple_id, user_id),
  KEY idx_timeline_date (log_date, updated_at),
  CONSTRAINT fk_timeline_entry_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id),
  CONSTRAINT fk_timeline_entry_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id),
  CONSTRAINT fk_timeline_entry_media FOREIGN KEY (media_id) REFERENCES suki_media (media_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SukiLog 分时段视频记录';

-- Version 7: manually published Android packages.
CREATE TABLE suki_app_release (
  id CHAR(36) NOT NULL PRIMARY KEY COMMENT '版本草稿和下载链接共用的发布 UUID',
  version_code BIGINT NOT NULL COMMENT 'APK 内部版本号，用于判断更新，允许多次上传',
  version_name VARCHAR(100) NOT NULL COMMENT 'APK 内面向用户显示的版本名称',
  min_sdk INT NOT NULL COMMENT 'APK 要求的最低 Android API 级别',
  size_bytes BIGINT NOT NULL COMMENT 'APK 文件大小，单位字节',
  sha256 CHAR(64) NOT NULL COMMENT 'APK 文件的 SHA-256 十六进制摘要',
  signer_sha256 CHAR(64) NOT NULL COMMENT 'APK 签名证书的 SHA-256 十六进制指纹',
  object_key VARCHAR(255) NOT NULL COMMENT '私有 OSS 安装包对象键',
  notes TEXT NOT NULL COMMENT '向用户展示的更新说明，未填写的草稿可为空字符串',
  uploader_id BIGINT NOT NULL COMMENT '上传安装包的后台账号对应 App 用户 ID',
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '安装包草稿创建时间（UTC）',
  published_at DATETIME(3) NULL COMMENT '首次发布时间（UTC），未发布时为空',
  withdrawn_at DATETIME(3) NULL COMMENT '撤回时间（UTC），未撤回时为空'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 安卓安装包草稿与发布历史';

CREATE TABLE suki_app_release_pointer (
  id TINYINT UNSIGNED NOT NULL PRIMARY KEY COMMENT '全局发布状态行主键，固定为 1',
  current_release_id CHAR(36) NULL COMMENT '当前公开下载的发布 UUID，无发布时为空',
  highest_version_code BIGINT NOT NULL DEFAULT 0 COMMENT '历史最高已发布内部版本号，撤回后仍保留'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 安卓当前发布与历史版本上限';

START TRANSACTION;
INSERT INTO suki_app_release_pointer (id) VALUES (1);
INSERT INTO suki_schema_version (version) VALUES (3), (4), (5), (6), (7), (8), (9), (10), (11), (12), (13);
COMMIT;
