# Suki 后端部署与升级

运行环境为 Java 17、MySQL 和私有阿里云 OSS。Android 使用 `/api/v1`，管理端使用 `/api/admin/auth` 下的 login、refresh、logout 和 me。注册用户默认是 ADMIN。后台登录要求账号已启用且角色为 ADMIN。开放 App 注册时，完成注册的用户也具备后台登录资格。

## 数据库

MySQL 5.7 新部署可在宝塔选中目标空库后导入 `sql/suki_v2_mysql57_init.sql`，直接建立版本 13 的表结构和初始化记录。

通用空库初始化和已有 Suki 库升级使用 `sql/suki_v2_full_init.sql`。已有库先做完整备份并在副本验证，升级时暂停业务写入，用 mysql 客户端选中目标数据库再执行脚本。版本 9 新增情侣空间共享背景表，保存首页和情侣空间各自的当前版本与裁剪图片。原账号、角色、密码哈希、OSS 对象引用和应用发布历史均保留，旧小时节点按原拍摄归档规则转换为自然日布局。

MySQL 8 已升级到版本 9 的数据库可执行 `sql/suki_v10_mysql8_increment.sql` 新增用户头像表和版本 10 记录。

MySQL 5.7 或 8 已升级到版本 10 的数据库，可在暂停业务写入后执行 `sql/suki_v11_check_in_stats_increment.sql`。版本 11 从现有视频回填 `suki_log_check_in_stats`，每个情侣空间一行，保存邀请方、接受方的累计条数和共同打卡天数。完成升级后启动新版后端。

已升级到版本 11 的数据库可执行 `sql/suki_v12_points_increment.sql`，为账号新增积分余额和积分流水。已有账号余额从 0 开始，旧视频不回填积分。

已升级到版本 12 的数据库在部署新版服务端前执行 `sql/suki_v13_app_release_republish_increment.sql`，移除 APK 内部版本号的唯一索引。已有记录、当前发布状态和 OSS 对象键均保留。

```sql
source sql/suki_v2_full_init.sql
SELECT version, applied_at FROM suki_schema_version ORDER BY version;
SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'suki\\_%' AND COLUMN_COMMENT = '';
```

本地需要初始化应用管理员时，执行 `source sql/seed_dev_admin.sql`。首次创建的账号为 `admin`，初始密码为 `123456`；已有同名账号保持原样。该账号与 MySQL 连接账号独立。

## 启动

设置 SPRING_PROFILES_ACTIVE=prod，以及 SUKI_DB_URL、SUKI_DB_USER、SUKI_DB_PASSWORD、SUKI_JWT_SECRET（至少 32 字节的随机密钥）。迁移已有会话时沿用原服务的 JWT 密钥。OSS 连接参数和媒体限制位于 `src/main/resources/application-dev.yml` 和 `src/main/resources/application-prod.yml` 的 `suki.media` 下。Spring 按启动环境加载配置，显式设置的 `OSS_*` 环境变量优先。使用 `mvn package` 构建，通过 `java -Xms128m -Xmx384m -jar target/suki-server-2.0.0.jar` 启动。2 核 / 2 GiB 的初始配置为 5 个数据库连接、32 个 Tomcat 工作线程和最多 2 个同时上传。上线前在同规格机器用照片、视频并发上传记录进程 RSS、响应时间和 MySQL 内存占用，再调整堆或连接池。


## 管理后台

管理页面位于独立的 [SukiAdminWeb](../SukiAdminWeb/README.md) Vue 项目，可从后台专用站点的根路径访问。使用已授权的 ADMIN 账号登录。概览和列表通过受后台 JWT 保护的接口读取 MySQL。媒体表格和日历通过管理员接口签发的地址直读私有 OSS。

后台分页接口为 `GET /api/admin/records/{view}`，接收 `page`、`size`、`q` 和该列表支持的筛选项。

Vue 后台通过 `/api/admin/auth/browser` 登录、恢复会话和退出。生产后台使用 HTTPS，反向代理在同一个域名转发 `/api/`。管理员刷新 Cookie 默认在最后一次续期后 60 天到期，可通过 `SUKI_ADMIN_REFRESH_SECONDS` 修改。业务 API 继续使用访问 JWT，默认有效期为 1 小时。

## 安卓自用版更新

部署服务端和管理后台前应用数据库迁移版本 7。需要新版的手机先通过现有方式安装一份包含「检查更新」入口、与已安装应用同签名的包，后续即可在应用里更新。

- 本地默认的 `dev` 环境允许所有管理员管理应用更新。部署到 `prod` 环境时，在 Java 服务环境设置 `SUKI_UPDATE_PUBLISHER_USER_ID` 为指定发布账号的后台用户 ID。
- APK 保存在已有私有 OSS 的 `app-updates/` 下，服务账号需要该前缀的写入、查询和读取权限。OSS 公网端点须使用 HTTPS。服务端只保存上传的原文件、文件大小、SHA-256 和发布信息。
- dev 和 prod 的 APK 直连默认使用 `https://apk.lsypwt.xyz`。原下载接口在每次下载时签发 5 分钟有效的链接并返回 302。可通过 Java 进程环境变量 `SUKI_APK_DOWNLOAD_ENDPOINT` 改用另一个已绑定到同一私有 Bucket 的自定义 HTTPS 域名，或显式设为空字符串以恢复后端流式下载。更改环境变量后重启 Java 服务。
- 后台浏览器使用 `POST /api/admin/app-updates/direct-upload` 申请临时上传地址，直接向 OSS 执行 PUT，然后调用 `POST /api/admin/app-updates/direct-upload/{id}/complete`。后端确认文件大小，将临时对象复制到正式存储路径，读取正式对象计算 SHA-256，最后保存草稿。确认上传使用当前 Java 进程的临时会话，期间重启服务需重新发起上传。旧版后台仍可调用原 multipart 接口。
- 在该 Bucket 的跨域设置添加管理后台网页的完整 Origin（协议、域名和非默认端口），允许 `PUT` 和 `Content-Type` 请求头。服务账号需能读、写和删除 `app-updates/` 下的对象。建议为 `app-updates/staging/` 单独加一条一天后清理的生命周期规则，以清理中断的上传。保留现有 `/api/` 转发，并为确认接口留出足够的响应超时。
- 在后台「应用更新」选择签名 APK，填写打包时使用的版本名称、内部版本号和更新说明，保存草稿后点击「发布」。应用内更新会核对安装包的内容和签名。检查和下载接口公开，撤回后该版本的链接停止接受新的下载请求。
- 每次上传生成独立的安装包记录，允许重复使用内部版本号。历史和撤回记录可重新发布为当前版本，继续使用原 OSS 安装包。手机仅在已安装的内部版本号低于当前 APK 时收到应用内更新。

## SukiLog 拍摄时间线

拍摄时间按情侣空间时区计算。24 小时模式覆盖当天 00:00 到次日 00:00，节点为 00:00 到 23:00。时间段模式仍覆盖 06:00 到次日 05:59。切换在第二天生效，换为 24 小时在 00:00 生效，换为时间段在 06:00 生效。切换日有两种节点时，使用当时生效的规则，并在当天时间线上保留两类节点。

现有时间线数据库执行 `sql/suki_v2_full_init.sql` 后再部署 Java、Vue 和 Android。升级将原 24 小时视频归到拍摄所在的自然日和实际小时，保留视频、文字、版本及 OSS 引用。六个时间段和原每日记录继续使用原归档。服务端仍能接收按旧规则保存的本地草稿。

| 接口 | 用途 |
|---|---|
| `GET /api/v2/sukilog/timeline` | 当前日志日、模式、节点、时区和待生效安排 |
| `PUT /api/v2/sukilog/timeline` | 提交 `{"mode":"HOURLY"}` 或 `{"mode":"PERIODS"}`。返回待生效的准确时间，选回当前模式取消安排 |
| `GET /api/v2/sukilog/days/{date}` | 当日模式、节点定义及双方向各节点发布的视频 |
| `GET /api/v2/sukilog/calendar?month=YYYY-MM` | 每个有记录日期的总数，包括原每日记录 |
| `PUT /api/v2/sukilog/days/{date}/slots/{slot}/me` | 提交 `capturedAt`、`mood`、`note`、`mediaId`、`revision` 和 `layoutVersion: 2`。节点使用按日接口返回的编号，首次发布使用版本 0 |

`capturedAt` 为开始录制时的 ISO 8601 时间。视频先通过原私有 OSS 上传接口确认，再提交节点记录。返回 `TIMELINE_VERSION_CONFLICT` 时保留草稿，刷新记录后由用户确认替换。管理员使用 `/api/admin/diary/calendar`、`/day` 和 `/timeline` 查看。

在 IntelliJ IDEA 中以本目录的 `pom.xml` 为 Maven 项目打开。Project SDK 和 Maven Runner JRE 使用 JDK 17。若 Java Compiler 的模块级目标显示旧值，将 `suki-server` 的 Target bytecode version 设为 17，再重新加载 Maven 项目。

## OSS 视频直传与直读

- 私有桶的 `OSS_ENDPOINT` 用于服务端查询对象和复制对象。客户端上传使用 `OSS_PUBLIC_ENDPOINT`，默认按桶所在地域推导公网 HTTPS Endpoint。读取默认也用该地址。需要浏览器内嵌播放时，`OSS_PLAYBACK_ENDPOINT` 可指定已绑定桶并启用 HTTPS 的自定义域名。阿里云默认域名在部分桶上会强制附件下载。
- Android 上传前通过 JWT 申请单对象 PUT 地址，有效期 10 分钟。上传成功后调用确认接口。Java 查询 OSS 对象元数据，读取少量文件头或尾字节并校验格式，通过 OSS 桶内复制把对象转为正式文件，然后更新数据库。Android 收到确认后提交日记记录。同一视频 ID 的重试会校验预留的文件大小和 SHA-256。签名请求中的 Content-MD5 由 OSS 检查，用于文件传输完整性。
- 客户端获得的 GET 地址有效期为 15 分钟。管理员登录后的媒体表格按页批量申请预览地址，点击播放时单独申请视频地址。权限变更会影响下一次签发，已发出的地址在有效期内仍可访问。现有 Android 版本可继续使用原媒体接口，新版本走直连流程。
- 为 `sukilog/staging/` 设置生命周期规则，例如 1 天后过期，清理中断、重试和已完成上传的临时对象。启用版本控制时，同时配置该前缀下旧版本的过期规则。确认服务的 OSS 凭据可读上传暂存对象、复制到正式对象及读取已确认文件。存量对象继续使用原有对象键。
