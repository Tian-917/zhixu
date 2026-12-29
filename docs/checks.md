# 第 08 步 · 公共后端与持续检查

## 从干净检出验证

准备 Git、JDK 17、Node.js 24.18.0、npm 11.16.0 和 PowerShell 7.4 以上版本。Wrapper 下载 Maven 3.9.14。首次运行需能访问 GitHub、Maven Central 和 npm。版本及来源见[安装与复验](setup.md)。在新目录运行以下命令。

```powershell
git clone https://github.com/Tian-917/zhixu.git 知序
Set-Location 知序
pwsh -NoProfile -File scripts/check.ps1
```

默认命令不连数据库。它会清理后端构建目录，执行 Java 编译和 lint、单元及 MockMvc 测试、单 JAR 数量及依赖树比较、JAR 测试类排除及五组启动失败验证、解析样本回归、OpenAPI 引用和示例检查、页面操作与模型字典核对、小程序严格 TypeScript 编译、构建产物和会话测试。加 -MySql 时还通过 Node 运行[编译后的客户端 HTTP 联调](miniapp.md)。两个 npm 项目都用锁文件重新安装依赖。任一阶段失败都会退出并返回非零状态。

### Windows 全量复验

解压 MySQL Community 8.4.13.1 Windows ZIP 后把路径替换为含 `bin/mysqld.exe` 的目录。临时目录使用可写的 ASCII 路径，不要指向已有 MySQL 数据目录。以下命令包含默认检查。

```powershell
pwsh -NoProfile -File scripts/smoke-windows.ps1 -Full -MySqlHome 'D:/tools/mysql-8.4.13.1-winx64' -ScratchRoot 'D:/Temp' -DbPort 13408 -HttpPort 18408
```

脚本使用随机目录和临时密码，在 127.0.0.1 启动独立 MySQL。集成测试只连接 `zhixu_smoke`，另一个临时库 `zhixu` 供 dev JAR 验证启动与迁移。结束时停止进程并移除凭据文件，数据目录及日志保留在命令打印的路径。只运行后端和数据库验证时可省略 `-Full`。

### Linux 和 GitHub Actions

在检出根目录使用 Bash、PowerShell 及 Docker Compose v2。下面的子 shell 为每次运行创建独立卷，退出只清理该项目。端口冲突时修改 `ZHIXU_DB_PORT`。

```bash
(
  set -euo pipefail
  export ZHIXU_DB_NAME=zhixu_smoke ZHIXU_DB_USER=zhixu_smoke ZHIXU_DB_PORT=13307
  export ZHIXU_DB_PASSWORD="$(openssl rand -hex 24)"
  export ZHIXU_DB_ROOT_PASSWORD="$(openssl rand -hex 24)"
  export ZHIXU_SMOKE_DB_PASSWORD="$ZHIXU_DB_PASSWORD"
  compose=(docker compose -p "zhixu-test-$(openssl rand -hex 8)" -f deploy/compose.dev.yml)
  trap '"${compose[@]}" down -v' EXIT
  "${compose[@]}" up -d --wait --wait-timeout 120
  env -u ZHIXU_DB_PASSWORD -u ZHIXU_DB_ROOT_PASSWORD -u ZHIXU_DB_USER pwsh -NoProfile -File scripts/check.ps1 -MySql
)
```

[CI 工作流](../.github/workflows/check.yml) 在推送和拉取请求时执行同一流程，仓库权限只读，无需生产凭据。Maven 的 `mysql-smoke` profile 启用 Failsafe，Spring 的 `test` profile 由集成测试指定。测试类路径的[初始化器](../zhixu-server/src/test/java/com/zhixu/IsolatedDatabase.java)在 Spring 创建业务 Bean 前固定数据源，拒绝非测试环境和额外 JDBC、JNDI、Flyway 连接设置。主机、库名、账号固定，端口只接受 1–65535，密码只读 `ZHIXU_SMOKE_DB_PASSWORD`。不要把测试端口转发到其他数据库。

## 手工核验和证据

- 在没有数据库和微信配置的新终端执行 `java -jar zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod`，预期非零退出并列出 `ZHIXU_DB_URL`、`ZHIXU_DB_USER`、`ZHIXU_DB_PASSWORD`、`ZHIXU_WECHAT_APP_ID`、`ZHIXU_WECHAT_APP_SECRET`。默认 profile 为 prod。运行 `node scripts/check-production.mjs` 可重复验证空配置、带标记密码的部分配置、缺 AppSecret 和禁用测试身份，子进程不继承业务配置。登录与课程权限用例见[第 09 步](auth.md)。
- 按[安装说明](setup.md)启动 dev 后执行 `curl -i http://127.0.0.1:8080/actuator/health`，预期 HTTP 200、服务端生成的 `X-Request-Id` 和唯一字段 `{"status":"UP"}`。该探针用于进程存活检查，数据库就绪度另由迁移和 SQL 冒烟验证。管理目录、组件、环境和指标端点应返回 404。
- `zhixu-server/target/surefire-reports/` 记录参数、分页、请求号、异常映射、配置和隔离负例，`zhixu-server/target/failsafe-reports/` 记录真实 HTTP、脱敏、事务和 MySQL 结果，`experiments/exam-parser/target/surefire-reports/` 记录样卷检查。仅测试类路径包含模拟接口。报告和日志只在本机检查。

## 后续模块接入

- 控制器使用 `@Valid @RequestBody` 和约束注解，成功正文遵循 [OpenAPI](openapi.yaml)。错误由 `ApiExceptionHandler` 返回 `code`、固定提示及与响应头相同的 `requestId`。空值、格式错误或过大 limit 返回 400 `VALIDATION_ERROR`。未知异常返回 500 `INTERNAL_ERROR`。日志仅允许请求号、状态、耗时、固定事件、异常类及缺失配置名等字段。第三方日志只保留级别、时间与记录器等元数据，不输出原文及堆栈。
- 列表方法直接声明 `PageQuery`，省略 limit 时取 20，范围 1–100。重复、空白或过长的 cursor 返回 400 `INVALID_CURSOR`。查询用 `fetchSize()` 多取一条，交给 `page(rows, encode)` 生成 `items`、`nextCursor`。各模块需将游标绑定本人、筛选条件和稳定排序键。时间点使用 UTC，教学日历使用 `TimeConfiguration.CAMPUS_ZONE`。
- 更新时用 `Revision.etag`、`requireMatch`，在行锁或条件更新下校验版本。创建时调用 `IdempotentCreation.create`，由服务端传入已认证用户、操作名、含路径参数的规范化输入及同事务写入函数。沿用 V2 表，按用户锁串行创建，同键异参返回 409。当前选择 24 小时重放窗口，过期同键允许重新创建。返回 ID 后仍须按所有者读取资源，已清理时返回 410。到期记录批量清理、交卷和确认导入的独立业务键由后续模块实施。
