# 第 09 步 · 微信登录与用户隔离

## 配置和边界

依据微信官方[小程序登录](https://developers.weixin.qq.com/miniprogram/dev/framework/open-ability/login.html)、[wx.login](https://developers.weixin.qq.com/miniprogram/dev/api/open-api/login/wx.login.html)和[登录凭证校验](https://developers.weixin.qq.com/miniprogram/dev/server/API/user-login/api_code2session.html)。小程序获取一次性 code 后立即以 JSON 提交给知序。仅后端通过固定 HTTPS 地址请求 code2Session，连接超时 2 秒，含响应体的总等待上限 5 秒，禁止跟随重定向。微信返回值只取有效身份，session_key 不下发、不持久化。

- 部署系统从受限配置向后端进程注入 `ZHIXU_WECHAT_APP_ID` 和 `ZHIXU_WECHAT_APP_SECRET`。使用知序自己的凭据。prod 缺一即停止启动。dev 可不配，此时微信登录返回 503。不要把 AppSecret 放进仓库、命令行、小程序、构建日志或工单。
- 客户端到知序使用 HTTPS。保持请求体、响应体、Authorization、微信请求 URL、数据库参数和 HTTP 调试跟踪关闭或脱敏。反向代理、APM 和错误采集同样遵守此要求。日志排查只使用服务端生成的 `X-Request-Id`、状态、时间和固定错误码。
- [测试替身](../zhixu-server/src/test/java/com/zhixu/auth/WechatStub.java)只在测试源码和 test profile 中，由集成测试显式导入并在回环随机端口应答。没有开发登录路由、测试身份请求头或微信地址配置开关。打包检查确认替身未入 JAR，拒绝 test 和混合 profile。

## 已实现的 HTTP 接口

路径前缀为 `/api/v1`。字段见 [OpenAPI](openapi.yaml) 及[小程序类型](../zhixu-miniapp/src/api/contracts.ts)。

| 方法与路径 | 请求和结果 |
| --- | --- |
| POST /auth/wechat | 唯一字段为字符串 code。成功返回 accessToken、UTC expiresAt、user。失效、复用或被拒绝返回 401，频率限制返回 429，超时或上游异常返回 503。重新登录先取新 code，避免循环重试 |
| GET /me | 使用 Authorization Bearer 令牌，返回本人 id 和 currentSemesterId，未选学期为 null |
| POST /auth/logout | 撤销当前会话，成功返回空正文 204。该令牌再次请求为 401，其他设备独立会话继续有效 |
| GET /courses/{id} | 读取本人课程和 ETag。不可见或缺失统一返回 404 NOT_FOUND |
| PATCH /courses/{id} | 先锁定本人课程再校验 If-Match。省略字段保留原值，teacher、color、location 可显式置空，archived 可归档和恢复。本人漏传版本为 428，版本过期为 412，跨账号与缺失一律 404 且无 ETag |

使用 V2 的 `(appid, openid)` 唯一键并发建号。每次换码成功创建独立会话，32 字节安全随机数以 Base64URL 编码，数据库仅存令牌的 SHA-256 摘要。当前选择固定 7 天有效期，无滑动续期。受保护请求逐次检查 AppID、账号 ACTIVE、未撤销及数据库 UTC 到期时间。注销账号的业务在第 22 步接入，进入 CLOSING 后现有会话和再次登录都会被拒绝。

后续接口从服务端请求属性 `SessionInterceptor.SESSION` 获取 `Session.owner()`。列表、关联、更新和存在性判断都要带本人条件。禁止用客户端提交的用户 ID 鉴权。课程创建、列表、排课和归档后的关联规则留给第 11 步及各业务模块。

## 自动复验

按[持续检查](checks.md)执行 Windows 全量脚本或 Linux 隔离库命令。仅执行默认检查不会跑 MySQL 集成用例。[WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 通过真实 HTTP 服务访问独立 MySQL。回环替身只代替微信端，按一次性 code 应答，并模拟失效、限流、异常响应和响应体超时。报告位于 `zhixu-server/target/failsafe-reports/com.zhixu.auth.WechatLoginIT.txt`。

## 真机待验

使用独立预发布库、合法 HTTPS 域名、知序 AppID 和两名体验成员。在第 10 步完成客户端后关闭调试，尽量覆盖 Android 和 iOS。每项登记系统、微信版本、构建提交、时间、请求号及结果，不留凭据或个人数据截图。

- [ ] 首次 wx.login 换码并访问 /me，冷启动恢复，重复登录后用户 ID 稳定，新增当前学期后 /me 与学期一致。
- [ ] 使用测试账号验证一次性 code 失效、弱网、断网、超时和限流提示。多请求同时失效只重新登录一次，写请求不自动重放。
- [ ] 退出后验证原会话请求为 401、另一设备仍可用，验证到期后需要重新登录。检查本机缓存和返回栈已清除。
- [ ] 用预置课程或第 11 步建课，A 可读写，切换 B 不显示 A 的缓存。对比 B 读写该 ID 与缺失 ID 的 404、正文和无 ETag，切回 A 确认数据未变。
- [ ] 核对小程序包、客户端控制台、服务、代理及监控，确保无 AppSecret、code、session_key 或明文令牌泄露。确认体验与生产凭据、数据库及日志隔离。
