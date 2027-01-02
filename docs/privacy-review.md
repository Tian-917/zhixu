# 知序第 22 步 · 隐私、删除与权限复核

复核日期 2027-01-02。范围是本仓库原生小程序、Spring Boot 单体、MySQL 迁移和本机私有文件实现。对应[用户说明草案](privacy-notice-draft.md)、[接口](openapi.yaml)、[模型](model.md)、[进度](progress.md)。依据为源码、编译产物、回环 HTTP 和隔离 MySQL。微信换码使用测试替身。正式主体、托管商、地区和平台审核结果尚未确认，禁止直接拿占位稿提审。

## 数据去向与保留

| 触发及代码入口 | 处理路径和目的 | 留存与用户控制 |
| --- | --- | --- |
| 登录，客户端 api/session.ts、api/http.ts，服务端 auth | wx.login 临时 code → 自有后端 → 微信 jscode2session。检查 session_key 后舍弃，存 appid、openid、内部 ID，签发 32 字节随机令牌，库内仅 SHA-256 摘要 | 账号到注销；会话 7 天，退出立即撤销，过期批量清理。注销事务删除全部会话、置空标识，保留 CLOSED 空行到末张回执到期 |
| 用户录入，course、todo、exam、overview | 名称、教师、教室、周次和时间、座位、备注、完成状态、复习目标 → MySQL → 本人首页、倒计时、课表、提醒和统计 | 按账号保存。非空学期或有依赖的课程删除转归档。考试可单删，待办删除置 removed_at，重复规则可停用。ALL_DATA 或注销清掉全部 |
| 手录、粘贴，paper、parser、question | 题目、选项、答案、分值、解析、校对原文、行号和版本 → 服务端规则解析和存储。复制示例只调用 wx.setClipboardData 写样例 | 未确认文本稿 24 小时后不可读，每 5 分钟批量清空正文。确认后清空冗余稿，题目和出处随版本保留。支持删除草稿、单卷和整库 |
| 聊天文件，pages/files、file | 用户点击 → wx.requirePrivacyAuthorize → wx.chooseMessageFile → wx.uploadFile，所选 PDF/DOCX、原名、大小和课程 ID 进同一后端。隔离子进程读取私有对象，输出候选和定位。无聊天列表读取 | 单份 5 MiB，上传中断记录 5 分钟到期，就绪原件 24 小时到期。确认、取消、删除及到期停止读取，清原名、撤销租约并清稿。FileCleanup 每分钟重试。容器 multipart 临时文件通常请求结束移除，异常残留超过 1 小时按 5 分钟周期扫。处理状态、对象键、编号等元数据可留到个人清理 |
| 练习，practice、overview | 随机题序、选项映射、作答、进度、交卷、评分、自评、错误事件和笔记 → MySQL，按原版本续答、统计 | 移出错题清笔记和关联贡献，原成绩保留。单卷删除清该卷历史。范围清理覆盖归档版本和进行中练习 |
| 本机缓存，api/config.ts、session.ts、practice.ts、privacy.ts | 按 AppID、版本环境、后端地址区分存储。会话含账号编号、凭证及到期时间。未同步作答和移动按账号及练习分键；已确认题目和最近练习在内存 | 退出清会话并使旧回调失效，保留离线待同步项。清本机退出并移除本环境各账号待同步项与回执。单卷按练习 ID 清，云端范围按本人清。无法远程擦除离线设备、微信聊天原件或系统缓存 |
| 请求、异常及防重，RequestTraceFilter、SafeLog、logback-spring.xml | 控制台记录 UTC 时间、请求 UUID、状态、耗时、异常类型或库名。防重表保存请求键、输入摘要、资源 ID | 防重窗口 24 小时，过期批量删除。日志轮转、代理 IP 和保留期由本人配置。禁止带令牌、回执头、查询串、换码 URL、SQL 参数和正文的日志 |
| 删除与反馈，privacy、pages/privacy | 回执 UUID、范围、内部编号、凭证摘要、状态、时间。仅待删队列保留对象键。反馈按钮交由微信处理 | 回执凭证仅存本机，过期在读取时清除。服务端回执 30 天可查，已完成且到期批量清除，未完成保留重试。反馈联系人、处理期限和实际存储地点由本人填 |

## SDK、平台和外部处理

- 依据 [package.json](../zhixu-miniapp/package.json)、[产物复制脚本](../zhixu-miniapp/scripts/copy-assets.mjs) 和编译目录。运行依赖 TDesign MiniProgram 1.12.1，只复制 loading、样式和依赖（含 tslib）。版本适配读取 wx.getAppBaseInfo，公共封装含窗口、设备信息及 wx.getSystemInfoSync 回退。未看到这些封装上报业务内容。TypeScript 和微信类型包用于开发。
- 微信原生能力还包括 wx.getAccountInfoSync、wx.request、网络类型与网络变化、同步存储及键枚举、wx.getRandomValues、Base64、导航和弹窗。反馈为 button open-type="feedback"。未发现手机号、定位、相机、麦克风、通讯录、广告、第三方埋点、OCR 或大模型调用。拒绝文件授权时不打开选择器，也不上传。
- 服务端依赖见[锁文件](../zhixu-server/dependencies.lock)。JDK HttpClient 只向微信换码，PDFBox、Apache POI 本地解析，Flyway、JDBC 等访问本项目数据库。没有公网对象地址生成器。LocalPrivateStorage 只在 dev/test Web 环境启用，prod 缺少 PrivateStorage 时文件操作不可用，不能据此宣称生产存储已验收。

## 删除、回执和历史

| 操作 | 确认、事务和结果 |
| --- | --- |
| 归档或彻底删除一卷 | 归档保留历史。彻底删除先看版本、题目、练习、错题、考试和待办关联数（含实例和规则）。5 分钟确认凭证绑定本人、卷、revision、过期秒和各项计数。持用户锁复核并检查 If-Match，失配 412，重启需重新预览。相同凭证已执行时重放 204。保留课程、考试、待办及独立副本，解除卷和错题目标、增加 revision，统计从剩余记录重算 |
| LEARNING | 清除所有题库版本、题目选项、作答、成绩、错题、练习、导入稿、解析任务、文件和对应创建防重项，保留日程并解关联 |
| ALL_DATA | 追加清除课次、课程、节次、学期、考试、待办实例和规则、迁移映射及防重项。保留账号和登录 |
| ACCOUNT | 追加删除全部会话、立即清身份。提交即关闭，其他同账号写入通过同一用户行锁检查 ACTIVE。再次登录是新 ID。已收到的内容或开始传输的字节无法远程收回 |
| 本机清理 | 单独提示范围，退出当前登录。清除本机凭证后无法找回历史回执。云端清理及注销均需两次确认，取消不发请求 |

[PrivacyService](../zhixu-server/src/main/java/com/zhixu/privacy/PrivacyService.java) 在同一事务内写删除记录、锁定文件并按外键顺序清关系，把对象键转入 deletion_object。提交后没有可读的原件映射，迟到的上传和解析不能重新入库。单卷关联导入稿只留脱敏作废凭据，旧链接返回 410。普通文件、文本稿取消和确认也登记内部删除记录，避免恢复到确认前时找回原件。文本稿自然过期由到期检查和扫描兜底。

客户端提交前用安全随机源生成 UUID 和独立 32 字节凭证，保存失败不提交。状态不明先查原回执，查无结果时原账号可再次确认重试原请求。回执查询只认 UUID 与 X-Deletion-Receipt，返回范围、状态、时间与 UUID，不返回账号、令牌、对象键或错误详情。凭证不得进入 URL、截图和日志。退出到匿名隐私页可查本机注销回执。

[DeletionWorker](../zhixu-server/src/main/java/com/zhixu/privacy/DeletionWorker.java) 每 10 秒最多取 50 条，PENDING → RUNNING → DONE，幂等删除成功后移除队列项。失败置 FAILED，1 分钟后再试，进程中断后 2 分钟可接管。无存储实现时有对象的请求不能完成。FILE 内部标记表示逻辑撤销，实际对象另查 stored_file 的 PURGE_PENDING。监控至少核对以下积压，禁止输出对象键或凭证。

```sql
SELECT scope,status,COUNT(*),MIN(created_at),MIN(retry_at) FROM deletion_request GROUP BY scope,status;
SELECT COUNT(*) FROM deletion_object;
SELECT status,COUNT(*),MIN(retry_at) FROM stored_file GROUP BY status;
```

## 恢复前必须重放

1. 部署时将数据库和私有对象做同一时间点的一致备份，建议加密异机保留 7 天，短于删除记录窗口。单独保护数据库增量日志和最新删除台账，隔离访问和校验完整性。使用 [导出 SQL](../scripts/export-deletions.sql) 在可信新库或从增量日志恢复出的最新副本上以 mysql --batch --raw --skip-column-names 导出 UTF-8 无 BOM 的 TSV。独立登记来源、时点、行数与校验值。只拿旧备份本身无法获知后续删除。
2. 封闭入口，在隔离实例恢复同一数据源、同一 ID 空间的快照，优先应用完整增量日志以恢复普通业务修改（含待办、考试和错题移出）。禁止导入别的环境的删除台账。缺少完整增量、最新台账、对象快照或校验失败时，禁止开放服务。超出删除窗口的备份不能直接上线。
3. 仅指向隔离恢复库，设置该库环境变量，使用同版 JAR 的非 Web 模式执行下列命令。行数使用独立记录的值。按请求 UUID 跳过已提交的操作，逐条事务补做缺失项，涵盖 PAPER、LEARNING、ALL_DATA、ACCOUNT、FILE、DRAFT。最后清空所有恢复出的旧会话。中途失败保留隔离，核对后重跑。

```sh
java -jar zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar --replay-deletions /secure/deletions.tsv "$VERIFIED_ROWS"
```

4. 保持隔离，接入对应的私有对象副本后启动工作器。等待待删队列、待清原件及到期任务归零，核对对象清单并隔离无数据库引用的对象。验证旧令牌 401、已删资源不可读、匿名下载失败、无错误用户关联、无新增错题和统计回流。复查自增 ID 水位，确认恢复证据后才切流。代码不负责异机复制，生产台账持续同步、告警与完整演练由部署阶段落实。

## 接口复核矩阵

以 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 的 everyMappedOperationRequiresItsCredential 枚举 Spring MVC 映射，实际 94 个方法与路径组合。登录单独验证换码，回执缺凭证返回 404，其余 92 个操作无会话均拒绝，包括真实 multipart 上传。另有 [OpenAPI](openapi.yaml) 预留的 POST /local-imports、GET /local-imports/{id}、POST /local-imports/{id}/confirm 尚无控制器，未计入通过数。

下表省略 /api/v1。A 创建真实资源，B 使用自己的令牌和 A 的资源编号、游标或关联字段。验证以 secondAccountCannotReferenceAnyOwnedResource、其余登录/删除专项测试及 [HTTP 客户端流程](../zhixu-miniapp/tests/http.cjs) 为准。测试夹具附加伪造用户头，服务端只取会话中的 owner。

| 方法与路径 | A/B 核验结果 |
| --- | --- |
| POST /auth/wechat，GET /me，POST /auth/logout | 伪造身份、重用 code 被拒。A/B 独立 ID，同人多会话退出仅撤销所持令牌。B 退出后 A 仍可读 |
| PUT /me/current-semester，GET /me/data-summary | B 选 A 学期 404，汇总只含本人 |
| POST /me/deletion-requests，GET /deletion-receipts/{receiptId} | B 复用 A 请求标识冲突 409。仅有 ID、B 登录态或错凭证均 404。正确独立凭证可在注销后查询，不接受指定待删用户 |
| GET、POST /semesters，GET、PATCH、PUT、DELETE /semesters/{id}，GET /timetable | 创建归当前会话。B 列表无 A，指定 A 学期读写、删和查课表均 404 |
| GET、POST /courses，GET、PATCH、PUT、DELETE /courses/{id}，GET /courses/{id}/summary | 跨学期过滤或建课、跨课程详情、修改、删除、汇总均 404。跨用户游标 400 |
| GET、POST /courses/{id}/schedules，GET、PATCH、PUT、DELETE /schedules/{id} | 跨课程排课、列表及课次读写删除均 404 |
| GET、POST /todos，GET、PATCH、PUT、DELETE /todos/{id} | 无 A 条目，跨课程筛选和创建、跨条目读写删除均 404 |
| POST /todo-series，GET、PATCH、PUT、DELETE /todo-series/{id} | 跨课程创建、读系列、按发生时间改或停用均 404 |
| GET、POST /exams，GET /exams/next，GET、PATCH、PUT、DELETE /exams/{id} | B 无 A 的考试或倒计时。跨课筛选、创建、读写和删除均 404 |
| POST /files，GET /files/current，DELETE /files/upload | B 不可传到 A 的课程，当前文件为空。相同上传键只取消本人请求，A 的文件仍可读 |
| GET、DELETE /files/{id}，GET /files/{id}/content | A 下载字节与原件一致，private, no-store、附件响应、nosniff。B 全部 404，匿名下载 401。过期、撤销后原件 410 或记录清除后 404 |
| GET /parse-jobs，GET /parse-jobs/{id}，POST /parse-jobs/{id}/retry、/cancel | B 列表无 A，按 ID 读、重试、取消均 404 |
| GET /drafts，POST /drafts/text，GET、PATCH、PUT、DELETE /drafts/{id}，POST /drafts/{id}/confirm | 跨课程列表及导入、稿件读写删除和确认均 404 |
| GET、POST /papers，GET、PATCH、PUT、DELETE /papers/{id}，GET /papers/{id}/deletion-preview | B 无 A 的卷，跨课建卷和过滤、读写、预览及持 A 确认凭证删除均 404 |
| GET /papers/{id}/versions、/versions/{versionId}，GET、PUT /papers/{id}/draft，POST /papers/{id}/publish、/copy | A 的版本列表、旧题详情、草稿读写、发布和复制均不对 B 开放，返回 404 |
| GET、POST /practices，GET /practices/{id}，PUT /practices/{id}/answers/{itemId}，PATCH、PUT /practices/{id}/position | B 列表无 A。跨卷、新开、重练、读详情、写答案和移动均 404 |
| POST /practices/{id}/submit，GET /practices/{id}/result，PATCH、PUT /grades/{id} | B 无法读取 A 已交回执、重交、查结果或自评，返回 404 |
| GET /wrong-items、/wrong-items/summary，GET、PATCH、PUT、DELETE /wrong-items/{id}，GET /wrong-items/{id}/attempts | 跨卷、详情、笔记、移出和历史均 404，B 看不到 A 的错题或统计 |
| GET /home、/statistics | 首页只聚合本人数据。空账号无统计，跨课程或试卷筛选 404 |

## 微信后台与上线前本人核对

- [ ] 在[微信公众平台](https://mp.weixin.qq.com/)核对知序的主体、AppID、类目、备案、管理员和体验成员。检查文件导入与学习工具是否在实际服务范围内。
- [ ] 对照[隐私授权指引](https://developers.weixin.qq.com/miniprogram/dev/framework/user-privacy/PrivacyAuthorize.html)、[选择文件](https://developers.weixin.qq.com/miniprogram/dev/api/media/image/wx.chooseMessageFile.html)和[授权接口](https://developers.weixin.qq.com/miniprogram/dev/api/open-api/privacy/wx.requirePrivacyAuthorize.html)，在后台以最新检测结果核对用户选中的文件、文件名、目的、存储、到期、删除和反馈。确认指引生效并验证撤回后的再次选择。核实反馈按钮、处理人员和响应时限。
- [ ] 对照实际部署回填说明草案的全部【本人填写】项、服务商与地区、备份和日志期限。核对 TDesign、微信原生能力、基础库版本和用户可见文本；在隐私页同步正式内容。
- [ ] 按[网络配置](https://developers.weixin.qq.com/miniprogram/dev/framework/ability/network.html)核对 request、uploadFile 的 HTTPS 域名、证书和代理限额。项目没有 wx.downloadFile 调用；未来启用须另核对。禁止公开桶、静态目录、代理缓存和匿名对象地址。用外网匿名、A、B、注销后旧令牌和过期文件复验，含代理、CDN、源站和对象存储。
- [ ] 使用正式体验版在 iOS 和 Android 上分别拒绝、撤回、允许文件授权。核对手录、双设备注销、回执刷新、异常重试和反馈入口。记录日期、版本和脱敏截图。此次未登录后台，在线文档抓取未成功，链接供本人核对，不能替代实机结果。

## 复现与回归

仅用隔离环境、测试账号及自编题。Windows 运行下列命令，MySQL 路径和临时目录按本机调整。脚本创建临时库和回环服务，执行客户端、接口、恢复与旧功能回归。

```powershell
pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step22-tests -DbPort 13422 -HttpPort 18422
pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1
```

### 正常案例 · 拒绝授权仍可录题，删除不误伤日程

1. A 建学期和课程。打开「题库 → 上传 PDF 或 DOCX → 从微信聊天选择并上传」，拒绝授权。应不读取文件、不发送上传请求。
2. 点「改用手录」，填卷名和单选题“2 的平方是多少”，选项 2、4，答案 4。保存草稿、发布，绑定一个考试和一条待办，开练选 2 并交卷。
3. 核对有练习、成绩和错题。点「彻底删除试卷」先取消，确认均存在。重新预览并确认，回题库。卷、练习、成绩和错题消失，统计重算，原考试和待办仍在，复习目标已解除。
4. 从「我的 → 隐私、数据与注销」提交清除学习数据，两次确认后刷新至清理完成，学期与课程可读。对应 paper-http.cjs、files-http.cjs、paperDeletionRechecksImpactAndDetachesLinks 与 scopesReplayOnceAndRestoreFromIndependentLedger 分段断言。

### 异常案例 · 注销后对象删除失败

1. 在全量测试中定位 closureIsImmediateAndReceiptSurvivesObjectRetry。该测试为 A 签发两张令牌，B 独立登录。A 上传自编 PDF。仅在临时目录将对象替换为带阻塞文件的同名目录，模拟存储删除失败。
2. confirm=false 返回 400。确认注销返回 202，两个旧令牌访问 /me 和原件均为 401。B 无凭证或使用错凭证查询回执返回 404，B 账号仍有效。
3. 触发扫描，正确回执显示 FAILED。移除测试阻塞文件，令重试时间到期，再扫后对象消失，回执为 DONE。用原微信身份重新登录不能访问原课程。另由 privacy.test.cjs 模拟响应丢失，先查回执，断言只提交一次。
4. replayAlsoRevokesOriginalsFromBeforeImport 覆盖较早快照中的文件和稿件，scopesReplayOnceAndRestoreFromIndependentLedger 覆盖去重和保留后续新数据。打包 JAR 另核对恢复库注销与旧学期清除。以上均未操作生产数据。
