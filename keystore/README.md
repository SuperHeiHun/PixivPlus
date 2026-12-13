# PixivPlus 固定公开签名密钥

本目录的密钥按项目维护者要求公开，**包含私钥，口令也公开**。这是用于固定签名身份的公开开发密钥，不是保密的生产签名密钥。任何人都能使用它签署 APK，签名不能作为官方来源的可靠证明；请只从可信发布渠道获取 APK。

## 文件与参数

| 项目 | 值 |
| --- | --- |
| BKS 密钥库 | `keystore/pixivplus-public.bks` |
| Android/Gradle 使用的 PKCS12 副本 | `keystore/pixivplus-public.p12` |
| 公钥证书（不含私钥） | `keystore/pixivplus-public.pem` |
| 密钥别名 | `pixivplus-public` |
| 密钥库口令 | `pixivplus-public` |
| 私钥口令 | `pixivplus-public` |
| 私钥算法 | RSA 3072 位 |
| 证书签名算法 | SHA256withRSA |
| 证书有效期 | 2026-12-13 至 2126-11-19 |
| BKS 提供程序 | Bouncy Castle `bcprov-jdk18on:1.80` |

BKS 与 PKCS12 文件包含同一私钥和同一证书，切换容器格式不会改变 APK 的签名身份。BKS 需要额外注册 Bouncy Castle；普通 JDK/Android Gradle Plugin 构建优先使用 PKCS12 副本，无需为构建增加 BKS 提供程序。

证书 SHA-256：

```text
12bf25e615af3eb821f2599012c6a9b444c9d744777df014a890e8a00d3dfd5d
```

密钥库文件 SHA-256（不是 APK 签名证书指纹；PEM 文本的换行符可能由 Git 转换，因此以证书指纹校验 PEM）：

```text
58f17b7406585ef0da9be6cbb1cf2a2de494a4735f216855f3535c38d1785efa  pixivplus-public.bks
be2b2e4478efcf1a187728dbd8077a86d01b3fb9ce205d93776e6bcf63ed4164  pixivplus-public.p12
```

## 使用现有 Gradle 签名入口

当前 `app/build.gradle.kts` 已支持环境变量形式的签名材料。PowerShell 示例（在仓库根目录执行）：

```powershell
$env:PLP_KEYSTORE_PATH = (Resolve-Path 'keystore/pixivplus-public.p12').Path
$env:PLP_STORE_PASSWORD = 'pixivplus-public'
$env:PLP_KEY_ALIAS = 'pixivplus-public'
$env:PLP_KEY_PASSWORD = 'pixivplus-public'
./gradlew.bat --no-daemon assembleRelease *> build-public-signing-release.log
if ($LASTEXITCODE -ne 0) { throw 'Release 构建失败，请查看日志' }
```

从 1.1.1 起，Gradle Release 默认使用本目录的 PKCS12 密钥；CI 未配置签名 Secrets 时也使用同一密钥并校验证书指纹，不再回退到临时 debug 签名。以上环境变量可覆盖默认配置，CI 签名 Secrets 仍优先使用。Debug 构建继续使用调试签名。旧标签及旧 Release 附件不变。

## 升级限制与保留要求

- 该密钥是新生成的，与已发布 1.0.9、1.1.0 的 CI 签名均不同，不能直接覆盖这些旧签名版本，也不能恢复旧私钥。
- 只有后续始终使用同一密钥签名的 APK，才具备签名连续性；仍需满足 Android 的版本及其他安装条件。
- 不要为了迁移签名直接卸载旧版：先备份并确认恢复方式，再决定迁移方案。
- 不要重新生成或覆盖这套密钥；重新生成即使使用相同别名、口令和证书名称，也会产生不同签名身份。
- 已发布标签和附件保持不变；采用新密钥后的发布策略需另行决定。
