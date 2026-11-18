-- Suki App 第一阶段，适用于 MySQL 5.7。可重复执行。
CREATE TABLE IF NOT EXISTS suki_user (
  user_id BIGINT NOT NULL AUTO_INCREMENT COMMENT 'App 用户ID',
  username VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '小写登录账号',
  password_hash VARCHAR(120) CHARACTER SET ascii NOT NULL COMMENT 'PBKDF2 密码哈希及独立随机盐',
  nickname VARCHAR(64) NOT NULL COMMENT 'App 内显示昵称',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '账号状态（0停用 1启用）',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '账号创建时间',
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_suki_user_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki App 用户账号';

CREATE TABLE IF NOT EXISTS suki_couple (
  couple_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '情侣空间ID',
  time_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Shanghai' COMMENT '日记归档使用的 IANA 时区',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '情侣空间创建时间',
  PRIMARY KEY (couple_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣空间';

CREATE TABLE IF NOT EXISTS suki_couple_member (
  user_id BIGINT NOT NULL COMMENT '空间成员的 App 用户ID',
  couple_id BIGINT NOT NULL COMMENT '成员所在的情侣空间ID',
  member_slot TINYINT NOT NULL COMMENT '成员位置（1邀请方 2接受方）',
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_suki_couple_slot (couple_id, member_slot),
  CONSTRAINT fk_suki_member_user FOREIGN KEY (user_id) REFERENCES suki_user (user_id),
  CONSTRAINT fk_suki_member_couple FOREIGN KEY (couple_id) REFERENCES suki_couple (couple_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣空间成员';

CREATE TABLE IF NOT EXISTS suki_couple_invite (
  code_hash BINARY(32) NOT NULL COMMENT '四位邀请码的 SHA-256 摘要',
  issuer_id BIGINT NOT NULL COMMENT '发起邀请的 App 用户ID',
  expires_at DATETIME NOT NULL COMMENT '邀请码到期时间（UTC）',
  PRIMARY KEY (code_hash),
  UNIQUE KEY uk_suki_invite_issuer (issuer_id),
  CONSTRAINT fk_suki_invite_issuer FOREIGN KEY (issuer_id) REFERENCES suki_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Suki 情侣绑定待使用邀请码';
