# Pawchive 与 FANBOX 搜索接口核查

核查日期：2026-12-12。只读检查公开网页和接口，未登录、未上传或导入内容。

## Pawchive

- `https://pawchive.pw/api/schema` 对未登录用户显示需注册／登录，不能据此获得完整 OpenAPI 文档。
- `/api/v1/artists` 实际返回 404，不能照搬其他站点接口。
- 作者页的 `global-DCp_ApXl.js` 引用 `dms-CmnQEysO.js`。该脚本 `creators$1()` 调用 **`GET /api/v1/creators`**。
- 实测该接口返回 200、JSON 数组，约 16 MB；字段包括 `id`（数字字符串）、`name`、`public_id`（可能为 null）、`service`、`indexed`、`updated`、`favorited`、`ever_imported`。
- 作者搜索由网页本地匹配 `name` 和 `public_id`，可按 `service=fanbox` 筛选，URL 使用 `/artists?service=fanbox&q=关键词`。`public_id` 是注册名，不能把它当作 `/fanbox/user/{id}` 的数字 ID。
- 模块仅在用户选择关键词后打开该搜索页，不在宿主内下载／缓存完整作者索引，不猜测未验证的服务端搜索 API，不读取／发送 Pixiv Authorization 或 Cookie。

## FANBOX

- `https://注册名.fanbox.cc/` 与 `https://fanbox.cc/@注册名`（也支持 `www.fanbox.cc`）均携带文字型 `creatorId`；作者页的 `/posts/…` 后缀不改变注册名。
- 实测 `GET https://api.fanbox.cc/creator.get?creatorId=official`，带 `Origin: https://fanbox.cc`／`Referer: https://fanbox.cc/`，返回 200；`body.creatorId=official`，`body.user.userId=20390859`，证明注册名与数字用户 ID 是不同字段。
- 交叉核查：FANBOX 帮助中心的创作者查找说明、gallery-dl 的 FANBOX URL 样例、fanbox-dl 的 creator 参数说明。
- 模块不需要调用 FANBOX API；从简介中解析链接，精确校验域名、端口和注册名。跳转包装先解包；相似域名、用户信息伪装、深层子域及 `api/www` 服务子域不作为注册名。
- 旧的 `pixiv.net/fanbox/creator/数字ID` 没有注册名；模块不擅自把数字当作注册名，可改用作者用户名搜索。

## 限制

- 站点可能改变脚本、API、搜索参数或访问要求，网站结果与连通性不由模块保证。
- 用户名匹配不证明是同一作者；无匹配时由网站显示空结果，不猜测作者页面。
- 此检查不代表 Android 设备上的作者菜单与外链确认已完成实测。
