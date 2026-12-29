# 知序安装、构建与复验

Git 根目录使用 `知序`。本次检出位于 `D:\ZhiXu\.local\知序`。仓库内的 [IDEA 项目名](../.idea/.name)、[Maven 显示名](../zhixu-server/pom.xml) 和 [微信工具项目名](../zhixu-miniapp/project.config.json) 都是「知序」。

## 工具及安装来源

| 工具 | 实际版本或部署目标 | 来源与本机核对 |
| --- | --- | --- |
| Windows、PowerShell、Git | Windows 11 x64、PowerShell 7.6.9、Git for Windows 2.33.1.windows.1 | 复用本机安装，分别由 Maven 的 OS 输出、`$PSVersionTable.PSVersion`、`git --version` 核对。[PowerShell 发布](https://github.com/PowerShell/PowerShell/releases) [Git for Windows](https://gitforwindows.org/) |
| Microsoft OpenJDK | 17.0.19+10 LTS | 复用 `C:\Users\User\.jdks\ms-17.0.19`，`java -version` 与 Wrapper 输出一致。[Microsoft 历史版本](https://learn.microsoft.com/java/openjdk/older-releases) |
| Maven Wrapper | Wrapper 3.3.4，Maven 3.9.14 | Apache Maven Central 分发包，由 [Wrapper 属性](../.mvn/wrapper/maven-wrapper.properties) 固定 URL 和 SHA-256，下载包另与 Central 的 SHA-512 比对。[Apache Maven Wrapper](https://maven.apache.org/wrapper/) |
| Node.js、npm | 24.18.0 LTS、11.16.0 | 复用 `D:\Node.js`，以 `node -v`、`npm.cmd -v` 核对。[Node 发行包](https://nodejs.org/en/download/archive/v24.18.0) |
| IntelliJ IDEA | 2025.3.4，构建 `IU-253.32098.37` | 读取现有安装的 `product-info.json` 和 `build.txt`，目录历史名称为 2025.3.2。[JetBrains 下载](https://www.jetbrains.com/idea/download/other.html) |
| 微信开发者工具 | Windows 2.02.2612020 | 读取 `D:\微信web开发者工具\resources\app.asar.unpacked\package.json`，以应用包的完整版本为准。[官方发行渠道](https://developers.weixin.qq.com/miniprogram/dev/devtools/download.html) |
| MySQL Community | 8.4.13.1，经典 `SELECT VERSION()` 显示 8.4.13 | 本次下载 Oracle 的 [Windows ZIP](https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.13.1-winx64.zip)，SHA-256 为 `b96b13299bd0e74deaf543ae77d7aea5dac57bfae24ae30902d8899912a43382`。启动日志显示 `Server version with update: '8.4.13.1'`。部署开发库镜像固定在 [Compose](../deploy/compose.dev.yml)。[Oracle 版本格式说明](https://dev.mysql.com/doc/relnotes/mysql/8.4/en/news-8-4-13.html) [Docker Official Image](https://hub.docker.com/layers/amd64/mysql/8.4.13/images/sha256-8ab06871f85315a16804c7d32308089e969b40760267cac32ba7f7c5e62de090) |
| Docker Compose | 目标插件 5.6.0，当前 `docker` 命令不可用 | Windows 用 Docker Desktop，Linux 按发行版安装 Engine 和 CLI，再用 Docker 官方发行包安装固定版本 Compose 插件。实际 Engine 与宿主机版本在部署验收记录。[Compose 安装](https://docs.docker.com/compose/install/linux/) |

已安装工具的原始安装器来源未留档，表中的链接用于复装。锁和环境变量说明见 [版本基线](architecture.md)。

第 08 步起，健康探针只返回状态。当前一键命令见[持续检查与隔离测试](checks.md)。

## Windows PowerShell 实际命令

在仓库根目录运行。命令用 PowerShell 7.4 以上版本，Maven 的 `-D...` 参数以一个完整字符串传入。

```powershell
Set-Location -LiteralPath 'D:\ZhiXu\.local\知序'
$env:MAVEN_OPTS = '-Dfile.encoding=UTF-8'
.\mvnw.cmd -v
.\mvnw.cmd -B -ntp -f zhixu-server/pom.xml compile org.apache.maven.plugins:maven-dependency-plugin:3.9.0:tree '-DoutputFile=dependencies.lock'
Push-Location zhixu-miniapp
npm.cmd ci --ignore-scripts --no-audit --no-fund --cache 'D:/ZhiXu/.local/step06-npm'
npm.cmd run build
Pop-Location
pwsh -NoProfile -File scripts/smoke-windows.ps1 -MySqlHome 'D:/ZhiXu/.local/step06-tools/mysql-8.4.13.1-winx64' -ScratchRoot 'D:/ZhiXu/.local/step06-tools'
```

首次创建锁文件执行了 `npm.cmd install --package-lock-only --ignore-scripts --no-audit --no-fund --cache 'D:/ZhiXu/.local/step06-npm' --registry https://registry.npmjs.org`。后续按锁用 `npm ci`，新环境可省略自定义缓存参数。没有全局 Maven 的机器仍可使用 Wrapper。

冒烟脚本在 ASCII 临时目录初始化一个回环监听的独立 MySQL，并新建 `zhixu` 和 `zhixu_smoke`。它通过 MySQL 客户端核对初始表数为 0，执行 `mvnw.cmd -B -ntp -f zhixu-server/pom.xml -Pmysql-smoke verify`，并以 `java -jar` 启动同一 JAR。首次用中文数据目录时，原生 MySQL 后台进程退出且未生成日志。改用 ASCII 数据目录后复验，应用源码、Maven 构建和小程序构建仍在中文检出中。脚本生成随机临时凭据并在退出时回收进程。默认端口为 13306 和 18080，冲突时可通过 `-DbPort`、`-HttpPort` 指定空闲端口。

第 06 步的历史输出为空库表数 `0`，两套库的 `flyway_schema_history` 均为 V1 成功，回滚后探针表行数 `0`，以及 `{"groups":["liveness","readiness"],"status":"UP"}`。探针在事务中实际写入并读取「知序」，抛出异常后用 JDBC 在事务外复查。JUnit 明细见 `zhixu-server/target/failsafe-reports/`，其他日志由脚本打印实际路径。

IDEA 用 **Open** 打开仓库根目录，确认 Maven 已关联 `zhixu-server/pom.xml`，项目与 Maven 运行 JDK 选 Java 17。重开项目，对照窗口及 **Recent Projects** 中的「知序」。微信开发者工具导入 `zhixu-miniapp` 根目录并使用项目配置中指向的 `dist/`。首次本地导入可用游客模式；真实 AppID 由知序项目管理员配置，后续验证预览与真机。IDEA 与微信项目名称已按配置核对，软件界面仍需核对。

## Linux 构建及开发库复验

Linux 使用 UTF-8 locale 和区分大小写的路径，执行 `./mvnw` 与 `npm`。在构建机器安装 JDK 17 和 Node.js。部署机器执行已构建的 JAR，微信开发者工具留在工作站。生产使用持久化数据目录和受限环境变量，从代理入口提供 HTTPS，数据库不映射到公网。

```bash
./mvnw -B -ntp -f zhixu-server/pom.xml package
(cd zhixu-miniapp && npm ci --ignore-scripts --no-audit --no-fund && npm run build)

read -rs -p 'Development DB password: ' ZHIXU_DB_PASSWORD; printf '\n'
read -rs -p 'Development root password: ' ZHIXU_DB_ROOT_PASSWORD; printf '\n'
export ZHIXU_DB_PASSWORD ZHIXU_DB_ROOT_PASSWORD
docker compose -p zhixu-dev -f deploy/compose.dev.yml up -d --wait
SPRING_PROFILES_ACTIVE=dev java -jar zhixu-server/target/zhixu-server-0.1.0-SNAPSHOT.jar
```

另开终端执行 `curl -fsS http://127.0.0.1:8080/actuator/health`。Compose 只在空数据卷初始化数据库和账号，二次启动复用已初始化的卷。Windows 使用已有容器环境时，可用同一 Compose 文件，先在 PowerShell 用 `$env:` 设置对应环境变量。密码也可存入被忽略的本机副本并以 `docker compose --env-file <本机文件>` 加载，JAR 的环境变量需由当前进程另行提供。

Linux 的隔离事务验证可在已设置上述密码的 shell 用独立的 Compose 项目与卷复验。

```bash
smoke_project="zhixu-smoke-$(date +%s)"
ZHIXU_DB_NAME=zhixu_smoke ZHIXU_DB_USER=zhixu_smoke ZHIXU_DB_PORT=13307 \
  docker compose -p "$smoke_project" -f deploy/compose.dev.yml up -d --wait
ZHIXU_SMOKE_DB_PASSWORD="$ZHIXU_DB_PASSWORD" ZHIXU_DB_PORT=13307 \
  ./mvnw -B -ntp -f zhixu-server/pom.xml -Pmysql-smoke verify
docker compose -p "$smoke_project" -f deploy/compose.dev.yml down
```

生产启动时提供 `ZHIXU_DB_URL`、`ZHIXU_DB_USER`、`ZHIXU_DB_PASSWORD` 和[微信后端配置](auth.md) `ZHIXU_WECHAT_APP_ID`、`ZHIXU_WECHAT_APP_SECRET`，根据数据库证书配置 `sslMode=VERIFY_IDENTITY`。回环开发 profile 的 JDBC 参数仅用于本地。首次发布前在目标 Linux 主机验证 Docker 版本、镜像拉取、容器启动、权限、TLS、容量和备份恢复。本次 Windows 的 WSL 列表查询返回 `E_ACCESSDENIED`，Docker/Compose 和 Linux 命令未执行。第 10 步已调用微信开发者工具自带的模板和样式编译器。CLI 帮助可用，服务端口关闭。模拟器、IDEA 界面、真机和真实平台配置待实测，见[预览与排障](miniapp.md)。
