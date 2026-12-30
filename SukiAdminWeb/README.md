# Suki Vue 管理端

管理端使用 Vue 3 和 Vite，独立于 [Java API 服务](../SukiServer/README.md)。菜单和列定义在 `src/pages/catalog.js`。可折叠侧栏、统一下拉、表格分页和视频弹窗在 `src/components/`。

## 本地开发

先启动 Java 服务，再在本目录运行以下命令：

```powershell
npm ci
npm run dev
```

访问 `http://127.0.0.1:5173/`，使用 ADMIN 账号登录。Vite 默认将 `/api/` 转发到 `http://127.0.0.1:8080`。Java 服务地址不同时，在启动 Vite 前设置环境变量 `SUKI_API_TARGET`。

应用更新页默认用当前后台站点的地址生成下载链接。需要把链接发给同一局域网的手机时，可在 `.env.development.local` 设置 `VITE_SUKI_DOWNLOAD_ORIGIN=http://你的电脑局域网IPv4:8080`，重启 Vite 后生效。

## 部署

使用 `npm run build` 产生 `dist/`，部署到后台专用域名。该域名的 Nginx 站点在根路径提供静态文件，在 `/api/` 转发 Java 服务。例如：

```nginx
location / {
    root /srv/suki-admin/dist;
    index index.html;
}

location /api/ {
    proxy_pass http://127.0.0.1:8080;
}
```

页面使用哈希导航。登录会话和业务请求走 Java API，媒体在获得短期地址后由浏览器直接读取私有 OSS。前端产物无需放入 Java 服务的资源目录。
