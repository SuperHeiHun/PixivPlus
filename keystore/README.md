# 私有 Release 签名

Release 仅接受私有密钥，不再提供仓库公开签名或 Debug 签名回退。Debug 使用 Android 默认调试签名，不需要 Release Secrets。

## GitHub Actions Secrets

在仓库 Settings → Secrets and variables → Actions 中配置以下 Repository secrets：

| Secret | 内容 |
| --- | --- |
| `KEYSTORE_BASE64` | 私有 JKS 或 PKCS12 密钥库文件的完整 Base64 内容 |
| `KEYSTORE_PASSWORD` | 密钥库口令 |
| `KEY_ALIAS` | 私钥别名 |
| `KEY_PASSWORD` | 私钥口令，PKCS12 通常与密钥库口令相同 |

请在可信本机生成并离线备份新的私有密钥库。不要复用已公开的旧密钥，也不要将密钥库、口令或 Base64 内容提交到 Git、日志、Issue 或聊天中。Base64 只是编码，不是加密。

Windows PowerShell 可将已有私有密钥库编码后直接复制到剪贴板：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('C:/secure/pixivplus-release.p12')) | Set-Clipboard
```

Linux 可将 Base64 写入仓库以外的临时文件，再将内容保存到 Secret；完成后自行清理临时文件：

```bash
umask 077
base64 -w 0 /secure/pixivplus-release.p12 > /secure/keystore-base64.txt
```

CI 会先检查全部 Secrets，再将密钥库恢复至 `RUNNER_TEMP`，权限仅限当前用户。口令直接通过构建步骤的环境变量传入，不写入步骤输出或构建产物。构建后使用 `apksigner` 检查 APK，并比对密钥库证书指纹；无论成功失败，清理步骤均会尝试删除临时密钥库和证书。不会将密钥上传为 artifact。

## 本地 Release 环境变量

本地显式配置 `PLP_KEYSTORE_PATH`（绝对路径推荐）、`PLP_STORE_PASSWORD`、`PLP_KEY_ALIAS`、`PLP_KEY_PASSWORD`。本地 Gradle 读取文件路径，不直接接收 Base64；Base64 解码由 CI 完成。不要将口令写入受版本控制的 Gradle 配置或脚本。缺少任一配置或密钥文件不存在时，Release 任务明确失败；普通 Debug 任务不受影响。

## 换签与历史密钥

旧公开密钥已从当前版本删除，但仍可能存在于 Git 历史、旧标签、分叉和下载副本中，必须视为已泄露。本次不改写 Git 历史。

新的私有签名与旧公开签名不同，正常 Android 签名校验通常不允许直接覆盖旧签名版本。请提前备份并制定迁移方案；不能保证跨签名覆盖升级，也不要把关闭系统签名校验作为分发要求。后续 Release 应持续使用同一套新的私有密钥，并妥善备份。
