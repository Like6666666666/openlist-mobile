# OpenList 手机端（Android）

**OpenList 手机端** 是 OpenList 的 Android 原生客户端（Kotlin + Material 3），用来在手机上管理你的 OpenList / AList 网盘：
浏览目录、上传、下载、在线预览图片 / 视频 / 音乐 / 文本 / PDF，批量重命名、移动、复制、删除文件，还能查看 WebDAV 地址、切换多台服务器。

- 最低支持 Android 8.0（API 26），targetSdk 34，安装包约 7.5 MB
- 不依赖 OpenList 网页端，直接走 OpenList v4 HTTP API，登录 Token 过期自动重登
- 下载与上传由前台服务（Foreground Service）执行，带通知栏进度，退出界面也会继续
- 应用包名：`com.like666.openlistmobile`（debug 版带 `.debug` 后缀，可与正式版共存）

---

## 功能特性

| 模块 | 说明 |
| --- | --- |
| 服务器管理 | 多服务器卡片列表；新增 / 编辑 / 删除；保存前自动测试登录，失败可选择「仍然保存」；一键设为当前并打开；长按可复制 WebDAV 地址；支持忽略 HTTPS 证书校验（自签名证书） |
| 文件浏览 | 分页加载（每页 200 项，滑到底部自动/点击加载更多）；面包屑导航；6 种排序方式；下拉刷新；返回键逐级返回上级目录 |
| 搜索 | 按文件名在当前目录搜索；OpenList 未开启搜索索引时给出中文提示 |
| 文件操作 | 单击进入文件夹；多选模式：全选、下载、重命名、移动、复制、删除；远端目录选择器（移动/复制目标） |
| 上传 | 悬浮按钮或菜单上传（系统文件选择器，支持多选）；新建文件夹；上传走 `PUT /api/fs/put`，进度实时显示 |
| 下载 | 单文件下载或多选下载；Android 10+ 保存到系统「下载/OpenList」，Android 8–9 保存到公共下载目录 `Download/OpenList` |
| 在线预览 | 图片（缩放查看）、视频/音频（ExoPlayer 播放，支持进度拖动）、文本（最多显示前 512 KB）、PDF（调用系统组件打开）；其他类型可「下载到本机」或「用其他应用打开」 |
| 传输列表 | 显示上传/下载任务、状态、进度、失败原因；支持清空已完成任务 |
| 其他 | 切换服务器、查看并复制 WebDAV 地址（`服务器地址/dav`）、通知权限适配 Android 13+ |

---

## 下载与安装

1. 到 [Releases](../../releases) 下载最新 APK：`openlist-mobile-v1.0.0.apk`。
2. 在手机上点击安装（首次需要允许「安装未知来源应用」）。
3. 也可以自行构建，见下方「从源码构建」。

| 文件 | 说明 |
| --- | --- |
| `openlist-mobile-v1.0.0.apk` | 正式版（release，使用仓库内 `keystore/openlist-mobile.jks` 签名） |
| `app-debug.apk` | 调试版（包名带 `.debug`，可与正式版同时安装） |

---

## 首次使用

1. 打开「OpenList 手机端」，点击右下角 **＋** 添加服务器。
2. 填写信息：
   - **名称**（可选）：例如「家里的 NAS」
   - **服务器地址**：例如 `http://192.168.1.10:5244` 或 `https://pan.example.com`（末尾不用加 `/`，不带 http 时自动补 `http://`）
   - **用户名 / 密码**：OpenList 的登录账号
   - **忽略 HTTPS 证书校验**：只有自签名证书时才需要勾选
3. 点「测试连接」或直接「保存」，客户端会先调用 `/api/auth/login` 验证账号。
4. 保存成功后进入文件列表：点击文件夹进入，点击文件预览，长按或点右上角进入多选。

> 建议使用 OpenList 的**管理员账号**或拥有写入权限的普通账号；如果账号只有读取权限，上传/删除会失败。

---

## 操作说明

### 浏览与排序

- 顶部面包屑显示当前路径，点击任意一级可跳转；左上角返回键返回上级目录。
- 右上角菜单「排序方式」支持：名称 / 大小 / 修改时间，各分升序与降序，共 6 种。
- 列表每页 200 项，底部提示「加载更多」时点击或滚动继续加载。

### 多选操作

长按文件或点击菜单进入多选模式后，底部操作栏提供：

| 操作 | 说明 |
| --- | --- |
| 全选 | 选中当前已加载的全部项目 |
| 下载 | 把选中的文件逐个加入下载队列（文件夹会被跳过） |
| 重命名 | 仅单选时可用 |
| 移动 / 复制 | 打开远端目录选择器，选择目标目录后执行 |
| 删除 | 二次确认后删除选中项目（不可恢复） |

### 上传与下载

- **上传**：右下角悬浮按钮（或右上角菜单）→ 选择文件（可多选）→ 进入传输队列顺序上传。上传时请保持应用在前台或通知栏显示进度。
- **下载**：文件行右侧菜单「下载」，或预览页点「下载」。
  - Android 10 及以上：保存到 `下载/OpenList/`（MediaStore，无需存储权限）
  - Android 8–9：保存到 `Download/OpenList/`（需要存储权限）
- 右上角菜单「传输列表」可查看全部任务的状态与进度。

### 预览

- 图片：内置查看（支持缩放）。
- 视频 / 音乐：ExoPlayer 播放，支持拖动进度、暂停；文件较大时会边下边播。
- 文本：读取前 512 KB 显示；其他类型可下载到本机后用第三方应用打开。

---

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `INTERNET`、`ACCESS_NETWORK_STATE` | 访问 OpenList 服务器 |
| `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC` | 上传/下载前台服务 |
| `POST_NOTIFICATIONS` | Android 13+ 显示传输进度通知（首次进入会申请） |
| `WRITE_EXTERNAL_STORAGE`（仅 Android 8–9） | 保存下载文件到公共下载目录 |

应用已开启 `usesCleartextTraffic`，支持局域网内 `http://` 地址的 OpenList。

---

## 从源码构建

环境要求：JDK 17、Android SDK（Platform 35、Build-Tools 35.0.0）。项目自带 Gradle Wrapper（Gradle 8.7）：

```bash
cd openlist-mobile
./gradlew :app:testDebugUnitTest      # 运行单元测试（PathsTest、OpenListApiTest）
./gradlew :app:assembleDebug          # 调试版：app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # 正式版：app/build/outputs/apk/release/app-release.apk
```

签名配置在 `app/build.gradle.kts`：默认读取仓库内 `keystore/openlist-mobile.jks`（storePassword / keyPassword 默认 `openlist`，alias `openlist`），可通过环境变量 `OPENLIST_KEYSTORE_PASSWORD`、`OPENLIST_KEY_PASSWORD` 覆盖。

`local.properties` 里的 `sdk.dir` 请按本机 Android SDK 路径自行配置（该文件已在 `.gitignore` 中忽略）。

### 项目结构

```
openlist-mobile/
├── app/src/main/java/com/like666/openlistmobile/
│   ├── OpenListApp.kt              # Application：初始化 SessionStore 等
│   ├── data/                       # ServerConfig、SessionStore、OpenListApi（登录/列目录/上传/下载…）
│   ├── transfer/                   # TransferCenter（内存任务队列）、TransferService（前台服务）
│   ├── ui/                         # ServerList / ServerEdit / Browse / Viewer / Transfers Activity
│   └── util/                       # Paths（路径规范化、大小/时间格式化、MIME 等）
├── app/src/test/                   # JUnit4 单元测试（MockWebServer 验证接口调用）
├── keystore/openlist-mobile.jks    # 自用签名证书
└── .github/workflows/android.yml   # CI：测试 + 构建 APK，打 tag 自动发 Release
```

---

## 常见问题

| 问题 | 解决方法 |
| --- | --- |
| 登录提示密码错误 / 连接失败 | 检查服务器地址是否带端口（默认 `5244`）、账号是否可用；OpenList 首次部署需先在网页端完成初始化。自签名 HTTPS 请勾选「忽略 HTTPS 证书校验」。 |
| 搜索提示「服务端未开启搜索索引」 | 搜索依赖 OpenList 的索引功能（Meilisearch / Bleve），请先在 OpenList 后台开启索引；否则直接按目录浏览即可。 |
| 上传/删除/重命名失败，提示权限不足 | 当前 OpenList 账号没有写入/管理权限，换用管理员账号或在 OpenList 后台为该用户开启权限。 |
| 视频/音频无法播放 | ExoPlayer 支持常见格式（mp4、mkv、webm、mp3、flac、m4a 等）；个别编码不支持时请点「下载到本机」后用第三方播放器打开。 |
| 下载的文件在哪里？ | 在系统「文件管理 → 下载 → OpenList」里（Android 10+ 为 `下载/OpenList`，Android 8–9 为 `Download/OpenList`）。 |
| 大型文件下载很慢或中断 | 下载在通知栏显示进度，请保持应用在后台不被清理；传输线程读超时为 0（不限制总时长）。 |
| 想保留两套配置同时安装 | 调试版包名带 `.debug` 后缀，可与正式版共存。 |

---

## 已知限制

- 搜索功能依赖 OpenList 服务端索引，未开启时只能提示、无法搜索。
- 文本预览只展示前 512 KB；PDF 通过系统/浏览器组件打开，不同机型体验略有差异。
- 不包含离线缓存（每个文件都直接走网络；视频边下边播）。
- 仅适配 OpenList / AList 风格 v4 API（`/api/auth/login`、`/api/fs/*`）。

---

## 许可证

[MIT](LICENSE)