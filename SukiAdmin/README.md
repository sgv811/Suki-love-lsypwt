# Suki 管理后台

Vue 3 和 Vite 源码位于本目录。默认代理到本机 Java 后端 `http://127.0.0.1:8080`。

1. 用 IDE 启动新版 Java 后端，沿用项目中现有的 MySQL、Redis 和 OSS 配置。
2. 在本目录运行 `npm.cmd run dev`。首次初始化依赖时运行 `npm.cmd install`。
3. 打开 [Suki 后台](http://127.0.0.1:4173)，使用若依超级管理员账号登录。后端地址不同时，在运行 Vite 的 PowerShell 先设置 `$env:SUKI_ADMIN_BACKEND='http://你的后端地址:8080'`。

| 页面 | 功能 |
| --- | --- |
| 工作台 | App 用户、情侣空间、日记和视频总量，Java、MySQL 和 Redis 状态 |
| SukiLog 业务 | App 账号、绑定和上传数据。日记支持新增、编辑、删除。已完成上传的视频支持下载 |
| 数据表 | 当前库中已初始化的项目表、SQL 字段备注和分页数据 |
| 服务器监控 | CPU、系统内存、JVM、磁盘、服务启动时间，以及 MySQL、Redis 实际探测 |
| 系统管理 | 系统参数、岗位、字典可在 Vue 中管理。账号、权限、部门、会话和审计的完整操作走现有若依页面 |
| OSS 文件 | 使用独立文件令牌测试连接和 MP4 上传下载 |
| 接口文档 | 查看运行中后端的 OpenAPI 定义，跳转 Swagger UI 或下载 JSON |

日记新增与编辑只能关联已上传且属于对应情侣成员的视频。删除日记保留视频文件。数据库表目录隐藏密码、邀请码摘要、会话正文及内部 OSS 对象键。关联表和审计表可分页查询，涉及账号、角色及菜单关联的写操作通过若依原有业务页面完成。

## 前端结构

- `src/pages/` 按后台菜单拆分页面，`src/router/` 保存菜单路由定义，`src/composables/` 放可复用的页面状态逻辑。
- `src/api/` 集中处理 HTTP、后台资源 API、认证及若依兼容接口；页面不直接拼接请求和处理响应。
- `TableData.vue` 负责可复用的数据表格与编辑交互，分页请求状态由 `usePagedTable` 管理。

Suki 日记使用资源式接口：`POST /api/admin/logs` 新增、`PUT /api/admin/logs` 更新、`DELETE /api/admin/logs/{coupleId}/{userId}/{logDate}` 删除。读取使用 GET 与分页查询参数。若依自带管理页面仍使用若依现有接口，以保持兼容。
