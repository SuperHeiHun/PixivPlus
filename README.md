# PixivPlus

面向 Pixiv Android 客户端的 LSPosed / Xposed 模块，提供本地过滤、浏览历史、作品保存与界面增强功能。

Telegram 频道：<https://t.me/HeiHun_Sub>

## 版本兼容

| 项目 | 要求 |
| --- | --- |
| Pixiv Android | 6.192.1（versionCode 67458） |
| 模块版本 | 1.1.3（14） |
| Android | 8.0（API 26）及以上 |
| 框架 | LSPosed / Xposed，启用模块并勾选作用域「Pixiv」 |

启用或安装模块后，强制停止并重新打开 Pixiv。模块面板位于 Pixiv「设置」页面底部。
其他宿主版本不保证兼容；部分功能依赖特定版本的混淆类、页面结构与接口。

## 功能列表

| 功能 | 说明 |
| --- | --- |
| 广告移除 | 拦截已适配的广告请求与广告位。 |
| 本地 Premium 覆盖 | 调整客户端会员界面判断，并提供热门搜索接口改写。 |
| 本地过滤 | 按标题/简介关键词、Tag 原文/译名、作者 UID/名称及最低查看量/喜欢数过滤，可选择区分大小写；数据门槛可限制为仅搜索生效。可选开启搜索补页：每个搜索响应尽量补足 30 个符合规则的作品，或取到服务器末页；速率可设秒/次或 1–10 次/秒，补页默认关闭。请求过多可能导致账号封禁或 IP 风控。 |
| 作者黑名单 | 独立 Activity 页面展示缓存名称、头像与 UID，支持搜索、添加、解除及旧规则编辑；临时查看只豁免作者规则，关键词/Tag 继续生效，退出作者主页返回黑名单。 |
| 快捷屏蔽与详情遮罩 | 详情页屏蔽作者/Tag/标题，插画/漫画命中时遮罩；左右切换自动跳过屏蔽作品。已适配列表支持即时更新及返回位置恢复。 |
| 浏览历史 | 记录插画/漫画/小说访问，支持暂停、保留期限、查看与清空，并与宿主浏览记录页联动。 |
| 简介增强 | 恢复插画简介、补充可点击链接，支持自定义收起位置与预览行数、外链打开确认。 |
| 插画角标 | 在插画/漫画缩略图左上角显示 WEB 风格 R-18、R-18G 与 AI 角标；默认关闭，系列标记显示时自动避让，限制/屏蔽/隐藏遮罩仍在上层。 |
| 互动确认与网络重连 | 可为收藏、关注、追更等操作启用确认；插画页可重试当前作品的原生加载流程。 |
| 作品保存 | 保存插画原图、ZIP、ugoira GIF，以及小说 PDF/TXT；支持选图、命名模板与自定义目录。 |
| 翻译与作者搜索 | 简介/小说 Google 翻译、原文恢复，以及基于作者用户名或 FANBOX 注册名的 Pawchive 搜索。 |
| 任务管理 | 下载/翻译进度通知、取消、下载历史、打开文件与支持任务的续传/重试。 |
| 网络代理 | 模块请求支持直连、系统代理、HTTP/HTTPS、SOCKS；可选择让 Pixiv App 使用代理。 |
| 数据备份 | 本地文件夹/WebDAV 备份与恢复，可选择设置、规则、历史范围，并使用密码加密。 |
| 界面精简与语言 | 分别配置侧边栏、底栏、个人首页；内置简体中文/英文，支持导入 JSON 语言包。 |
| 网页阅览设置 | 使用 Pixiv 内置网页登录会话读取与修改官方 R-18/R-18G 设置。 |
| 诊断与日志 | 查看 Hook 状态、管理模块缓存，主动导出/清空日志并选择保存目录。 |
| ID 跳转 | 长按主界面左上角菜单按钮，或从模块设置入口打开；支持作者 PID/UID、插画/漫画作品 ID、小说 ID。 |

作品默认保存到公共 `Download/PixivPlus`；日志默认导出到 `/sdcard/Download/pixivplus/log`。两者都可单独选择其他目录，日志不会持续自动落盘。

## 架构

项目为 Kotlin Android 单模块应用，通过 Xposed 在 Pixiv 进程中运行。

```text
app/src/main/java/com/heihun/pixivplus/
├── ModuleEntry.kt   # Xposed 入口
├── entry/           # 宿主加载与初始化
├── adapt/           # DexKit 定位与宿主版本适配
├── core/            # 配置、数据库、网络、任务、媒体与国际化
├── feature/         # 功能模块与 Hook 注册
└── ui/              # 宿主内设置面板与弹窗
app/src/main/assets/pixivplus/i18n/  # JSON 语言包
app/src/test/                       # 单元测试
scripts/                           # 本地构建工具
```

过滤主要在接口响应层处理，详情遮罩及列表更新由页面 Hook 补充。设置、历史和作者资料保存在宿主私有目录；任务运行于宿主进程。模块不会自动上传设置或历史，翻译、代理测试、网页请求及用户发起的 WebDAV 备份会访问对应服务。

## 构建

需要 **JDK 17、Android SDK（compileSdk 34）**；使用项目自带的 Gradle Wrapper。

```bash
./gradlew assembleDebug
./gradlew assembleRelease
./gradlew testDebugUnitTest lintDebug
```

默认 APK 输出目录：`app/build-out/outputs/apk/debug/` 和 `app/build-out/outputs/apk/release/`。Windows 可使用 `gradlew.bat`，或执行构建脚本：

```powershell
.\scripts\build.ps1 -Full -NoInstall  # 测试、Debug/Release、lint，不操作设备
.\scripts\build.ps1 -Full             # 通过后安装至 emulator-5554，并仅重启 Pixiv
```

脚本输出位于 `app/build-i18n-verify/`，日志默认写入 `logs/build-latest.log`；可用 `-Log` 指定日志名，用 `-JavaHome`/`-SdkRoot` 指定环境。校验失败时不安装，不修改 LSPosed 数据库；不要并发构建到同一输出目录。

Release 默认使用仓库固定公开密钥，本地与 CI 保持一致；可通过 `PLP_KEYSTORE_PATH`、`PLP_STORE_PASSWORD`、`PLP_KEY_ALIAS`、`PLP_KEY_PASSWORD` 环境变量覆盖。密钥及升级限制见 [keystore/README.md](keystore/README.md)。

## 已知限制

- **兼容与验证**：仅针对上述宿主版本适配。构建和单元测试通过不代表所有设备流程均已实测；详情遮罩、自动跳过及列表定位仍需设备验证。即时列表更新仅处理能精确关联目标作品的可见已适配列表；来源不明或未适配时不强制刷新。
- **服务端权限**：本地 Premium 覆盖不解锁服务端权限；网页阅览设置不绕过年龄或账号限制。热门搜索改写依赖 Premium 覆盖开关。
- **临时查看**：作者豁免仅限已授权的作者作品页会话；不放行首页、搜索、推荐、收藏或其他作者，无法确认来源时保持过滤。
- **代理**：Pixiv App 代理不支持 SOCKS4，SOCKS5 暂不支持账号密码认证；代理凭据以明文保存在宿主私有配置中。
- **数据与授权**：卸载 Pixiv 或清除其数据会丢失模块设置与历史。备份不包含代理/WebDAV 密码及本机目录授权，跨设备恢复后需重新配置；WebDAV 服务需支持标准目录操作。
- **保存与任务**：Android 8～9 的默认公共目录需要宿主存储权限，也可选择 SAF 目录。终止 Pixiv 会中断任务；原图下载合计上限 512 MB，GIF 上限 2000 帧、单帧 400 万像素，转换有色彩与时长精度限制。
- **外部接口**：简介网页兜底、翻译、Pawchive 和官方网页设置受网络、登录会话及接口变化影响；Pawchive 同名结果不能保证作者身份一致。
- **签名与隐私**：不同签名的 APK 不能直接覆盖安装，请先备份并确认迁移方式。公开私钥不适合作为可信发布身份；分享导出日志或备份前请检查敏感内容。
