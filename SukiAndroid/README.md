# Suki Android

原生安卓端，使用 Kotlin、Jetpack Compose 和 CameraX。最低版本为 Android 8.0（API 26），当前使用 SDK 35 编译，targetSdk 为 35，可安装在 Android 16 上。状态栏和导航栏由 Android 系统绘制，页面通过系统 insets 避让开孔和系统栏。

## 打开与构建

在 Android Studio 中打开此目录。Gradle JDK 选择 JDK 17，SDK Manager 中需要 Android SDK Platform 35。也可以在项目目录运行：

```powershell
.\gradlew.bat :app:assembleDebug
```

调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

手机开启 USB 调试并授权后，运行 `adb devices` 确认状态为 `device`，再用 `.\gradlew.bat :app:installDebug` 安装。已有 APK 时，也可以直接运行 `adb install -r .\app\build\outputs\apk\debug\app-debug.apk`。

## 在 Android Studio 里看页面

- 打开 `app/src/main/java/com/suki/diary/` 下对应的页面文件，点编辑器右上的 **Split** 或 **Design**。首页、情侣空间和叨叨在 `HomeScreens.kt`，SukiLog、日历、心情、下载分享和设置在 `LogScreens.kt`，小 Suki 档案和名片在 `PetScreens.kt`，拍摄和后端连接在各自的 `CaptureScreen.kt`、`MediaConnectionPanel.kt`。预览函数靠近文件底部。需要试选心情或展开日历时，点预览卡片的 **Interactive Mode**。
- 拍摄预览用占位画面，下载分享使用示例记录，后端连接使用模拟响应。
- 需要实际导航或播放时，在 **Device Manager** 创建模拟器，点 **Run**。在 **File → Settings → Editor → Live Edit** 选择 **Manual on Save**，支持的 Compose 界面修改保存后会推到运行中的 App。改资源、依赖或函数签名时再次点运行。


## 试用流程

1. 启动最新版 Java 后端，确保连到 Redis、MySQL 与阿里云 OSS。未登录时点击首页功能会先打开登录页。两台手机填写相同的后端地址，也可以从首页下拉设置。内网可用 HTTP，公网地址使用 HTTPS。
2. 两台手机分别选择「新用户注册」，填写不同账号和密码，默认昵称为账号。注册后分别登录。未绑定时点击首页「我 / Ta」、情侣空间或 SukiLog，会弹出绑定提示。第一台生成四位绑定码，第二台输入并点「接受绑定」。绑定成功后会进入原先选中的功能。
3. 两台手机各自进入 SukiLog，点击拍摄，录像满 3 秒自动结束，然后保存心情。已有记录可以从「⋯」重试同步或保存到相册。进入页面、回到前台、切换日期时获取记录。点开月历并切换月份可查看历史心情。
4. 双方当天记录齐全后，点顶部下载入口。点画面可播放整个视频拼图，点「导出 MP4」可保存到系统相册的 SukiLog 目录。拼图上方是自己的视频，中间是小 Suki 占位，下方是对方的视频。两段视频同时开始，成片时长 3 秒。

## 每日提醒

- 设置页的「系统通知提醒」为本机每日提醒，用户可单独开关并选择时间；Android 13 及以上系统会在开启时请求通知权限。提醒只在已登录并绑定情侣空间、且当天还没有自己的记录时显示。

手机和电脑在同一局域网时，在手机填写电脑的内网地址，例如 `http://192.168.1.20:8080`。确认 Java 监听在可被手机访问的网卡上，并允许局域网访问 8080 端口。USB 调试也可对两台真机分别执行 `adb -s <设备序列号> reverse tcp:8080 tcp:8080`，然后选本机 8080。模拟器可填写 `http://10.0.2.2:8080`。

首页小 Suki 旁显示服务状态。在线表示 Java、MySQL 和 Redis 已通过健康检查。不可用时可检查后端地址和依赖服务。

登录且绑定后拍摄的原片先写入 App 私有目录。保存会同步到 OSS，失败时保留本机草稿。查看历史时先显示本机已有日期缓存，再向后端更新。播放时优先读取原片或缓存，缺失才下载并在本机缓存。账户缓存按服务器与账号隔离。
