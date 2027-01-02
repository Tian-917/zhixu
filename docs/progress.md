# 知序｜开发进度

## 第 03 步 · 注册、备案与成本准备 · 2026-12-28

### 完成情况与修改文件

- [平台办理表](platform.md) · 已写入微信账号与「知序」名称的本人操作清单、名称阻塞记录方式、三方职责和并行顺序。分别跟踪小程序备案、域名接入与备案、微信认证和服务类目，并附正式发布检查及到期提醒表。
- [月成本表](costs.md) · 已写入云主机续费、带宽、对象存储、备份、流量和可选服务公式。附域名、证书及适用认证成本，报价和月成本等待本人确认。
- 本文件记录本次进度。工作区内指定的 `zhixu-docs/` 文件缺失，从桌面找到并阅读两份知序指南。

### 仓库基线

- 原工作区 `D:/ZhiXu` 的 `main`、`origin`、`docs/进度.md` 和源码属于校园一站的既有微服务工程，且含未提交改动。
- 在工作区的 `.local/zhixu-step03` 独立检出 `Tian-917/zhixu` 的 `main`。初始提交 `cc6d74e` 仅有 README，暂无 `docs/progress.md`、`zhixu-server` 或 `zhixu-miniapp`。本步在知序的独立 Git 历史中交付，校园一站已有源码及改动保留。第 01 步个人主体可行性和第 02 步工程基线仍缺验收记录。

### 测试与验证依据

- 文档核对依据为两份知序指南的第 03 步、工信部 APP 备案通知、微信公众平台及其备案和网络入口、腾讯云备案场景和计费文档。直接请求公众平台首页、微信小程序备案指引和网络指引均返回 HTTP 200。工信部备案查询入口在本环境返回 HTTP 521，保留为本人回查入口。
- 文档检查通过。逐份核对 UTF-8、相对链接、表格列数、9 个办理项、7 条发布核对项、11 行空白报价和金额字段，并扫描常见凭据格式。提交前运行 `git diff --cached --check`。
- 本步只涉及 Markdown，目标仓库尚无应用构建或测试入口。实际后台资料、备案审核结果、线上证书及真机网络留待实测。

### 遗留问题与下一步

- 本人核对主体、管理员、AppID、开发成员、认证和类目。名称「知序」待后台实测，不能使用时按办理表记录阻塞并等待处理。私有题库、文件上传与规则判分等功能的类目适用性需单独确认。
- 本人确认部署地、接入商、备案资源、域名方案和续费报价。小程序备案、实际接入和适用的域名备案分别回填结果。获得真实域名及证书后，核对合法域名配置并登记到期提醒。
- 可并行开展第 04 步需求冻结与页面原型。进入工程实现前补齐第 02 步基线验收；真实登录依赖知序本身的 AppID 和后端私有配置，部署、真机及正式发布依赖办理表中的适用手续、HTTPS 和版本审核结果。

## 第 04 步 · 需求冻结与页面原型 · 2026-12-28

### 完成情况与修改文件

- [首发 PRD](prd.md) 冻结 24 项需求，明确课程、考试、复习卷和错题的关联、缺答案时的统计规则、历史版本、删除范围及后续版本。
- [页面原型](pages.md) 描述 23 个页面，覆盖五个 Tab、逐页按钮及返回目标、3 幅 Mermaid 流程图和 13 个验收场景。本步拟定的 `/api/v1` 接口由第 07 步定稿。
- 本文件接续目标仓库的第 03 步。第 03 步链接的办理表和成本表位于知序仓库。[第 03 步进度原文](https://github.com/Tian-917/zhixu/blob/96af692947003379a17672aa3502304391082a24/docs/progress.md)

### 仓库与既有功能

- 实现清点在 `D:/ZhiXu` 完成。本地开发基线为 `2d04b67`，`main` 比本地记录的 `origin/main` 超前 7 个提交。既有源码、文档和未提交变更来自校园一站，`origin` 指向 `Tian-917/campus-one-miniapp`。
- 工作区的 `zhixu-docs/` 缺失，从原项目资料目录的同名 `zhixu-docs/` 查阅了两份指南。工作区此前的工程进度位于 `docs/进度.md`。当前代码有学期、课表、待办、考试倒计时和本机模式，可复用相关模型及页面经验。考试仍缺课程和复习卷关联，题库、练习和错题为待实现。
- 本次提交以 `Tian-917/zhixu` 的 `main`（基线 `96af692`）为父提交，在独立检出中只提交这三份文档。目标仓库当前为文档基线。原工作区同步保留三份产出。

### 验证依据与结果

- 结合指南第 04 步和附录 B、现有 `miniprogram/app.json`、`core/model.ts` 及考试、课程页面，对照走查倒计时进课程并选定对应卷、错题回课程、空题库新建及无学期返回。六类必验场景均在 UAT 表中有前置条件、操作和预期结果。
- 文档校验通过，检查了 UTF-8、相对链接、表格列数、23 个唯一路径、24 个唯一需求编号及其页面与验收覆盖。3 幅流程图用 Mermaid 11.0.0 在无界面 Chrome 中成功渲染为 SVG。
- 原工作区运行 `npm.cmd test`，TypeScript 编译成功，117 项测试全部通过。小程序运行时的第 04 步新流程、拟议接口端到端和微信真机均待实现后实测。

### 遗留问题与下一步

- 第 05 步用自编的文本、文字型 PDF、DOCX 样卷做独立解析实验。另测跨页、缺答案、公式配图、扫描件和分节重号，记录答案定位、误配、耗时与峰值内存。
- 进入工程实现前补齐第 02 步的工程基线核验，确认单体迁移路径、已有课程和课次的 ID 映射、存量考试补关联、匿名数据迁移和 OpenAPI 契约。
- 上线仍依赖个人主体、名称、AppID、类目、备案及合法域名核验。文件链路还依赖私有存储、容量限额和清理方案。上线前按 UAT 用两个账号及真机重跑并留证。

## 第 05 步 · 先做试卷解析验证 · 2026-12-28

### 完成情况与修改文件

- 在 [独立解析实验](../experiments/exam-parser/README.md) 实现 Java 17 模板单选题原型。以 PDFBox、Apache POI 和 UTF-8 文本读取原文，以明确的分节和原题号绑定卷尾答案。
- 写入 15 份自编 TXT、PDF、DOCX 样卷，[人工期望 JSON](../experiments/exam-parser/samples/expected.json)、样卷生成器、JUnit 对照测试、性能测量脚本及 [验收报告](../experiments/exam-parser/report.md)。
- 工作区缺少指定的 `zhixu-docs/`，从桌面读取两份同名指南，并检查第 03、04 步进度及 PRD。校园一站工作区的 `origin` 指向另一仓库，含既有未提交变更。第 05 步以知序 `main` 的 `fd8690a` 为基线，经独立检出交付。

### 测试与结果

- Java 17 和 Maven 3.9.14 下运行 `mvn -B -ntp package`，15 个样本逐项比对通过。三种规范样本共 6 题，数量、顺序、选项、来源与 6 条答案均正确。全套 10 条自动绑定均正确，未发现静默错配。双栏和扫描共 4 道原题未抽取，均标记相应页。编号歧义多切 1 项，整卷待校对。缺答案、分节歧义、扫描、空白页、图形和公式均有对应原因及位置。
- 以 Poppler 渲染查看 PDF 样卷共 10 页。45 次冷启动完整记录见 [测量 CSV](../experiments/exam-parser/evidence/measurements.csv)。规范 TXT、PDF、DOCX 耗时中位数分别为 436.9、895.5、829.7 ms，峰值工作集分别为 63.5、90.6、106.2 MiB。全部测试的单次最高工作集为 115.0 MiB。

### 遗留问题与下一步

- 复杂版式由用户对照原页或段落校对。首版原型仍需扩充中文 PDF 字体、非对齐双栏和 DOCX 复杂结构样本。扫描页提示换文字版或手录。无可靠答案时保留为空。
- 下一步第 06 步验证单体基线与组件版本，第 07 步约定解析草稿、来源定位及校对状态。文件导入前还需验证私有存储、解压和进程资源限制、超时、取消、清理与任务恢复，并在 2 核 2 GB 上复测。平台类目、AppID、备案和域名仍需正式发布前核验。

## 第 06 步 · 架构、版本与本地环境 · 2026-12-29

### 完成情况与修改文件

- 桌面查阅两份知序指南并核对第 03–05 步。工作目录 `D:/ZhiXu` 的 Git 仍是校园一站，`main` 较其本地 `origin/main` 超前 7 个提交且有未提交改动。以已有知序检出的 `13fbbc6` 为基线，在 `D:/ZhiXu/.local/知序` 构建并交付。GitHub API 核对该基线为知序远端 `main` 的当前提交。校园一站工作树和此前知序检出均保留。
- [后端 POM](../zhixu-server/pom.xml) 建立唯一 Spring Boot 应用。名称「知序」、artifactId `zhixu-server`。加入本地数据库配置、Flyway V1 探针表及 [MyBatis 集成测试](../zhixu-server/src/test/java/com/zhixu/DatabaseSmokeIT.java)。更新仓库入口、IDEA 名称和 Maven 关联。
- [原生小程序](../zhixu-miniapp/project.config.json) 增加首页、TypeScript、静态资源构建及 npm 锁。开发库使用 [Compose 与固定镜像摘要](../deploy/compose.dev.yml)，Windows 使用 [独立 MySQL 冒烟脚本](../scripts/smoke-windows.ps1)。应用从环境变量读数据库密码。
- [架构](architecture.md) 记录官方兼容矩阵和解析方案，[安装与复验](setup.md) 记录实际版本、来源、校验和、命令及 Windows/Linux 差异。固定 Spring Boot 4.2.0、MyBatis-Plus 3.5.19、Flyway 12.11.0、Connector/J 26.10.0、MySQL 8.4.13.1、Node.js 24.18.0 和 TypeScript 5.9.3。交付 [Wrapper 属性](../.mvn/wrapper/maven-wrapper.properties)、[Maven 解析依赖树](../zhixu-server/dependencies.lock) 和 [npm 锁文件](../zhixu-miniapp/package-lock.json)。

### 测试与证据

- 在中文路径以 Microsoft OpenJDK 17.0.19 和 Maven Wrapper 3.9.14 编译、生成依赖树并打包。以 `npm.cmd ci` 和 `npm.cmd run build` 编译并生成小程序 JavaScript、WXML 与 JSON。逐项核对仓库目录、IDEA 文件、Maven POM 和小程序配置的中文名称。
- Windows 原生 MySQL 8.4.13.1 用 ASCII 数据目录完成两轮独立复验。MySQL 启动日志记录完整补丁版本，SQL `VERSION()` 按兼容规则返回 8.4.13。两套空库迁移前表数为 0，启动后 V1 均成功。Failsafe 1 项测试通过，验证 `SELECT 1`、MyBatis 写入和读取中文、异常回滚后探针表行数为 0。JAR 在 18080 启动并返回 `UP`。最后一轮证据位于 `zhixu-server/target/failsafe-reports/` 和本机 `D:/ZhiXu/.local/step06-tools/zhixu-smoke-ecabdb87d83e4eb8b40e01a79efca7c1/`。
- 执行 `mvnw.cmd -B -ntp -f experiments/exam-parser/pom.xml test`，第 05 步的 15 个样本全部通过。报告位于 `experiments/exam-parser/target/surefire-reports/`。

### 待实测、阻塞与下一步

- IDEA 2025.3.4 的项目配置已核对，窗口与最近项目显示待复核。微信开发者工具 CLI 启动提示缺少 Electron，工具内编译和真机待测。当前环境没有 Docker CLI，WSL 查询受限，Linux Compose、生产启动、TLS 和 2 核 2 GB 容量待实测。
- 下一步第 07 步定义 ER 图、数据字典、OpenAPI 和 V2 业务迁移，验证双用户同名资源、复合所有权与跨用户关联。既有校园一站数据的 ID 映射和导入方式仍需明确。解析实施依赖草稿与来源契约、较复杂中文样卷、私有存储与资源限额。
- 第 09–10 步依赖知序 AppID、会话和 TDesign 运行时验证。正式发布依赖个人主体、名称、服务类目、备案、HTTPS 和合法域名。

## 第 07 步 · 数据模型与接口契约 · 2026-12-29

### 完成情况与修改文件

- 工作区指定的 `zhixu-docs/` 缺失。从桌面读到两份同名指南，并核对第 06 步记录、PRD、页面原型和现有迁移。沿用 `D:/ZhiXu/.local/知序` 的单体工程，基线 `a9d80ba` 与目标 GitHub 仓库 `main` 一致。本步提交范围为知序的独立检出。
- [数据模型](model.md) 提供 27 张业务表的 Mermaid ER 图、数据字典、删除及归档策略、查询索引和 API 约定。确定课程可恢复归档、考试绑定稳定试卷 ID、试卷发布快照、题项级错题去重、交卷回执和匿名迁移映射。
- [OpenAPI](openapi.yaml) 定义 56 个路径、80 个操作，覆盖原型列出的全部 63 个不同操作。包含微信登录、建课、考试选卷、文本导入、开始练习、保存答案、交卷、自评和清理回执等示例。
- [V2 业务迁移](../zhixu-server/src/main/resources/db/migration/V2__initial_domain.sql) 追加用户、教务、导入、题库、练习、错题、迁移与删除实体，建立复合所有权、唯一键及分页索引。V1 的 Git blob 仍为 `1193ad191cf49843f67a3a2e767196aa6914a6a0`。[数据库集成测试](../zhixu-server/src/test/java/com/zhixu/DatabaseSmokeIT.java) 补齐本步验收。

### 测试与证据

- [Windows 隔离脚本](../scripts/smoke-windows.ps1) 使用 MySQL 8.4.13.1、独立 ASCII 数据目录和回环端口 13407。迁移前两个 schema 表数合计为 0，Flyway 12.11.0 在两库均成功应用 V1、V2，打包 JAR 在 18407 返回 UP。Java 17 与 Maven Wrapper 下 `-Pmysql-smoke verify` 的 4 项测试全部通过。
- 实际插入两个用户的同名「高等数学」、各自同号题以及同卷分节重号。跨用户学期、排课、试卷和提交引用均被拒绝，同账号跨课程绑卷、空课程绑卷和题项错版也被拒绝。归档后的课程仍保有考试引用。同次练习重复入库提交、同题重复错题聚合、重复错题贡献及重复待办实例均命中唯一键。
- 两种带时间并列的游标查询实测各返回 20 条边界正确的记录。无索引提示的 `EXPLAIN` 分别选择 `ix_exam_page` 和 `ix_paper_course_page`，均为 range 且无 filesort。证据见 `zhixu-server/target/failsafe-reports/` 及本机 `D:/ZhiXu/.local/step07-validation/mysql-acceptance.log`。
- Redocly CLI 2.99.0 校验 OpenAPI 3.1 通过，零告警。Ajv 8.21.0 校验 53 个不同示例均符合对应 schema。按原型核对操作覆盖，按 V2 表名核对 ER 图与数据字典完整性。Mermaid 11.15.0 在本机无界面 Chrome 中渲染成功，SVG 位于 `D:/ZhiXu/.local/step07-validation/zhixu-er.svg`。

### 遗留问题与下一步

- 第 08 步实现统一校验与错误映射、请求号、修订号、幂等记录、日志脱敏及 CI 契约检查。第 09 步接入知序专用 AppID、真实微信换码与会话。各业务模块实现后继续验证 HTTP 级双账号权限、并发交卷、个人数据清理及真机行为。
- 第 11–13 步验证旧课表课程归并和课次展开、旧考试补关联、重复待办转换及匿名迁移。第 15–17 步接入私有存储、文件与结构限额、任务租约与清理，并扩充复杂中文样卷。
- 正式发布仍依赖个人主体、知序名称、服务类目、备案、HTTPS 合法域名、Linux 2 核 2 GB 容量和备份恢复实测。

## 第 08 步 · 后端公共能力与持续检查 · 2026-12-29

### 完成情况与修改文件

- 指定的 `zhixu-docs/` 缺失，查阅桌面两份同名指南、进度及第 07 步契约。沿用 `D:/ZhiXu/.local/知序` 独立检出，起点 `6ac2715` 与 GitHub 知序 main 一致。上层校园一站源码和已有工作区改动保持原状。
- [后端](../zhixu-server/pom.xml)与 `dependencies.lock` 加入 Bean Validation、编译 lint。新增 [common/web](../zhixu-server/src/main/java/com/zhixu/common/web/) 的 ApiError、ApiExceptionHandler、RequestTraceFilter、PageQuery、PageResolver、Revision，统一异常响应、UUID 请求号、分页和强 ETag 校验。新增 `common/IdempotentCreation` 复用 V2 表，在同一事务内去重，暂定 24 小时重放窗口。V1 和 V2 未修改。
- [配置](../zhixu-server/src/main/java/com/zhixu/config/) 的 StartupChecks、TimeConfiguration 与 [资源目录](../zhixu-server/src/main/resources/) 的 Spring 初始化器注册、application 三份配置、logback-spring.xml 和 `common/SafeLog` 实现分环境启动、UTC 会话、上海教学日历、最小存活探针和固定日志字段。
- [测试目录](../zhixu-server/src/test/java/com/zhixu/) 的 IsolatedDatabase、IsolatedDatabaseTest、StartupChecksTest、WebContractTest、DatabaseSmokeIT、HttpSmokeIT 及测试用 `META-INF/spring.factories` 覆盖配置、MVC、真实 HTTP 和数据库隔离。测试只允许回环地址、固定测试账号和库名，拒绝独立 Flyway 连接覆盖。未接入线上库。
- [默认检查](../scripts/check.ps1)、[生产启动断言](../scripts/check-production.mjs)、[契约校验及 npm 锁](../scripts/contract/)、[Windows 全量检查](../scripts/smoke-windows.ps1) 与 [Actions 示例](../.github/workflows/check.yml) 串联构建、静态检查和回归。更新 README、[安装说明](setup.md)，新增[干净检出命令及手工验收](checks.md)。

### 测试与验证依据

- 通过 `git checkout-index --all` 从暂存内容导出无构建产物的源码副本。Java 17、Maven Wrapper 3.9.14、Node 24.18.0、PowerShell 7.6.9 下执行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full`，使用本机 MySQL 8.4.13.1 独立实例、端口 13408 和 18408。20 项单元及 MVC、7 项集成及 15 项解析样卷测试全部通过，无跳过。空库表数 0，两套临时库 V1、V2 成功，回滚后探针行数 0。
- 实测空值、空正文、非法 JSON 和超大分页返回 400 `VALIDATION_ERROR`，非法游标返回 400 `INVALID_CURSOR`。未捕获异常返回 500 `INTERNAL_ERROR`，响应头、正文和日志请求号一致，未发现令牌、查询值、异常正文等测试标记。空配置及部分配置运行 prod JAR 均非零退出，输出所缺配置名，未输出标记密码。
- 健康响应仅 `{"status":"UP"}`，管理目录、组件及敏感端点返回 404。首次脚本对响应类型的判断误报，调整 PowerShell 解析后全量复验通过。单业务 JAR、依赖树、Java lint、严格 TypeScript 编译均通过。OpenAPI 校验覆盖 56 个路径、80 个操作、53 个不同示例、63 个原型操作和 27 张表。CI YAML 解析及 Bash 语法检查通过。
- 主检出额外尝试离线检查时 npm 缓存缺少 yaml，按文档执行 `pwsh -NoProfile -File scripts/check.ps1` 联网复验通过，记录为 `.local/step08-default.log`。本机全量日志为 `D:/ZhiXu/.local/知序/.local/step08-clean.log`。JUnit 明细位于同级 `verify-step08/zhixu-server/target/{surefire-reports,failsafe-reports}/` 和 `verify-step08/experiments/exam-parser/target/surefire-reports/`。Windows JAR 日志在 `D:/ZhiXu/.local/step06-tools/zhixu-smoke-d5b655616c1343af8d0d0fc6a919be65/`。证据目录均未提交。

### 遗留问题、依赖与下一步

- 默认检查首次安装需要 Maven 和 npm 网络或完整缓存。本机 Windows 没有 Docker CLI，Linux Compose 已在 GitHub Actions 验证。存活探针只反映进程状态。生产库 TLS、备份恢复和 2 核 2 GB 容量仍待验证。
- 第 09 步接入知序专用 AppID 和服务端私有配置，完成微信换码、可撤销会话及真实双用户 HTTP 隔离。业务模块逐步接入本人资源复核、游标绑定、条件更新、过期幂等记录清理和并发交卷。第 10 步依赖微信开发者工具与真机。正式上线仍依赖个人主体、服务类目、备案和 HTTPS 合法域名。

### 推送后 CI 复核

- [首轮运行](https://github.com/Tian-917/zhixu/actions/runs/52471863657) 在拉取第 06 步固定的 MySQL 清单时返回 not found，尚未进入测试。更新 [Compose](../deploy/compose.dev.yml) 的镜像索引摘要，保留 MySQL 8.4.13.1。向 Docker 官方 Registry 按摘要读取索引，SHA-256 与配置一致，Linux amd64 版本为 8.4.13.1，子清单请求返回 200。[修复后运行 52472276916](https://github.com/Tian-917/zhixu/actions/runs/52472276916) 对应提交 `a58199e`，Ubuntu 检出、JDK 17、Node.js 24.18.0、临时 MySQL、全量检查与清理步骤均成功。

## 第 09 步 · 微信登录与用户隔离 · 2026-12-29

### 完成情况与修改文件

- 指定的 `zhixu-docs/` 目录缺失，沿用桌面两份同名指南，核对第 08 步进度、V2 迁移和 OpenAPI。知序独立检出 `D:/ZhiXu/.local/知序` 起点为 GitHub main 的 `08340f4`，上层校园一站工作树保持原状。
- [auth 包](../zhixu-server/src/main/java/com/zhixu/auth/) 新增 WechatClient、AuthController、SessionService、SessionInterceptor。后端固定 HTTPS 换码，按 AppID 与 openid 唯一建号，提供登录、当前用户和退出。会话选用 7 天固定有效期，只存 SHA-256 摘要，按请求检查撤销、到期、AppID 和账号状态。复用 V2，未更改迁移和依赖。
- [course 包](../zhixu-server/src/main/java/com/zhixu/course/) 新增 CourseController、CourseService。实现课程详情与 PATCH 作为实际授权路径。按本人和资源 ID 读取及加锁，命中后校验版本，跨用户及缺失统一 404。更新 ApiError、StartupChecks、[OpenAPI](openapi.yaml)、[模型](model.md)和[小程序类型](../zhixu-miniapp/src/api/contracts.ts)。
- [测试目录](../zhixu-server/src/test/java/com/zhixu/auth/) 新增 WechatStub、WechatLoginIT，更新 StartupChecksTest 和[生产检查脚本](../scripts/check-production.mjs)。更新 README、[安装](setup.md)和[检查说明](checks.md)，新增[配置、微信官方依据与真机验收清单](auth.md)。

### 测试与证据

- 在知序检出根目录执行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13409 -HttpPort 18409`。Java 17、MySQL 8.4.13.1、Node 24.18.0。最终 20 项单元和 MVC、14 项集成、15 项解析样卷全部通过，无跳过。空库 V1、V2 均成功，JAR 健康返回 UP。依赖锁、Java lint、TypeScript 构建和契约检查通过，覆盖 56 条路径、80 个操作及 53 个不同示例。
- 7 项登录集成测试通过真实 HTTP 和隔离 MySQL，仅微信端使用回环替身。8 次并发首次登录加一次重登只建 1 个账号，产生 9 条会话。跨 AppID 同 openid 身份独立。失效及重放 code、风控、限流、异常响应、重定向、响应体超时均未错误签发会话。验证退出返回 204、旧令牌 401、其他会话仍有效、到期及 CLOSING 拒绝访问。捕获日志核对请求号，未发现测试密钥、code、session_key 标记或明文令牌。
- 双账号实测 B 读取和修改 A 的课程与缺失 ID 同为 404 NOT_FOUND，提示一致、无 ETag，带正确、错误或缺失 If-Match 均不泄露存在性。A 的数据未变，A 可编辑、归档及恢复。打包检查确认测试类不在 JAR，缺配置、test 和 prod,test 均拒绝启动。
- 本机证据为 `.local/step09-final.log`、`zhixu-server/target/failsafe-reports/com.zhixu.auth.WechatLoginIT.txt`、同目录其余集成报告及后端与解析实验的 `target/surefire-reports/`。临时 MySQL 与 JAR 日志位于 `D:/ZhiXu/.local/step06-tools/zhixu-smoke-266067c2d1984ca19843561545883ce5/`。运行产物不入库。

### 待实测、阻塞与下一步

- 本次未请求真实微信换码，未做真机验收。依赖知序专用 AppID、由后端安全注入的 AppSecret、独立预发布环境、HTTPS 合法域名、可用微信开发者工具和两名体验成员。按[真机清单](auth.md#真机待验)复查冷启动、弱网、多设备、切号缓存及代理和监控脱敏。
- 下一步第 10 步完成原生小程序请求层和 wx.login 联调、统一处理并发失效及退出清缓存。第 11 步接续学期、建课、课程列表、排课和归档关联校验。后续需落地过期会话清理、登录入口限流与第 22 步账号注销流程。正式发布仍依赖平台主体、类目、备案和部署验收。


## 第 10 步 · 小程序基础框架与登录联调 · 2026-12-29

### 完成情况及修改文件

- 独立 Git 根为 `D:/ZhiXu/.local/知序`，起点 `5dd8605` 与知序 GitHub main 一致。指定目录缺失，查阅桌面同名指南及原资料目录 zhixu-docs 的第 10 步，核对已有进度、页面原型和 [OpenAPI](openapi.yaml)。上层校园一站的工作树未改。
- [原生小程序](../zhixu-miniapp/src/) 沿用第 06 步工程，调整 app.ts、app.json、app.wxss，将占位首页移至 pages/home。新增 bank、practice、schedule、me、about、图标、账号面板和课程卡。五个 Tab 可浏览，未接入的业务页保留引导。已核对原 project.config.json 的 projectname、首页和关于页均为「知序」。
- [api](../zhixu-miniapp/src/api/) 新增 config、origins 声明、http、session，补充 contracts 的上传类型。支持 wx.login、Bearer、当前用户核验、退出、手动重试、断网、限流及服务错误反馈。缓存按会话隔离，账号变更时旧回调和缓存句柄失效。文件按契约上传，幂等键由调用方提供。本步不改数据库、后端业务接口或 OpenAPI。
- 前端 package.json、锁文件和 [scripts](../zhixu-miniapp/scripts/) 固定 TDesign 1.12.1、清理输出、按需构建、注入 HTTPS 域名与微信模板样式编译。[客户端测试](../zhixu-miniapp/tests/)、[WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 和 [check.ps1](../scripts/check.ps1) 纳入默认及隔离流程。更新 README、architecture、checks、setup、platform、本进度，新增[预览与排障](miniapp.md)。

### 测试与证据

- 在知序根目录执行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13410 -HttpPort 18410`。Node 24.18.0、Java 17、MySQL 8.4.13.1。13 项客户端、20 项后端单元和 MVC、15 项集成、15 项解析样卷通过，无跳过。OpenAPI 56 条路径和 80 个操作校验通过。V1/V2 成功，回滚行数 0，单 JAR 健康 UP。
- 真实回环 HTTP 和 MySQL 联调使用编译后的会话模块，微信 API 由 Node 适配，微信换码端用第 09 步替身。A 登录、冷启动读 /me、撤销、并发两次 401 仅一次重新登录、再次退出、B 登录和退出通过。另测迟到 401、重复失效、身份不符、A 的迟到响应和缓存写入、断网恢复、429 和 5xx，POST、PUT、DELETE 与上传均未自动重放。
- 执行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1`，微信开发者工具 2.02.2612020 自带 wcc 和 wcsc 编译 9 份 WXML、1 份 WXS、3 份 WXSS 成功。首次调用漏传 WXS，已补齐。首次组件测试缺少 getApp 测试环境，已修复复验。Node 加载 6 页和 3 个组件通过。体验和正式分别以示例域名执行资源构建及包检查，混入开发域名被拒绝，无测试登录开关。已恢复默认游客构建。
- 本机证据位于 `.local/step10-final.log`、`.local/mini-compiler/`、`zhixu-server/target/failsafe-reports/com.zhixu.auth.WechatLoginIT.txt` 和 `D:/ZhiXu/.local/step06-tools/zhixu-smoke-1a5d6ca867ac48bbb7460338d0fa2585/`，均不入库。

### 待实测、阻塞和下一步

- 工具 CLI auto 返回服务端口关闭，未调整安全设置，项目列表显示和模拟器整包运行待人工核验。[N1 公众平台实际登记名称](platform.md)及审核状态未知，待本人独立核对。游客配置未注入真实服务域名。真实微信换码、扫码和双账号真机回归需要知序 AppID、服务端私有配置、预发布 HTTPS 合法域名、成员权限和设备。发布还依赖主体、类目、备案及审核。
- 第 11 步接学期、课程和课表，落实本人数据缓存生命周期。微信 request 类型未列 PATCH，需与课程更新端点确认兼容方案并验证 If-Match。第 16 步落实私有存储、上传后端与限额，当前上传仅做客户端契约测试。离线退出时服务端撤销可能失败，后续验证多设备和会话清理。

## 第 11 步 · 学期、课程与课程表 · 2026-12-29

### 完成情况与修改文件

- 在独立检出 `D:/ZhiXu/.local/知序` 继续第 10 步。开发前工作树干净，GitHub `Tian-917/zhixu` 的 main 与本地均为 `86ed158`。指定的 `zhixu-docs/` 缺失，沿用桌面两份同名指南。未改动上层校园一站的代码或未提交文件。
- [后端课程包](../zhixu-server/src/main/java/com/zhixu/course/) 扩展原 CourseController、CourseService，新增 SemesterController、SemesterService、ScheduleController、ScheduleService 和 AcademicSupport。补齐学期、课程、课次增删改查、当前学期切换、节次模板、分页和按周或校历日期查询。扩展公共 IdempotentCreation 和 ApiError。创建按幂等键重放，编辑及删除校验本人和 If-Match。微信使用 PUT，原 PATCH 保留。
- 追加 [V3 学期归档](../zhixu-server/src/main/resources/db/migration/V3__semester_archive.sql)，保留 V1、V2。删除空学期同时清理节次模板，有课程时转归档。无引用课程允许删除，有排课、试卷等引用时转归档，保留关联和各子项状态。调整学期不能截断已有排课，包括归档课程的排课。
- [小程序源码](../zhixu-miniapp/src/) 更新 app.json、app.wxss、api 下的 contracts、http、session 与新增 academic，更新 course-card、home、schedule、me，新增 semester、course。日程 Tab 直接展示七天课表，可跳转日期、切周、查看冲突、管理课程和多时段。首页按账号和上海日期缓存今日课 30 秒。写请求结束后使缓存失效，旧请求不能回填旧结果。
- 更新 [OpenAPI](openapi.yaml)、[模型](model.md)、[页面](pages.md)、[小程序联调与正常、异常复现步骤](miniapp.md#第-11-步--学期课程与课表复验) 和本进度。测试改动为 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 及 [前端测试目录](../zhixu-miniapp/tests/) 的 http.cjs、academic-http.cjs、calendar.test.cjs、package.test.cjs。

### 测试与回归证据

- 在知序 Git 根目录使用 Java 17、Node 24.18.0、MySQL 8.4.13.1，npm 使用本地缓存。运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13411 -HttpPort 18411`。18 项客户端、20 项后端单元与 MVC、16 项集成、15 项解析样卷共 69 项通过，零跳过。两套空库成功执行 V1–V3，事务回滚探针 0 行，单业务 JAR 健康 UP。Java lint、依赖锁、生产配置拒绝、严格 TypeScript 构建、OpenAPI 56 条路径 86 个操作与 53 个不同示例检查通过。
- `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 通过，编译 12 份 WXML/WXS 和 5 份 WXSS。微信换码使用测试替身，Node 适配微信 API，编译后的请求层和日程页面逻辑连接真实回环 HTTP 与 MySQL。
- 正常用例以 2027-03-01 为首周周一。03-08 页面和接口均为第 2 周，周一只显示双周实验，周末课保留。02-28 和三周学期结束后的 03-22 返回 422，页面清空旧课表并显示提示。同课多时段、时间相接、相邻节次、重叠双方 ID、同节异单双周、地点覆盖及切换学期均通过。
- 异常用例覆盖仅第 2 周却选单周、无效周次、节次倒置或超出模板、模板重叠、缩短学期、删除已引用节次。重放创建、资源已删后重放、过期版本、跨账号读写与游标隔离通过。真实试卷外键阻止课程删除，转为归档并恢复后原卷仍在。课程、节次及排课修改后首页立即刷新，迟到读取不会污染缓存。既有登录续期、退出、上传请求、公共异常、会话隔离及解析样卷回归通过。
- 本机证据为 `.local/step11-final.log`、`.local/mini-compiler/`、`zhixu-server/target/{surefire-reports,failsafe-reports}/` 及 `D:/ZhiXu/.local/step06-tools/zhixu-smoke-982e051bf3b04d9a8dda346add17bbac/`。临时数据库、日志和编译产物未提交。

### 待实测、遗留与下一步

- 尚未在微信开发者工具模拟器或真机完成整页交互与真实换码验收。需知序专用 AppID、预发布 HTTPS 合法域名、服务端微信私有配置及体验成员权限。重点复查日期时间控件、窄屏、真机 PUT 与 If-Match、弱网重试和跨设备刷新。其他设备的修改待 30 秒缓存到期后重进首页可见。
- 旧校园一站匿名数据的课程归并、课次展开与导入仍待迁移流程验证。建卷页面待第 14 步，当前以隔离库试卷验证历史保留。下一步第 12 步「待办与复习任务」，复用本人归属和归档校验，覆盖重复实例去重与完成、撤销。

## 第 12 步 · 待办与复习任务 · 2026-12-30

### 已完成与修改文件

- 查阅桌面两份同名知序指南（项目内缺少指定的 `zhixu-docs/`）、既有进度和第 07 步契约。核对外层工作树及目标远端后，在第 11 步的独立检出 `D:/ZhiXu/.local/知序` 继续，起点 `c801826` 与知序 GitHub main 一致，开发前工作树干净。另一个旧检出 `.local/zhixu-step03` 已快进至该基线。未修改上层校园一站的业务文件或 Git 配置。
- [后端待办包](../zhixu-server/src/main/java/com/zhixu/todo/) 新增 TodoController、TodoService、TodoValues、WeeklySeries。开放 [AcademicSupport](../zhixu-server/src/main/java/com/zhixu/course/AcademicSupport.java) 中复用的归属锁、幂等创建、游标与参数工具。支持增删改查、完成、撤销、可选课程、优先级、截止时间、每周系列及按周序拆分。复用 V2 的系列表与 `(user_id, series_id, occurrence_at)` 唯一键，V1–V3 均未修改。
- [小程序](../zhixu-miniapp/src/) 更新 app.json、api/contracts.ts、pages/schedule/index.wxml，新增 api/todo.ts、pages/todos 和 pages/edit-todo。支持无学期新建、七种视图、按课程筛选、分页、单次和后续范围、删除确认及失败保留输入。试卷选择器仅做契约验证。
- 更新 [OpenAPI](openapi.yaml)、[筛选与系列规则](model.md#第-12-步--待办筛选和修改范围)、[页面](pages.md)、[正常与异常复现](miniapp.md#第-12-步--待办与复习任务复验) 和本进度。修改 [WechatLoginIT、WechatStub](../zhixu-server/src/test/java/com/zhixu/auth/) 与[前端测试](../zhixu-miniapp/tests/)中的 http.cjs、package.test.cjs，新增 todo-http.cjs、todo.test.cjs。

### 测试与回归证据

- Java 17、Node 24.18.0、MySQL 8.4.13.1。最初指定的 Maven 缓存缺少父 POM，改用本机已有默认缓存。沙箱禁止回环访问（10013），通过执行权限审核后，在本机隔离实例运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13412 -HttpPort 18412`。客户端 21、单元及 MVC 20、集成 19、解析样卷 15，共 75 项通过，零跳过。
- 可控时钟覆盖上海午夜前、恰好到期和超时一微秒。当天已逾期仍属今天，完成后不逾期，撤销恢复，清空截止后归入无期限。六路并发完成同一次只增加一次修订、只生成一个下周实例，撤销再完成未改变下周记录。已验证重复创建、同键异参、过期写入、删除后重放、跨周补齐及按原计划生成。
- 编译后的小程序逻辑经微信 API 适配器访问真实回环 HTTP 与隔离 MySQL，微信换码使用测试替身。验证无学期待办、快速点击、取消删除、筛选、拆分保留已完成项、错误回滚、停止、归档暂停与恢复、双用户隔离。既有登录续期、上传请求、学期、单双周和冲突课表、首页缓存、异常响应、解析样卷回归通过。
- 两套空库 V1–V3 迁移成功，回滚探针 0 行，单 JAR 健康 UP，生产配置拒绝、依赖锁、严格 TypeScript 与 OpenAPI 校验通过（56 条路径、88 个操作、72 个原型操作、53 个不同示例）。`pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 编译 14 份 WXML/WXS、6 份 WXSS。证据为本机 `.local/step12-final.log`、`.local/mini-compiler/` 和 `zhixu-server/target/{surefire-reports,failsafe-reports}/`。

### 待实测、遗留与下一步

- 正常用例为每周任务仅改本次、完成、撤销、再次完成和停止后续。异常用例为两端同时编辑，旧版得到 412 且保留输入。详见上述复现步骤。微信开发者工具模拟器、真实换码与真机交互尚待验证，依赖知序 AppID、服务端私有配置和 HTTPS 域名。重点复验日期控件、窄屏、跨午夜刷新和多端弱网。
- 历史重复任务在首屏查询补齐，超长历史的写入量和耗时待容量测试。旧匿名数据迁移、真实试卷与错题选择、交卷提示均未在本步接入。下一步第 13 步实现期末考试、月历、倒计时与冲突检测。第 21 步完成复习目标、课程与首页联动。

## 第 13 步 · 期末考试与倒计时 · 2026-12-30

### 已完成与修改文件

- 继续使用知序独立检出 `D:/ZhiXu/.local/知序`。第 12 步基线 `502a3b2` 与 GitHub `Tian-917/zhixu` 的 main 一致，开发前工作树干净。指定的 `zhixu-docs/` 缺失，按此前记录读取桌面两份同名指南及本仓库进度。保留上层校园一站及其已有改动。
- [后端考试包](../zhixu-server/src/main/java/com/zhixu/exam/) 新增 ExamController、ExamService。实现增删改查、取消恢复、冲突提示与确认、按课程/月份/状态分页及下一场查询。复用 V2 考试表、外键和索引，未改动迁移。提取 common/UtcTime 和 course/AcademicSupport 中的时间处理与归属检查，待办的 TodoValues、TodoService、WeeklySeries 共用。common/web 下的 ApiError、ApiExceptionHandler 支持可选冲突明细。
- [小程序源码](../zhixu-miniapp/src/) 更新 app.json、api/contracts.ts、api/http.ts，新增 api/exam.ts、pages/exams 和 pages/exam。更新 home、schedule、course 页面，提供首页倒计时、进行中卡片、列表、月历、考试录入和课程双向入口。保存前核对时间与科目，编辑和删除校验修订号。
- 修改 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)、[前端测试](../zhixu-miniapp/tests/)中的 http.cjs、package.test.cjs，新增 exam-http.cjs、exam.test.cjs。同步 [OpenAPI](openapi.yaml)、[模型规则](model.md#第-13-步--考试时间与倒计时)、[页面](pages.md)、[正常与异常复现步骤](miniapp.md#第-13-步--期末考试与倒计时复验) 及本进度。

### 测试与回归证据

- 在知序根目录运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13413 -HttpPort 18413`。旧离线缓存缺 TDesign，切回 npm 默认缓存后两轮全量检查通过。最终客户端 24、Java 单元和 MVC 20、集成 21、解析样卷 15，共 80 项通过，零跳过。两套空库 V1–V3 迁移成功，回滚探针 0 行，单 JAR 健康 UP。依赖锁、生产配置拒绝、严格 TypeScript 和 OpenAPI 校验通过，57 条路径、90 个操作、74 个原型操作、54 个不同示例。
- `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 通过，编译 16 份 WXML/WXS、7 份 WXSS。小程序编译后代码通过微信 API 适配器和换码替身访问真实回环 HTTP 及 MySQL。证据位于本机 `.local/step13-final.log`、`.local/mini-compiler/`、`zhixu-server/target/{surefire-reports,failsafe-reports}/`，未提交生成物。
- 正常用例验证 09:00–11:00 与 11:00–12:00 相邻，编辑座位排除自身。异常用例将第二场提前至 10:59，返回 409 和第一场科目及时间，保留输入且库内不变。改回 11:00 可直接保存，确认交叠后保留两场，取消解除冲突，恢复重检。
- 覆盖跨月跨年、闰日、上海零时及一微秒差异、无考试、开始和结束边界、历史不占下一场、归档、删除确认、幂等重放、过期版本和双用户隔离。同账号并发新增相同时段得到一个 201 和一个 409，另一账号同时间可保存。既有登录续期、上传、课程与单双周课表、首页缓存、待办系列与撤销、异常反馈及解析样卷回归通过。

### 待实测、遗留与下一步

- 尚待知序 AppID、微信私有配置、合法 HTTPS 域名及体验成员权限下的真实换码与真机交互。复查窄屏、跨日日期选择、后台返回刷新、弱网确认保存与多端修改。超大月历数据量待容量测试，单次冲突明细最多 100 条。
- 旧匿名数据导入、真实复习卷选择及错题联动待后续步骤。当前保留来源考试 ID 和课程详情入口。下一步第 14 步「个人题库与手工录入」，实现手录、校验、预览和不可变版本。

## 第 14 步 · 个人题库与手工录入 · 2026-12-30

### 已完成与修改文件

- 在独立仓库 `D:/ZhiXu/.local/知序` 继续第 13 步，开始时工作树干净，`1d157cd` 与 GitHub `Tian-917/zhixu` 一致。指定的 `zhixu-docs/` 缺失，按此前记录查阅桌面两份同名指南及本仓库进度。未改动外层校园一站的代码、未提交工作和远端。
- [后端源码](../zhixu-server/src/main/java/com/zhixu/) 新增 paper/PaperController、PaperService，question/Question、QuestionStore，practice/PracticeController、PracticeService。修改 common/web/ApiError。沿用单体、会话归属、幂等键和 V2 表，V1–V3 无变更。支持按课程管理多卷、七种题型、参考答案与解析、复制、发布、历史查询、归档和恢复。发布固定版本，后续编辑创建独立草稿。
- [小程序源码](../zhixu-miniapp/src/) 修改 app.json、app.wxss、api/academic.ts、pages/bank 和 pages/practice/index.wxml。新增 api/paper.ts、pages/paper、pages/paper-edit、pages/practice-session。提供题目与选项重排、分页预览、需自评提示、离开提醒及冲突保留输入。为验证历史绑定，提前接通顺序练习和逐题手动保存。
- 修改 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)、[小程序测试](../zhixu-miniapp/tests/) 的 http.cjs、package.test.cjs，新增 paper.test.cjs 和 paper-http.cjs。更新 [OpenAPI](openapi.yaml)、[数据与并发规则](model.md#第-14-步--手工试卷与顺序练习)、[页面](pages.md)、[正常与异常复验](miniapp.md#第-14-步--个人题库与手工录入复验) 及本进度。

### 测试与回归证据

- 系统 Maven 离线镜像缺少父 POM，使用项目自带 Wrapper。修正初次 TypeScript 类型推断、OpenAPI 示例缩进和单测微信环境初始化后，执行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13414 -HttpPort 18414`。最终客户端 28、Java 单元及 MVC 20、集成 22、解析样卷 15，共 85 项通过，零跳过。两套空库 V1–V3 迁移成功，回滚探针 0 行，单 JAR 健康 UP。依赖锁、生产配置拒绝、严格 TypeScript、OpenAPI 校验通过，57 条路径、91 个操作、76 个原型操作、54 个不同示例。
- `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 编译 20 份 WXML/WXS 和 7 份 WXSS。脱敏检查结果在本机 `.local/step14-verified.log`、`.local/mini-compiler/` 和 `zhixu-server/target/{surefire-reports,failsafe-reports}/`。临时库、日志和构建产物未提交。
- 正常案例通过编译后的小程序页面事件和请求层访问真实回环 HTTP、Spring Boot 和隔离 MySQL。录入单选、多选和无答案简答，重排后预览 3 分，保存发布 V1，作答 2 题。再改题和选项顺序，发布 V2。正确项「4」由 A 移到 B，选项键不变，V1 详情和原练习完整响应与改版前一致。另用隔离库预置提交和成绩，验证改题干、答案、分值及发布新版后，历史提交、作答和原得分保持不变。
- 异常案例覆盖双端改稿，过期写入返回 412 并保留输入。并发保存恰有一份成功，同键并发发布只产生一个版本。覆盖空题干、重复键、答案越界、负分、非法题序、空卷发布、七题型、无答案单选实际保存、归档、复制和跨账号读写。练习响应无参考答案及解析。既有登录续期、上传封装、学期课程、单双周课表、首页缓存、待办重复与撤销、考试月历与冲突、解析样卷回归通过。

### 待实测、阻塞与下一步

- 微信 API 使用测试适配器，换码使用测试替身。真实换码和真机交互仍需知序 AppID、服务端微信私有配置、合法 HTTPS 域名与体验成员权限。待复验窄屏编辑、长卷与弱网、多端冲突、离开提醒和实际请求头。预览分批渲染，整卷读写的容量上限仍待压力测试。
- 第 15 步实现文本导入和人工校对，复用题目校验、稳定选项键与版本发布逻辑。第 18 步补齐自动暂存、题位恢复、答题卡、随机与按题型练习。第 19 步实现交卷、判分及自评给分。本步的历史成绩测试使用预置数据，未执行正式交卷判分流程。

## 第 15 步 · 文本导入与人工校对 · 2026-12-30

### 已完成与修改文件

- 在知序独立检出 `D:/ZhiXu/.local/知序` 续开发。初始工作树干净，GitHub main 与本地均为 `7de0983`。项目未包含指定的 `zhixu-docs/`，按前序记录阅读桌面两份同名指南和本库进度。外层校园一站代码、未提交工作及 Git 配置保持原状。
- [后端 parser 包](../zhixu-server/src/main/java/com/zhixu/parser/) 新增 TextParser、DraftController、DraftService、TextDraftCleanup，修改 common/web/ApiError、paper/PaperService 和 question/Question。纯解析模块按分节、题号和行范围识别七种题型，独立记录题目和参考答案来源。复用 V2 导入稿表、题目校验和首版发布事务，无新增迁移或依赖。支持本人列表、创建去重、条件保存、撤销、确认和过期清理。
- [小程序](../zhixu-miniapp/src/) 更新 app.json、api/paper.ts、pages/bank、course 和 paper-edit，提取 api/question-editor.ts 及 paper-edit/question.wxml。新增 api/draft.ts、pages/paper-import 和 paper-review。支持复制模板、原文对照、定位待校对题、修正、拆分、合并、排除、撤销最近 20 次未保存操作、重开、整卷预览与确认。确认即发布本人可练的首版。
- 更新 [OpenAPI](openapi.yaml)、[数据模型](model.md)、[原型](pages.md)、[验收步骤与模板](miniapp.md#第-15-步--文本导入与人工校对复验) 和本进度。测试修改 WechatLoginIT、http.cjs、package.test.cjs，新增 [TextParserTest](../zhixu-server/src/test/java/com/zhixu/parser/TextParserTest.java)、[draft.test.cjs](../zhixu-miniapp/tests/draft.test.cjs) 和 [draft-http.cjs](../zhixu-miniapp/tests/draft-http.cjs)。

### 测试与回归证据

- Java 17、Node 24.18.0、MySQL 8.4.13.1，npm 使用本机缓存。修正初次编译时页面方法返回类型推断后，运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13415 -HttpPort 18415`。客户端 30、Java 单元及 MVC 25、集成 23、原解析样卷 15，合计 93 项通过，零跳过。两套空库 V1–V3 迁移成功，回滚探针 0 行，单 JAR 健康 UP。
- 严格 TypeScript、依赖锁和生产配置检查通过。`node scripts/contract/validate.mjs` 验证 57 条路径、92 个操作、77 个原型操作和 54 个不同示例。`pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 编译 23 份 WXML/WXS 和 7 份 WXSS。本机证据位于 `.local/step15-final.log`、`.local/mini-compiler/`、`zhixu-server/target/{surefire-reports,failsafe-reports}/`，未提交运行产物。
- 正常案例经编译后页面逻辑、真实回环 HTTP 和隔离 MySQL 验证。三题模板重排选项后正确答案仍跟随稳定键，整卷预览正确。确认前未新增试卷。六路并发确认仅新增一卷一版，回执一致。再发 V2 后重试仍返回 V1。另在事务内确认后强制回滚，新增试卷、版本和题目均为 0，草稿原文保留。
- 异常案例删除第 2 题答案后，三题均保留为空且待校对。人工选择、排除、标无答案后只入库两题，题序连续。覆盖中文标点、CRLF、跨行题干和选项、题内小数、倒序答案、同节重号、分节重号、无题号原文、撤销、过期清理、过期修订、越界行号、错配来源和跨账号拒绝。既有登录续期、上传封装、课程课表、待办、考试、手录、试卷改版、练习历史和原样卷回归通过。

### 待实测、遗留与下一步

- 微信 API 与换码使用测试替身，未完成微信真实登录、模拟器及真机验收。待知序 AppID、服务端私有配置、合法 HTTPS 域名和体验成员就绪后，复验大段粘贴、长卷渲染、弱网确认、离开提醒和跨设备校对。容量上限仍待实测。
- 当前按逐行模板识别，复杂排版及无法可靠定位的内容需对照原文人工修正。草稿可校对 24 小时，确认或删除即清除原文和候选，拆分保留原片段范围。下一步第 16 步「私有文件上传与清理」。PDF、DOCX 的解析任务留到第 17 步复用校对流程。

## 第 16 步 · 私有文件上传与清理 · 2026-12-31

### 已完成与修改文件

- 在知序独立仓库 `D:/ZhiXu/.local/知序` 续开发，起点为与 GitHub main 一致的 `7e7bd75`，工作树干净。仓库缺少指定的 `zhixu-docs/`，按前序记录查阅桌面两份同名指南和本库进度。未修改外层校园一站工程及其 Git 配置。
- [后端文件包](../zhixu-server/src/main/java/com/zhixu/file/) 新增 PrivateStorage、LocalPrivateStorage、FileController、FileService、FileCleanup、DocumentCheck 和 DocxCheck。更新 ZhixuApplication、common/web 下 ApiError 与 ApiExceptionHandler、application.yml、pom.xml、dependencies.lock 和根目录 .gitignore，追加 [Flyway V4](../zhixu-server/src/main/resources/db/migration/V4__private_upload.sql)。沿用 V2 文件、任务、幂等表和现有会话。先登记随机对象，流式写入私有目录，用限时限堆子进程检查 PDF 与 DOCX，校验后原子入队。仅本人可读、可删，取消和失败先撤销可见性，再幂等删除并记录原因和重试时间。
- [小程序](../zhixu-miniapp/src/) 新增 pages/files，修改 app.json、api/http.ts、api/session.ts 及 bank、course、about 的 WXML。复用 FileAccepted 与会话上传封装，接入隐私授权、微信聊天选文件、上传进度、手动重试、取消、恢复状态和删除确认。拒绝授权可继续手录或文本导入。
- [前端测试](../zhixu-miniapp/tests/) 新增 files.test.cjs 和 files-http.cjs，更新 http.cjs 与 package.test.cjs。新增 [DocumentCheckTest](../zhixu-server/src/test/java/com/zhixu/file/DocumentCheckTest.java)，扩展 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)。同步 [OpenAPI](openapi.yaml)、[页面](pages.md)、[模型及清理查询](model.md#第-16-步--私有原件与删除补偿)、[平台核对与复现步骤](miniapp.md#第-16-步--私有文件上传与清理复验) 和本文件。
- 首轮参数沿用指南的 5 MiB、PDF 30 页、DOCX 解压 20 MiB、每人 1 份在途和原件就绪后 24 小时过期。另设滚动 24 小时最多登记 20 份、校验并发 1、子进程堆 80 MiB 和 12 秒超时，待容量实测调整。未完成上传 5 分钟后回收，每分钟扫描到期原件及失败重试，每 5 分钟检查超过一小时的容器接收残件。

### 测试与回归证据

- 2026-12-30 在仓库根目录运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13416 -HttpPort 18416`。解决沙箱临时目录清理权限和非 Web 测试加载上传配置的问题后，最终小程序 33、Java 单元及 MVC 30、集成 27、既有解析样卷 15，共 105 项通过，零跳过。两套空库 V1–V4 迁移成功，回滚探针 0 行，单 JAR 健康 UP。登录、会话隔离、学期课表、待办、考试、手录、练习历史、文本校对与确认回归通过。
- 严格 TypeScript、依赖锁、生产配置检查通过。`node scripts/contract/validate.mjs` 验证 59 条路径、94 个操作、82 个原型操作和 54 个不同示例。`pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 编译 24 份 WXML/WXS 及 7 份 WXSS。直接使用打包 JAR 检查两种合成样卷，均返回校验成功码 40。证据保留在本机 `.local/step16-final.log`、`.local/mini-compiler/` 及 Maven 测试报告，未提交构建产物。
- 正常案例通过编译后页面、微信 API 测试适配器、真实回环 HTTP 及隔离 MySQL 验证。上传合成 DOCX，重进仍显示同一任务，删除后本人读取 410。另验 PDF 本人下载内容一致、匿名 401、另一账号读删 404，同键重放不重复入队。异常案例将 DOCX 作为 PDF 上传，返回 415 FILE_TYPE，无新增任务，原件回收。
- 覆盖超大、空、加密、损坏、页数及解压超限、路径穿越、XML 实体、并发抢占、滚动配额、先取消后上传、响应丢失后取消、迟到回调、过期拒读、临时残件及模拟物理删除失败。首次失败保留 PURGE_PENDING，恢复后第二次清理成功。最终测试目录无原件和接收残件，日志扫描未发现样卷文件名、正文标记或 PDF 签名。

### 待实测、阻塞与下一步

- 微信选文件、上传、中止、网络和隐私相关六份官方文档已核对。当前项目为 `touristappid`，构建未提供服务域名，未检测到可用于验收的真机。微信换码使用测试替身。知序 AppID、服务端私有配置、体验成员、隐私声明、类目和 HTTPS 合法域名就绪后，按复验清单验证 iOS 与 Android 的真实授权、拒绝、弱网与双账号。
- 本地私有存储仅在 dev/test 的 Servlet 环境启用，生产未接入私有存储时上传返回 503。待验证生产桶禁公共访问、Windows 目录权限、受限进程与磁盘容量。特殊 OOXML 格式可能需重新导出。当前完成至校验和排队，第 17 步实现 PDF、DOCX 任务领取、租约、超时重试、解析草稿、人工校对及确认后原件清理。

## 第 17 步 · PDF、DOCX 解析任务 · 2026-12-31

### 已完成与修改文件

- 真正的知序独立仓库在 `D:/ZhiXu/.local/知序`，开始时工作树干净，本地 main 与远端均为 `45a4efb`。仓库未收录 zhixu-docs，已对照本机同名目录下两份指南、桌面版和本库进度。先在同版本本地副本测试，再检查并应用补丁到原独立检出。未修改外层校园一站工程。
- [后端文件包](../zhixu-server/src/main/java/com/zhixu/file/) 新增 DocumentParser、ParseProcess、ParseWorker、JobService 和 JobController。更新 DocumentCheck、PrivateStorage、LocalPrivateStorage、FileService、FileCleanup、ZhixuApplication、ApiError、parser/DraftService、pom.xml 及 dependencies.lock。复用 V2、V4 的表、约束与索引，无新迁移。一个 Spring Boot 入口和一个部署 JAR，PDFBox 3.0.7 和 POI 5.5.1 在限时限内存子进程中提取文字并复用第 15 步拆题。
- MySQL 原子领取，单线程调度，75 秒租约、60 秒解析时限、首次进程异常间隔 5 秒自动重排，累计最多领取 3 次。本人可查、可取消，超时或可恢复失败可按键重试。原件失效或租约撤销后拒绝迟到结果。草稿与原件同到期，重放保留人工修订，确认与发布、清除正文、登记原件清理同事务。已登记且尚未尝试物理清理的原件释放在途名额，删除失败仍占名额。
- [小程序](../zhixu-miniapp/src/) 更新 api/draft.ts、pages/files/index.ts、index.wxml 和 pages/paper-review/index.ts。回到文件页读取服务器当前任务，按 1–12 秒退避轮询，隐藏页面停止轮询，支持失败提示、重试、打开校对稿、查看 PDF 页码和 DOCX 段落位置。
- 测试更新 [DocumentCheckTest](../zhixu-server/src/test/java/com/zhixu/file/DocumentCheckTest.java)、[WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)、[files.test.cjs](../zhixu-miniapp/tests/files.test.cjs) 及 [files-http.cjs](../zhixu-miniapp/tests/files-http.cjs)。更新 [smoke-windows.ps1](../scripts/smoke-windows.ps1)，新增 [measure-parser.ps1](../scripts/measure-parser.ps1)。同步 [OpenAPI](openapi.yaml)、[页面](pages.md)、[数据模型](model.md#第-17-步--文件解析与校对)、[正常与异常复现步骤](miniapp.md#第-17-步--解析任务复验) 和本文件。

### 测试与回归证据

- 在 Windows、Java 17、MySQL 8.4.13.1 上运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -ParserRestart -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step06-tools -DbPort 13417 -HttpPort 18417`。客户端 34、Java 单元及 MVC 33、集成 29、既有样卷 15，共 111 项通过，零跳过。严格 TypeScript、依赖锁、生产配置及契约校验通过，59 条路径、94 个操作。两套空库 V1–V4 迁移成功，回滚探针 0 行。另运行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1`，编译 24 份 WXML/WXS 与 7 份 WXSS。
- 正常案例经编译后文件页面、微信 API 测试适配器、回环 HTTP 与隔离 MySQL 验证。上传 standard.docx 后销毁并重新创建页面，恢复同一任务，读取两题草稿，四路确认只新增一卷，原件读取 410。异常案例 mixed-scan.pdf 保留两题并提示第 2 页，停止自动填充。纯扫描件拒绝，30 页通过预检、31 页拒绝，DOCX 表格按行逐格读取，公式进入人工校对。
- 超时用 1 毫秒限时验证实际子进程终止，取消后无存活子进程。数据库集成测试覆盖并发领取、租约过期恢复、重试键重放、耗尽终止、删除运行中任务、取消待校对稿、跨账号拒绝、重放保留人工修改。真实服务重启结果见下。登录隔离、课程课表、待办、考试、手录、文本导入、答题保存和历史版本回归通过。
- 单解析线程被 DOCX 占用时，现有普通答题接口连续 20 次 HTTP 写入全部 200，修订号逐次递增，P95 14 毫秒、最大 17 毫秒。该组为单机短时功能验证，未覆盖 10 用户 15 分钟容量压测。
- 运行 `pwsh -NoProfile -File scripts/measure-parser.ps1`，打包 JAR 每份自编样卷单独冷启动一次，按 10 毫秒间隔读取 Windows PeakWorkingSet64。下表不含上传、排队和数据库。两轮本机测试所见最高值为 109.97 MiB，以下为原独立检出的复测结果。

| 样卷 | 子进程耗时（毫秒） | 峰值工作集（MiB） |
| --- | ---: | ---: |
| standard.pdf | 1932 | 97.70 |
| mixed-scan.pdf | 1773 | 95.20 |
| scan.pdf | 1437 | 92.17 |
| standard.docx | 1725 | 108.97 |
| formula.docx | 1971 | 105.82 |

重启实测中，脚本在首个打包服务领取合成 DOCX、状态为 RUNNING/1 时强制结束该服务。用同一 JAR、同一临时 MySQL 和私有目录重启，等待 75 秒租约自然失效。第二次领取后输出 `Restart REVIEW/2, drafts=1`，唯一草稿含两题。重启后服务主进程以 `-Xmx384m` 启动，峰值工作集 336.98 MiB。主进程与解析进程分别测量，不能相加作为整机同时峰值。

本机证据保存在 `.local/step17-final.log`、`.local/step17-peaks.log`、`.local/mini-compiler/` 及 Maven 测试报告中。集成测试上传目录剩余 0 个文件，回归日志未命中样卷正文标记、测试上传名或 PDF 签名。临时数据库和日志未提交。

### 待实测、阻塞与下一步

- 仅使用合成文件，微信换码和客户端平台能力使用测试替身。仍为游客 AppID，尚未验收真实微信授权、弱网、iOS 和 Android 真机切后台。生产私有存储未接入时上传仍返回 503。待验证专用 AppID、合法 HTTPS 域名与私有存储权限。
- 不做 OCR，复杂图形、公式、表格和多栏排版需人工核对。80 MiB 为 Java 堆限制，另限制直接内存、元空间和代码缓存。子进程与主应用同系统账号，无独立操作系统权限沙箱。第 24 步在目标 2 核 2 GB 环境验证整机峰值、并发上传预检、长时间答题和备份竞争。
- 下一步第 18 步「刷题、答题卡与续答」，基于已发布的不可变版本完善题序、单题暂存、离线恢复和冲突处理。

## 第 18 步 · 刷题、答题卡与续答 · 2026-12-31

### 已完成与修改文件

- 核对独立仓库 `D:/ZhiXu/.local/知序`。开始时工作区干净，本地与 GitHub Tian-917/zhixu 的 main 均为 `978fb0a`。项目内未收录 zhixu-docs，按原记录查阅桌面两份同名指南和本文件。未改外层校园一站或远程配置。
- [练习后端](../zhixu-server/src/main/java/com/zhixu/practice/) 修改 PracticeController、PracticeService。沿用第 14 步的顺序练习、本人归属锁、单题版本控制及练习专用题面。随机和按题型在创建事务内一次固定版本与连续题序。增加题位更新、总修订号校验，拒绝空题卷及已交卷写入。复用 V2，无需改动迁移。
- [小程序](../zhixu-miniapp/src/) 新增 api/practice.ts，修改 api/paper.ts、api/session.ts、components/account/index.ts、pages/home 和 pages/paper 的 TS 与 WXML，以及 pages/practice 和 pages/practice-session 的 TS、WXML 与 JSON。可选模式，首页和刷题 Tab 续答，答题卡跳转。按账号和练习暂存、重连补发、冲突选择、交卷前同步与漏答检查均已接入。
- [测试](../zhixu-miniapp/tests/) 新增 practice.test.cjs，修改 paper-http.cjs、exam-http.cjs 与 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)。同步 [OpenAPI](openapi.yaml)、[数据模型](model.md#第-18-步--练习会话版本与暂存)、[页面](pages.md)、[正常与异常复验](miniapp.md#第-18-步--刷题与续答复验) 和本文件。

### 测试与回归证据

- 本机 MySQL 在含中文的临时目录启动失败。用 `subst.exe` 将仓库自身的 `.local` 临时映射至空闲 X 盘，运行结束已移除映射。首次联调发现考试脚本重复加载首页时受 Node 模块缓存影响，改为每次加载前清除该页面模块缓存，保留原考试断言。
- 在 PowerShell 7、Java 17、Node 24.18.0、MySQL 8.4.13.1 运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot X:/ -DbPort 13418 -HttpPort 18418`。客户端 40、Java 单元与 MVC 33、集成 30、解析样卷 15，全量通过。两套空库 V1–V4 成功，事务回滚后 0 行，依赖锁和生产配置检查通过，单 JAR 健康 UP。日志在 `.local/step18-regression.log`。
- 补充同账号旧页面乱序回执及多练习隔离断言后，执行 `npm.cmd --prefix zhixu-miniapp run build`、`npm.cmd --prefix zhixu-miniapp test`，客户端 42 通过，合计 120 项，零跳过。执行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 编译 24 份 WXML/WXS 和 7 份 WXSS。执行 `node scripts/contract/validate.mjs` 校验 59 条路径、95 个操作、83 个原型操作。证据在 `.local/step18-client.log`、`.local/mini-compiler/` 和 Maven 测试报告。
- 正常案例从题库发布三题，选随机练习，答题卡跳至第 3 题，保存退出后从首页及刷题重开同一编号。编译页面经微信 API 适配器访问真实 HTTP 和 MySQL，确认题序、题位、按题型筛选及漏答提示，练习响应不含参考答案、解析、来源和自动规则。
- 异常案例在简答题确认后断网修改、退后台，再由另一请求改同题。已确认作答未丢，交卷前检查拦截待同步。恢复后展示两份作答，选本机值后云端修订号为 3，题序未变。另测快速切题、旧回执迟到、账号切换、缓存异常、清空、空卷回滚、并发同版本写入仅一次成功、过期题位、已交卷拒写。登录、课表、待办、考试、题库改版、文本导入、文件上传与解析回归通过。

### 待实测、阻塞与下一步

- 无已知本地开发阻塞。项目仍使用游客 AppID，微信换码及网络事件使用测试适配器。未做真实微信授权、iOS/Android 断网杀进程、双端真机及存储配额极限测试。已验证账号的进程内可离线重开最近练习，冷启动要联网验证原账号再恢复。暂存失败会提示并阻止「保存并退出」，强制结束进程前需确认已同步。
- 本步只检查待同步项和漏答，已交卷场景使用隔离库预置状态。第 19 步接入事务交卷、防重、自动判分、自评和结果页。

## 第 19 步 · 交卷、判分与自评 · 2026-12-31

### 已完成与修改文件

- 核对知序独立检出 `D:/ZhiXu/.local/知序`，起始工作树干净，main 与 GitHub Tian-917/zhixu 同为 `c275735`。仓库未收录 zhixu-docs，按上一步记录查阅桌面两份同名指南及本库进度。外层校园一站工程和远端配置未改。
- [练习后端](../zhixu-server/src/main/java/com/zhixu/practice/) 更新 PracticeController、PracticeService，新增 GradingService、GradeController、WrongOccurrences。复用 V2 约束、账号锁、不可变题目版本和作答修订号。交卷回执、逐题判分、错题贡献和提交状态同事务完成。自评按 If-Match 校验并修正同一题次的错题贡献。更新 question/Question、common/web/ApiError 和 application.yml，处理空白、缺答案和十进制分值，未新增迁移。
- [小程序](../zhixu-miniapp/src/) 修改 api/paper.ts、api/practice.ts、app.json、pages/paper/index.wxml、pages/practice 与 pages/practice-session 的 TS 和 WXML。新增 pages/practice-result 的 TS、WXML、JSON。接入漏答确认、重复点击保护、丢回执重查、交卷记录、单题复核、解析、错题定位和自评冲突重读。
- 新增 [GradingServiceTest](../zhixu-server/src/test/java/com/zhixu/practice/GradingServiceTest.java)，扩展 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 及客户端 [package.test.cjs、practice.test.cjs、paper-http.cjs](../zhixu-miniapp/tests/)。同步 [OpenAPI](openapi.yaml)、[页面](pages.md)、[判分规则](model.md#第-19-步--交卷与自评)、[正常与异常复现](miniapp.md#第-19-步--交卷与自评复验) 和本文件。

### 测试与回归证据

- 初次单测的 8 个文件测试在清理沙箱临时目录时遇到 AccessDeniedException。改用独立本地测试目录。首次全量检查发现注册页数断言仍为 18，更新为 19 并断言结果页路径。
- PowerShell 7、Java 17、Node 24.18.0、MySQL 8.4.13.1。设 TEMP 与 TMP 为 `D:/ZhiXu/.local/step19-tests` 后运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step19-tests -DbPort 13419 -HttpPort 18419`。客户端 44、Java 单元及 MVC 35、集成 32、样卷 15，共 126 项通过，零跳过。两套空库 V1–V4 迁移成功，回滚探针 0 行，依赖锁、生产配置和单 JAR 健康检查通过。
- 另执行 `node scripts/contract/validate.mjs`，59 条路径、96 个操作、84 个原型操作以及 716 处示例通过。执行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1`，通过 25 份 WXML/WXS 与 7 份 WXSS。日志及报告在本机 `.local/step19-regression.log`、`.local/mini-compiler/` 与 Maven target 下，未提交临时库和日志。
- 附录 B 按 B、A、正确、切线斜率作答。六路并发使用三把请求键，只有一份回执、四条判分，第 2 题错一次，初始 2/3 分、66.67%，第 4 题待评。自评 1 分后为 3/4、75%，错题仍为 1。重发和修改原卷再发布后结果一致。按题型另开一题练习，选择 C、A 得满分，两次合计 4/5。交卷事务主动回滚后，提交、判分、错题及贡献均为 0 行。
- 编译页面经微信 API 测试适配器、回环 HTTP 与真实 MySQL 联调。模拟成功交卷后丢失响应，重读状态进入唯一结果。另一端先自评 0.25 分，旧版本改分被拒并显示云端值，重新确认满分后只撤回本题错误。另测无已判题、填空空白、重复键、分值越界与精度、跨账号拒绝、账号切换、未答确认、已交卷拒写及多练习错题累计。原登录、课程课表、待办、考试、题库、文本和文件导入、答题卡与弱网续答回归通过。

### 待实测、阻塞与下一步

- 无已知本地开发阻塞。当前仍为游客 AppID，微信换码、双端操作和丢回执通过测试适配器或并行 HTTP 请求模拟。待正式 AppID 与合法 HTTPS 域名就绪后，复验 iOS 与 Android 真机的网络切换、切后台和双端自评。
- 第 20 步「错题本与重新练习」接入跨卷错题列表、筛选、掌握与移出、历史题面和专用重练入口。本步仅在结果页定位本次错题，用按题型练习验证集合与合计口径。第 21 步接入复习待办完成提示和跨练习统计页。

## 第 20 步 · 错题本与重新练习 · 2026-12-31

### 已完成与修改文件

- 开始时确认独立 Git 根目录为 `D:/ZhiXu/.local/知序`，工作树干净，main 与 GitHub Tian-917/zhixu 均为 `c490a99792efe7fe75879c896ab3f9d8e0cc9bd2`。仓库无 zhixu-docs，已查阅桌面两份同名指南和本库进度。未修改外层校园一站工作树或远端配置。
- [后端练习包](../zhixu-server/src/main/java/com/zhixu/practice/) 新增 WrongBookController、WrongBookService，更新 PracticeService、GradingService、WrongOccurrences。实现按账号与题目版本分页筛选、摘要、固定版本详情、作答历史、笔记、掌握和确认移出。复用练习引擎生成独立单题题序，按本人行锁和原有题次唯一约束处理判分与自评。结果查询关联仍存在的贡献，移出保留原始作答和成绩。
- 新增 [V5 增量迁移](../zhixu-server/src/main/resources/db/migration/V5__wrong_book_filters.sql)，补齐题型高频及状态、课程、试卷、题型最近排序索引。同步 [接口契约](openapi.yaml)、[页面](pages.md)、[计数和版本规则](model.md#第-20-步--错题本与重新练习)、[正常与异常复现](miniapp.md#第-20-步--错题本与重新练习复验) 和本进度。
- [小程序](../zhixu-miniapp/src/) 新增 api/wrong.ts 及 pages/wrongbook、pages/wrong-item 的 TS、WXML、JSON。修改 app.json、api/practice.ts、刷题、考试、课程和结果页入口及结果返回刷新。支持课程与试卷范围、题型筛选、高频或最近排序，冲突后保留未保存笔记并展示云端值。
- 扩展 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)、[DatabaseSmokeIT](../zhixu-server/src/test/java/com/zhixu/DatabaseSmokeIT.java)、[package.test.cjs](../zhixu-miniapp/tests/package.test.cjs) 和 [paper-http.cjs](../zhixu-miniapp/tests/paper-http.cjs)。

### 测试与回归证据

- 首轮全量 128 项通过。随后补充结果页移出返回刷新、取消移出和最新重练改分回退测试。复跑中结果页两个回调触发 TS7006，补充生命周期及行类型并使用已声明类型的响应数据，重新编译通过。
- 使用 PowerShell 7、Java 17、Node 24、MySQL 8.4.13.1。临时把独立仓库的 `.local` 映射到空闲 X 盘，TEMP 和 TMP 指向 X:/。运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot X:/ -DbPort 13420 -HttpPort 18420`。客户端 45、Java 单元与 MVC 35、集成 35、解析样卷 15，共 130 项通过，零跳过。两套空库 V1–V5 迁移通过，回滚探针 0 行，依赖锁、生产配置及单 JAR 健康检查通过。已解除临时映射。
- `node scripts/contract/validate.mjs` 校验 59 条路径、97 个操作、86 个原型操作及 726 处示例。执行 `npm.cmd --prefix zhixu-miniapp run build` 与 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1`，编译 27 份 WXML/WXS 和 7 份 WXSS。证据保留在本机 `.local/step20-verified.log`、`.local/mini-compiler/` 和 Maven target 下。
- 正常案例用附录 B 自评至 3/4 后对第 2 题以 WRONG_RETRY 选 C、A，得 1/1，合计满分 4/5。页面联调用编译产物经微信 API 适配器访问真实回环 HTTP 和 MySQL。改版后仍读旧题，重练答对不加次，手动掌握再错从 1 次增至 2 次并回到待掌握，笔记保留。取消移出保持原状，确认移出后原成绩保留。
- 异常案例覆盖笔记版本冲突、双击重练、同次交卷重发、移出后旧低分重发和独立再错。自评低分互改不加次，纠正最近题次后恢复先前错误时间。B 账号对 A 的详情、历史、编辑、移出、重练均被拒。验证筛选游标和 500 行样本的题型高频、最近排序 EXPLAIN。登录、课表、待办、考试、题库改版、文本与文件导入、弱网续答、交卷判分及自评回归通过。

### 待实测、阻塞与下一步

- 无已知本地开发阻塞。仍使用游客 AppID。微信换码、双端竞争和点击由适配器或并行请求模拟，尚未在正式账号、合法 HTTPS 域名、iOS 和 Android 真机验证页面渲染、返回栈、网络切换和双端操作。
- 下一步为第 21 步「课程联动、首页与统计」。待办目标、交卷完成提示及统计页留待该步处理。

## 第 21 步 · 课程联动、首页与统计 · 2027-01-01

### 已完成与修改文件

- 核对独立检出 D:/ZhiXu/.local/知序，起始 main 与 GitHub Tian-917/zhixu 均为 baea7c1，工作树干净。两份 zhixu-docs 指南在仓库中缺失，沿前几步记录查阅桌面同名文档。本步保留外层校园一站的代码、未提交变更及远端。
- [后端](../zhixu-server/src/main/java/com/zhixu/) 新增 overview/OverviewController、OverviewService、StatisticsService。接入 GET /home、/courses/{id}/summary 和 /statistics。调整 course/ScheduleService、exam/ExamService、practice/PracticeService、WrongBookService、GradingService、todo/TodoService、TodoValues 和 WeeklySeries。复用课表冲突、倒计时、重复待办补齐和历史判分。新增 [V6 迁移](../zhixu-server/src/main/resources/db/migration/V6__review_targets.sql)，记录重练来源和待办修改时间。
- [客户端](../zhixu-miniapp/src/) 新增 api/overview.ts 和 pages/statistics，修改 app.json、api/practice.ts、api/todo.ts 与 home、course、me、exam、paper、wrong-item、todos、edit-todo、practice-result。按考试编号定位推荐卷，待办可选择、预填、跳转或解除复习目标。交卷结果用版本号逐条确认完成，也可稍后处理。首页看当前学期，统计默认含归档历史，可按课程、卷和上海日期筛选。
- [客户端测试](../zhixu-miniapp/tests/) 新增 overview.test.cjs，更新 academic-http.cjs、exam-http.cjs、paper-http.cjs、package.test.cjs。后端扩展 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java) 和 [DatabaseSmokeIT](../zhixu-server/src/test/java/com/zhixu/DatabaseSmokeIT.java)。同步 [接口契约](openapi.yaml)、[原型](pages.md)、[统计规则](model.md#第-21-步--首页课程与统计)、[完整演示与正常异常复现](miniapp.md#第-21-步--课程联动首页与统计复验) 以及本文件。

### 测试与回归证据

- 初次 TypeScript 编译在课程页出现 TS2347，补充生命周期返回类型后通过。首次沙箱连接回环 MySQL 被拒绝（10013），获准后在本机隔离库执行。最初 500 份练习均属于同卷，优化器采用 ix_practice_page，单卷索引断言失败。改为多卷样本并对单卷直接按时间和编号倒序取一条。全量复测 134 项通过。随后补充目标加载失败时阻止保存、删除来源考试后回到课程、归档课程试卷入口保护。
- MySQL 8.4.13 通过同一事务连接的 SHOW SESSION STATUS LIKE 'Com_select' 取差值。教学周内 1 门课与 51 门课（额外 50 条当天课次）两组，首页均 9 次，全账号统计均 2 次，无来源考试的课程汇总均 11 次。计数含本人锁查询，不含会话鉴权与重复任务补写。课程和试卷统计筛选各增加一次归属校验。500 份练习中 400 份有回执，EXPLAIN 时间窗口命中 ix_submission_time，续答和单卷进度分别命中 ix_practice_status_page、ix_practice_paper_page。上述三条索引探针均无 filesort。多卷窗口排名仍需按本人记录量评估耗时。
- 附录 B 四题依次答 B、A、正确、切线斜率，初始满分 2/3，待评 1，自评满分后 3/4。重练第 2 题选 C、A 后合计 4/5（80%），原卷已答 4/4。自评改为 0.25 后综合正确率 60%。验证同卷多交、同次重发、全待评、已判漏答、空库和空窗口、上海午夜、学期切换、课程与试卷归档、错题移出、跨账号和跨课程拒绝。
- 编译小程序经微信 API 适配器访问回环 HTTP 和真实 MySQL。三题样卷从首页考试进课程、加入待办、交卷、稍后处理、完成、旧版错题重练后核对首页与课程待办。另一端先解除错题目标，旧提示完成返回 412，刷新后消失，任务未误完成。登录、课表、重复待办、考试冲突、题库改版、文本及文件导入、断网续答、判分与错题历史回归通过。
- 最终验证使用 PowerShell 7、Java 17、Node 24 和 MySQL 8.4.13。TEMP、TMP、ScratchRoot 均为 D:/ZhiXu/.local/step21-tests，npm 使用本机离线缓存。运行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step21-tests -DbPort 13421 -HttpPort 18421`。客户端 48、Java 单元与 MVC 35、集成 37、解析样卷 15，合计 135 项通过，零跳过。两套空库 V1–V6 迁移成功，事务回滚探针 0 行，依赖锁、生产配置检查和单 JAR 健康 UP 通过。
- `node scripts/contract/validate.mjs` 校验 59 条路径、97 个操作、86 个原型操作和 726 处示例。运行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 通过 28 份 WXML/WXS 和 7 份 WXSS。核对 UTF-8 和新增文档文件链接。证据在本机 .local/step21-verified.log、.local/mini-compiler/ 及 Maven target 测试报告。

### 遗留问题、阻塞与下一步

- 无已知本地功能阻塞。仍为游客 AppID，登录换码、双端竞争和时间切换使用测试适配器、独立请求或可控时钟。正式账号、合法 HTTPS 域名及 iOS / Android 真机上的返回栈、长列表和跨日切前台待实测。查询次数已验证，尚未测生产规模大题库、超长重复任务补齐和多卷排名的资源开销。
- 第 22 步「隐私、删除与权限复核」盘点数据流、SDK、隐私说明和后台配置，补数据删除与注销回执，复测对象、任务、统计和缓存清理及跨账号权限。

## 第 22 步 · 隐私、删除与权限复核 · 2027-01-02

### 已完成与修改文件

- 继续在 D:/ZhiXu/.local/知序 开发，初始工作树干净，main 和 GitHub Tian-917/zhixu 的 HEAD 均为 1bdde88。仓库未包含 zhixu-docs，按前序记录从桌面读取两份同名指南。外层校园一站的未提交工作与远端保留。
- [复核报告](privacy-review.md) 已列数据流、SDK、期限、授权、实际接口矩阵、删除与恢复步骤、正常及异常复现、后台本人核对项。[面向用户的草案](privacy-notice-draft.md) 保留主体等未知项。同步 model.md、pages.md、openapi.yaml 和本文件。
- [单体后端](../zhixu-server/src/main/java/com/zhixu/) 新增 privacy 下的 PrivacyController、PrivacyService、Erasure、DeletionWorker、DeletionReplay 和 ImportRemoval。更新 ZhixuApplication、auth/SessionInterceptor、file/FileCleanup、parser/DraftService 与 TextDraftCleanup，追加 [V7 迁移](../zhixu-server/src/main/resources/db/migration/V7__privacy.sql)。新增 [台账导出 SQL](../scripts/export-deletions.sql)，更新 scripts/contract/validate.mjs、scripts/smoke-windows.ps1。
- [客户端](../zhixu-miniapp/src/) 新增 api/privacy.ts、pages/privacy 的 TS、JSON、WXML。修改 api/http.ts、api/session.ts、app.json、components/account 以及 me、about、paper 页面。支持匿名阅读、反馈、本机清理、学习数据或全量云端清理、注销二次确认和原设备回执查询。单卷删除有预览、版本保护和重放处理。
- 测试扩展 [WechatLoginIT](../zhixu-server/src/test/java/com/zhixu/auth/WechatLoginIT.java)、[客户端测试目录](../zhixu-miniapp/tests/) 下的 package.test.cjs、paper-http.cjs、files-http.cjs，新增 privacy.test.cjs。

### 测试与回归证据

- 首轮 A/B 矩阵排课夹具漏填 weekPattern，触发 400。补齐 ALL 后验证 404。首次全量测试指定的旧 npm 缓存缺 TDesign，改为本机用户缓存并匹配 npmjs.org 的离线包，未改变依赖版本。后续全量回归通过。
- Windows PowerShell 7，Java 17，Node 24，MySQL 8.4.13。TEMP、TMP 和 ScratchRoot 使用 D:/ZhiXu/.local/step22-tests。执行 `pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64 -ScratchRoot D:/ZhiXu/.local/step22-tests -DbPort 13422 -HttpPort 18422`。客户端 50、Java 单元与 MVC 35、集成 43、解析样卷 15，合计 143 项通过，零跳过。两库 V1–V7 迁移、回滚探针 0 行、依赖锁、生产配置、单 JAR 健康 UP 和无 Web 离线删除重放通过。
- `node scripts/contract/validate.mjs` 验证 59 条路径、97 个操作、86 个原型操作、726 处示例与 28 张表的图和字典。实际 94 个 MVC 操作，3 个 local-imports 操作仅预留契约。运行 `pwsh -NoProfile -File zhixu-miniapp/scripts/compile-wechat.ps1` 通过 29 份 WXML/WXS 和 7 份 WXSS。UTF-8 与本地文档链接已核对。
- 正常案例拒绝文件授权后手录、发布、交卷；单卷取消删除保持原样，删除后练习和错题清零，考试、重复规则与待办解除关联。异常案例模拟旧预览失效、响应丢失、凭证错误和对象删除失败。注销后两个旧会话均返回 401，原件匿名 401、跨账号 404。对象删除受阻返回 FAILED，解除阻塞后 DONE。隔离重放验证恢复到确认前的稿件、原件、任务撤销，重放去重保护后续新数据。登录、课表、待办、考试、导入、续答、判分、错题、首页和统计未见回归。详见[复现步骤](privacy-review.md#复现与回归)。

### 待实测、阻塞和下一步

- 正式主体、联系方式、服务商和地域、日志与备份期限由本人核实。在线微信文档本次抓取失败，使用项目已有资料、本地类型和编译产物复核。微信后台、真实换码和 iOS/Android 体验版尚未实测。
- 本机私有存储限 dev/test，生产存储适配、反向代理与对象层匿名拒绝、异机增量日志及删除台账连续性均待部署验证。回执默认 30 天，备份建议 7 天。缺完整恢复依据禁止开放流量。其他设备离线作答需在相应设备清理。
- 下一步第 23 步「全链路测试与发布候选」，复用权限和清理矩阵，补多端、断网、回退及发布证据。第 24 步验证大账号清理事务、扫描和统计在 2 核 2 GB 下的成本，第 26 步演练完整备份恢复。
