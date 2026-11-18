# Suki 后端底座

基于 RuoYi 4.8.3，使用 Java 17、Spring Boot、Shiro、Thymeleaf、MyBatis 和 MySQL 5.7。

- `ruoyi-admin`：启动入口和管理端页面。
- `ruoyi-framework`：认证、会话、权限、数据源、审计和 Web 基础配置。
- `ruoyi-system`：账号、角色、菜单、部门、岗位、字典、参数和审计数据。
- `ruoyi-common`：通用组件。

## 使用远程测试库启动

数据库默认值位于 `ruoyi-admin/src/main/resources/application-druid.yml`，默认连接 `8.153.179.195:3306/sukitest` 并要求 TLS。开发时可在 IDE 启动 `com.ruoyi.RuoYiApplication`。使用 JAR 启动时，先执行下方构建命令，使资源文件进入 JAR。

```powershell
& 'C:\apache-maven-3.9.16\bin\mvn.cmd' -pl ruoyi-admin -am -DskipTests package
java -jar .\ruoyi-admin\target\ruoyi-admin.jar
```

## 使用本地数据库开发

1. 创建空的 `suki` 数据库，使用 `utf8mb4`，导入[全量初始化 SQL](sql/suki_full_init.sql)。脚本包含 `DROP TABLE IF EXISTS`，只用于初始化空库；初始后台账号为 `lsy`，密码为 `123456`，首次登录后请修改密码。
2. 在项目根目录设置数据库连接并打包。

   ```powershell
   $env:SUKI_DB_URL = 'jdbc:mysql://localhost:3306/suki?characterEncoding=UTF-8&serverTimezone=Asia/Shanghai'
   $env:SUKI_DB_USER = '你的数据库账号'
   $env:SUKI_DB_PASSWORD = '你的数据库密码'
   & 'C:\apache-maven-3.9.16\bin\mvn.cmd' clean package
   java -jar ruoyi-admin/target/ruoyi-admin.jar
   ```

3. 打开 http://localhost:8080/login。初始化账号为 `admin`，初始密码为 `admin123`，首次登录后请修改。

需要调整连接地址、端口或后台文件目录时，分别设置 `SUKI_DB_URL`、`SUKI_PORT` 和 `SUKI_UPLOAD_DIR`。数据库驱动在入口模块显式指定为 Connector/J 8.0.33。

## SukiLog 文件服务

接口定义可直接导入 Apifox，见 [SukiLog OpenAPI 文件](docs/sukilog-media.openapi.yaml)。

安卓端文件接口使用独立的 `SUKI_MEDIA_TOKEN`。它与管理端登录密码、OSS AccessKey 不同。该能力暂用于本地和少量受信任设备之间验证文件通路。情侣绑定、账号隔离、心情同步和视频合成属于后续业务。

`suki.media` 位于 `ruoyi-admin/src/main/resources/application.yml`。在启动 Java 时通过环境变量 `OSS_ACCESS_KEY_SECRET` 提供配对的 Secret，也可在该文件的 `${OSS_ACCESS_KEY_SECRET:}` 中填默认值。把实际的 `token` 填入 Apifox 的 Bearer Token 或安卓连接面板。下列环境变量可覆盖内置默认值。OSS Bucket 设为私有并开启阻止公共访问。AccessKey 来自专用 RAM 用户，权限限制为 `acs:oss:*:*:love-pwt-lsy/sukilog/videos/*` 下的 `oss:PutObject` 和 `oss:GetObject`。

| 变量 | 说明 |
| --- | --- |
| `OSS_BUCKET` | `love-pwt-lsy` |
| `OSS_REGION` | `cn-beijing`（华北 2，北京） |
| `OSS_ENDPOINT` | `https://oss-cn-beijing.aliyuncs.com` |
| `OSS_ACCESS_KEY_ID`、`OSS_ACCESS_KEY_SECRET` | Java 后端的 OSS 凭证 |
| `SUKI_MEDIA_TOKEN` | 文件访问令牌，至少 24 个字符。客户端填同一个值 |

同地域阿里云服务器可用该地域内网 Endpoint，本机开发用外网 Endpoint。反向代理需要转发 `Authorization`，允许 PUT 和 GET，并把请求体限制设为至少 `24m`。公网使用 HTTPS 传输。

- `GET /api/media/status` 返回服务标识、配置状态和请求所带令牌的授权状态。
- `PUT /api/media/videos/{uuid}` 使用原始 `video/mp4` 请求体，带 `Content-Length` 和 `Authorization: Bearer <令牌>`，最大 24 MiB。
- `GET /api/media/videos/{uuid}` 使用相同令牌，返回 MP4 二进制文件。
- OSS 键为 `sukilog/videos/{UUID 前两位}/{UUID}.mp4`。UUID 和内容类型经过校验，上传重试沿用同一个键。

## Swagger 与管理端鉴权

当前接口快照可直接导入 Apifox，见 [Suki 后端 OpenAPI](docs/suki-backend.openapi.json)。

从更新后的源代码启动后，先登录 `http://127.0.0.1:8080/login`，再打开同一浏览器中的 `http://127.0.0.1:8080/swagger-ui/index.html`。可打开 `/v3/api-docs`（JSON）或 `/v3/api-docs.yaml`（YAML），保存文件后导入 Apifox。Swagger 依据 Spring 控制器生成管理端数据接口和 SukiLog 文件接口，文档本身沿用管理端登录保护。

SukiLog 的状态接口可直接查询，上传和下载要求 Bearer Token。RuoYi 管理操作要求登录后的会话 Cookie，且受相应权限控制。通过 Apifox 测试管理端登录时，向 `POST /login` 提交表单字段 `username` 和 `password`。登录返回 `code: 0` 后，后续请求沿用会话 Cookie。

## Suki App 登录与绑定

在目标 MySQL 库执行 [第一阶段增量 SQL](sql/suki_phase1.sql)。新库依次执行基础初始化 SQL 和该增量 SQL。

Java 默认连接 `127.0.0.1:6379` 的 Redis，也可设置 `SUKI_REDIS_HOST`、`SUKI_REDIS_PORT`、`SUKI_REDIS_PASSWORD` 和 `SUKI_REDIS_DATABASE`。部署时为会话 Redis 配置持久化和 `noeviction`。访问令牌默认 3600 秒（1 小时），刷新令牌默认 2592000 秒（30 天），可分别用 `SUKI_ACCESS_SECONDS` 和 `SUKI_REFRESH_SECONDS` 覆盖。

本机未运行 Redis 时，可在 Docker Desktop 启动后执行以下命令。

```powershell
docker run -d --name suki-redis -p 127.0.0.1:6379:6379 -v suki-redis-data:/data redis:7-alpine redis-server --appendonly yes --maxmemory-policy noeviction
```

### 创建 App 账号

安卓用户可在登录页选择「新用户注册」。注册接口接受 `username` 和非空的 `password`，昵称默认为账号，成功返回 201。注册完成后用该账号登录。

如需管理员预建测试账号，编译后在交互式终端运行下方命令，每个账号执行一次。命令提示输入密码并输出独立加盐的哈希。

```powershell
java -cp .\ruoyi-admin\target\classes com.ruoyi.web.controller.suki.SukiPasswords
```

将两次得到的哈希分别填入以下 SQL。账号用 3 到 32 位小写字母、数字、下划线、点或连字符。

```sql
INSERT INTO suki_user (username, password_hash, nickname)
VALUES ('suki_a', '<第一个账号的密码哈希>', '我'),
       ('suki_b', '<第二个账号的密码哈希>', 'Ta');
```

### 接口测试与安卓续期约定

- `GET /api/v1/health` 无需登录。MySQL 和 Redis 均可用时返回 200，任一不可用时返回 503。用于首页的在线状态。
- `POST /api/v1/auth/register` 提交 `username` 和 `password`，创建 App 账号，昵称默认为账号。
- `POST /api/v1/auth/login` 提交 `username` 和 `password`，返回两种令牌和 Unix 秒过期时间。
- `GET /api/v1/auth/me` 使用 `Authorization: Bearer <访问令牌>`，返回当前账号和绑定状态。
- `POST /api/v1/auth/refresh` 提交 `refreshToken` 和本次操作生成的 `requestId`（UUID）。App 在访问令牌剩余少于 60 秒时提前刷新。每个会话只发一个刷新请求。网络超时后的 60 秒内用相同参数重试，成功后一起替换两种令牌。遇到 `ACCESS_INVALID` 时刷新后重试原请求一次，遇到 `REFRESH_INVALID` 时提示重新登录，Redis 或数据库暂时不可用时返回 503。
- `POST /api/v1/auth/logout` 提交当前访问令牌，或在 JSON 中提交刷新令牌，成功返回 204。
- `POST /api/v1/couple/invites` 使用个人访问令牌，传入 `{"code":"0042"}` 生成自定义邀请码，省略 `code` 会随机生成。邀请码有效期 10 分钟，已使用的邀请码失效。
- `POST /api/v1/couple/invites/accept` 用另一个未绑定账号的访问令牌提交同一个四位码。绑定成功后，两人的 `/auth/me` 会返回相同的情侣空间 ID。

## SukiLog 记录同步

第一阶段 SQL 完成后执行 [第二阶段增量 SQL](sql/suki_phase2.sql)。以下接口使用 App 个人访问令牌，并要求账号已绑定情侣空间。接口请求和响应以 [OpenAPI 文档](docs/suki-backend.openapi.json) 为准。

已有数据库还需执行一次 [第三阶段缩略图迁移 SQL](sql/suki_phase3.sql)；新数据库直接使用更新后的第二阶段 SQL 即包含缩略图字段。

| 接口 | 用法 |
| --- | --- |
| `PUT /api/v1/media/videos/{id}` | 客户端生成小写 UUID，发送原始 `video/mp4` 二进制请求体，最大 24 MiB。可用 `X-Video-Duration-Ms` 提交录像时长。同一 UUID 重试时须发送同一个文件。 |
| `PUT /api/v1/media/videos/{id}/thumbnail` | 上传视频首帧 JPEG 缩略图，最大 128 KiB；Android 客户端生成 320 像素宽的小图。 |
| `PUT /api/v1/sukilog/days/{date}/me` | 按情侣空间时区提交 `YYYY-MM-DD` 日期。JSON 提交 `mood`、`note` 和自己已上传的 `mediaId`。同日重复保存更新自己的记录。 |
| `GET /api/v1/sukilog/calendar?month=YYYY-MM` | 返回当月已有记录的日期、作者和心情。 |
| `GET /api/v1/sukilog/days/{date}` | 返回双方当天的记录。双方都提交后，`exportReady` 为 `true`。 |
| `GET /api/v1/media/videos/{id}` | 下载自己的已上传视频或对方已发布的视频。跨空间或未发布给当前账号的视频返回 404。 |

新对象存入 `sukilog/videos/accounts/{userId}/{id}.mp4`。文件读取前检查当前账号和情侣空间权限。现有 `/api/media` 接口仍使用共享文件访问令牌，仅用于文件链路联调，使用独立对象键。安卓端登录后处理账号草稿的上传和原片缓存，双方记录齐全后在手机上合成 MP4。
