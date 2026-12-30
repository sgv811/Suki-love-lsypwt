-- 仅供本地初始化。先在目标库执行 suki_v2_full_init.sql。
-- 首次创建应用管理员的账号和初始密码为 admin / 123456，上线前应先更换密码。
-- 同名账号已存在时保留其密码、角色、昵称及启用状态。
INSERT INTO suki_user (username, role, password_hash, nickname, status)
VALUES ('admin', 'ADMIN', 'pbkdf2-sha256$44e87764f17d84f7069a93b2bf27c932$ec034372d6cd2d03d74e3777b221d22c668c4a016ad2a89de07d635b73696689', 'Admin', 1)
ON DUPLICATE KEY UPDATE username = 'admin';
