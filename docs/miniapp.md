# 第 10 步 · 知序小程序与登录联调

## 名称与可用范围

| 核对位置 | 目标 | 2026-12-29 结果 |
| --- | --- | --- |
| [微信项目配置](../zhixu-miniapp/project.config.json) | 知序 | 已核对 projectname。工具列表显示待复核 |
| 首屏与「我的 → 关于知序」 | 知序 | app.json、首页和关于页导航栏及关于页正文均已检查 |
| 公众平台实际登记名与审核 | 知序 | **待本人核验**。实际名称未知，无后台凭据或审核截图。单独更新[办理表 N1](platform.md)，如名称受限，登记阻塞并等待本人决定 |

导入独立仓库中的 `zhixu-miniapp`。原生 Tab 依次为首页、题库、刷题、日程、我的。本步可以登录、恢复会话、查看本人账号和学期选择状态、退出、访问关于页。日程提供课程卡组件和引导，其他业务入口保留引导，不显示编造的课程、试卷和练习进度。首次进入允许游客浏览。

## 本机复验

在知序 Git 根目录运行，版本见[安装说明](setup.md)。构建会清理前端的 dist，重编 TypeScript、复制原生资源及 TDesign 1.12.1 加载组件的依赖，无需工具内重复构建 npm。

```powershell
npm.cmd --prefix zhixu-miniapp ci --ignore-scripts --no-audit --no-fund
npm.cmd --prefix zhixu-miniapp run build
npm.cmd --prefix zhixu-miniapp test
pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1 -DevTools 'D:/微信web开发者工具'
```

最后一条调用该 Windows 安装内的 wcc、wcsc，输出在 `.local/mini-compiler/`。Node 测试加载 dist 中的应用、六页、组件及依赖，检查导航、名称、错误分类、并发、账号隔离、上传和构建内容。运行[全量检查](checks.md)还会在隔离 MySQL 上执行 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)，它用标准输入把一次性测试码交给 [Node 测试](../zhixu-miniapp/tests/http.cjs)。该测试使用编译后的会话模块，适配 wx 存储及网络，发往真实回环 Spring Boot。微信换码端由第 09 步测试替身应答。

## 环境与真机预览

1. 管理员核验知序专用 AppID、成员权限和公众平台登记名。按[服务端说明](auth.md)配置对应 AppID 和 AppSecret，准备独立预发布库和可从手机访问的 HTTPS 服务。AppSecret 只留后端。在公众平台配置 request、uploadFile 合法域名，核对证书链。
2. 在当前终端设置目标域名，值为 HTTPS 源，不带路径、尾斜杠或凭据。开发预览用 `ZHIXU_DEVELOP_ORIGIN`，体验和正式分别用 `ZHIXU_TRIAL_ORIGIN`、`ZHIXU_RELEASE_ORIGIN`。用真实域名替换下方输入，再执行构建与测试。

```powershell
$env:ZHIXU_DEVELOP_ORIGIN = Read-Host '知序预发布 HTTPS 源'
npm.cmd --prefix zhixu-miniapp run build
npm.cmd --prefix zhixu-miniapp test
```

3. 用微信开发者工具导入 `zhixu-miniapp` 根目录，名称填「知序」，检查代码目录为 `dist/`。默认 `touristappid` 仅供查看界面。真实联调使用本机的知序 AppID，保持仓库游客配置，不提交本机改动。启用域名和证书校验，点击「编译」。核对项目列表、首页、五个 Tab 和「我的 → 关于知序」。若 CLI 报服务端口关闭，可在工具界面直接编译。
4. 点击「预览」，由有权限的微信账号扫码，关闭调试后查看首页。登录 A，核对「我的」账号，完全关闭后再进，检查账号一致。断网重进应只见失败提示，恢复网络后点重试。确认退出，检查已回首页、历史栈和所有 Tab 无 A 信息。切换微信账号 B 后重新扫码登录，确认不同账号。再按[双账号清单](auth.md#真机待验)检查跨设备与到期行为。
5. 体验或正式构建前，在新终端只提供对应环境的域名，重新执行构建和测试。构建拒绝混入开发域名。检查 `dist/api/origins.js` 与目标一致，缺少域名时停止交付。模拟仅在 dist 之外的测试代码中，客户端没有模拟登录开关。不要提交或上传测试目录、私密配置、原卷、二维码或凭据。
6. 分别登记系统、微信及基础库版本、时间、提交号、结果、失败状态和脱敏请求号，真机证据留在私有位置。第 10 步不上传体验版、不提审。

## 故障处理

| 现象 | 处理 |
| --- | --- |
| 未登录或 401 | 游客可继续浏览。点击微信登录或重试，使用新 code。检查游客 AppID、成员权限及前后端环境是否匹配 |
| 当前无网络 | 恢复网络后重试。恢复期间不显示旧的本人资料 |
| 连接失败或超时 | 检查手机网络、服务可达性、合法域名、TLS 及证书。不要在真机使用电脑的回环地址 |
| 尚未配置服务域名 | 核对当前 envVersion 对应变量并重新构建，环境间没有默认回退 |
| 429 | 等待后手动重试，避免连续点击 |
| 服务异常或 503 | 按时间和请求号查后端健康、换码配置和上游响应，避免记录正文或凭据 |
| 退出未完全确认 | 核对网络与本机存储。若服务端撤销未成功，原会话可能在到期前仍有效 |
| 上传或写入结果不明 | 先查询实际结果，再由本人确认操作。重试同一次上传沿用同一幂等键 |

## 后续页面接入

[契约](openapi.yaml)的前缀为 `/api/v1`。界面订阅 [session](../zhixu-miniapp/src/api/session.ts) 并在卸载时退订。只把校验后的 `/me` 结果交给页面。会话按 AppID、环境和服务源区分，个人业务缓存只在内存中存放。异步操作开始前获取 `session.accountCache()`，退出后旧句柄失效，调用方应丢弃过期结果。后续离线草稿还需本人命名空间与清除策略。

- `session.request<Me>('/me')` 使用 Bearer。服务端拒绝旧会话时，同批请求共享登录，旧响应不能覆盖新会话。GET 最多重放一次。已经发出的写请求不重放，恢复成功后返回 confirm 提示。更换身份会中止原操作。
- `session.upload({ courseId, filePath, key })` 以 file 和 courseId 上传到 `POST /files`，key 为调用方为一次操作生成的 16–80 位随机幂等键。按契约接收 200 或 202，真实文件校验和任务排队等第 16 步联调。
- 当前微信类型声明的 request 方法未列 PATCH。第 11 步接入课程编辑时需与后端确认兼容方式并真机复验，保留 If-Match 版本约束。
