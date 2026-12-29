# 知序架构与版本基线

知序包含一个 Spring Boot 进程、一个可部署 JAR 和一个 MySQL 业务库。微信小程序通过 HTTPS 访问后端。Linux 部署由 Nginx 提供 HTTPS 入口，MySQL 与私有对象存储提供基础设施。第 06 步已接通数据库迁移与健康检查，接口契约和业务表从第 07 步开始。

| 路径 | 职责 |
| --- | --- |
| [zhixu-server](../zhixu-server/pom.xml) | Maven 显示名「知序」，产物 `zhixu-server-0.1.0-SNAPSHOT.jar`，唯一启动类 `com.zhixu.ZhixuApplication` |
| [zhixu-miniapp](../zhixu-miniapp/project.config.json) | 原生微信小程序。TypeScript 和原生资源构建到 `dist/`，开发者工具导入前端根目录 |
| [experiments/exam-parser](../experiments/exam-parser/README.md) | 独立试卷解析实验和自编样本，用于验证将来导入链路 |
| [deploy](../deploy/compose.dev.yml) | 独立开发数据库配置，启动后用宿主机上的 JAR 连接 |

后端随业务增长按 `auth`、`course`、`exam`、`paper`、`practice`、`wrongbook` 等业务包组织，包内按需使用 Controller、Service 和 Mapper。事务由 Service 层划定，交卷、判分和错题更新在同一 MySQL 事务完成。索引、跨账号边界、历史版本与删除策略在第 07 步随接口契约确定。首发依赖单库事务和持久化任务表。

Flyway V1 创建一张 InnoDB 探针表，用于验证迁移、字符集和 DML 回滚。第 07 步从 V2 追加业务表。已发布迁移保留版本及校验和。MySQL DDL 的隐式提交与本次验证的 InnoDB DML 事务回滚分别处理。[MySQL 隐式提交说明](https://dev.mysql.com/doc/refman/8.4/en/implicit-commit.html)

## 兼容性与精确版本

| 组件 | 版本和适配依据 | 验证边界 |
| --- | --- | --- |
| JDK 与 Maven | Microsoft OpenJDK 17.0.19+10，Apache Maven 3.9.14。Spring Boot 4.2.0 支持 Java 17–27 与 Maven 3.6.3 起。[Boot 系统要求](https://docs.spring.io/spring-boot/4.2/system-requirements.html) | Windows 中文路径用 Java 17 编译 |
| Spring Boot | 4.2.0，使用 Web MVC、Actuator 和 Flyway starter。3.5.16 是 3.5 系列最后的 OSS 版本，4.2 系列的开源支持覆盖至 2027-12-31。[3.5 生命周期公告](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/) [4.2 支持日期](https://spring.io/blog/2026/12/17/spring-tools-for-all-your-agents/) | 编译、打包、启动及数据库健康 |
| MyBatis-Plus | 3.5.19，使用 `mybatis-plus-spring-boot4-starter`。官方安装说明从 3.5.13 起提供 Boot 4 starter，要求 Java 17 起。[MyBatis-Plus 官方矩阵](https://baomidou.com/getting-started/install/) | MyBatis Mapper 在 Spring 事务中插入和读取中文，在抛出异常后核对数据库 |
| Flyway 与 MySQL | Boot BOM 对齐 `flyway-core` 和 `flyway-mysql` 至 12.11.0，Connector/J 26.10.0 支持 Java 8 起和 MySQL 8.4 起。数据库选 MySQL Community 8.4.13.1 LTS。[Boot BOM](https://docs.spring.io/spring-boot/4.2/appendix/dependency-versions/coordinates.html) [Flyway MySQL 模块](https://documentation.red-gate.com/flyway/reference/database-driver-reference/mysql) [Connector/J 兼容性](https://dev.mysql.com/doc/connector-j/en/connector-j-versions.html) [MySQL 发布记录](https://dev.mysql.com/doc/relnotes/mysql/8.4/en/news-8-4-13-1.html) | 原生 Windows 实例实测。Linux 镜像摘要已固定，容器待运行 |
| 测试 | Boot BOM 管理 JUnit Jupiter 6.1.3，JUnit 6 的运行环境为 Java 17 起。数据库验收使用独立真实 MySQL。[Boot BOM](https://docs.spring.io/spring-boot/4.2/appendix/dependency-versions/coordinates.html) [JUnit 6 指南](https://docs.junit.org/6.1.3/user-guide/) | 仅在 `mysql-smoke` Maven Profile 执行数据库集成测试 |
| 登录选型 | 第 09 步采用由同一 Boot BOM 管理的 Spring Security 7.2.0，接入微信登录和后端会话。平台密钥在服务端环境提供。[Boot 安全 Starter](https://docs.spring.io/spring-boot/4.2/reference/web/spring-security.html) [Boot BOM](https://docs.spring.io/spring-boot/4.2/appendix/dependency-versions/coordinates.html) | 本步未加入 Starter。真实 AppID、会话、账号隔离待第 09 步联调 |
| 小程序 | Node.js 24.18.0 LTS 携 npm 11.16.0。固定 TypeScript 5.9.3 和微信声明 4.1.0。TDesign 小程序组件候选 1.12.1，官方组件库最低基础库 2.6.5，第 10 步接入时锁定。[Node 发布记录](https://nodejs.org/en/blog/release/v24.18.0) [TypeScript 5.9](https://www.typescriptlang.org/docs/handbook/release-notes/typescript-5-9.html) [微信声明](https://www.npmjs.com/package/miniprogram-api-typings/v/4.1.0) [TDesign 版本](https://www.npmjs.com/package/tdesign-miniprogram/v/1.12.1) [TDesign 基础库要求](https://github.com/Tencent/tdesign-miniprogram) | TS 与静态资源构建通过。微信工具运行时与真机待测 |

Maven 的精确父 POM 与显式插件、依赖版本控制解析结果，[dependencies.lock](../zhixu-server/dependencies.lock) 记录实际选中的传递依赖和作用域，供更新时比较。Maven Wrapper 属性固定分发版本及 SHA-256。小程序 [package-lock.json](../zhixu-miniapp/package-lock.json) 使用 `npm ci` 执行完整性校验。数据库 [Compose 配置](../deploy/compose.dev.yml) 用标签与镜像索引摘要锁定版本。

## 解析与部署边界

第 05 步在 TXT、文字型 PDF、DOCX 规范样本上正确绑定 6 条答案。全套 15 个样本的 10 个自动绑定无错配，复杂样本的缺题和结构歧义进入校对。独立 JVM 冷启动有单次约 1.06 秒和约 115 MiB 的峰值观测，样卷最大仅约 4.1 KiB。第 05 步的 PDFBox 3.0.7 与 POI 5.5.1 保留在实验 POM，正式解析在第 15–17 步接入。[样本与测量记录](../experiments/exam-parser/report.md)

单体通过数据库任务表调度短时解析子进程，按来源页或段落保存候选草稿。用户校对后才能确认入库，无法可靠匹配的答案保留为空。文件处理需有结构检查、体积与解压限制、进程超时和内存限制、失败恢复、取消与清理。扫描页提示换文字版或手录。复杂中文字体、异步双栏和 DOCX 表格等仍需样本覆盖。

部署验收需要 Linux 2 核 2 GB 环境、镜像拉取及启动、私有存储与备份恢复实测。生产暴露 HTTPS，数据库使用内部地址，按部署环境配置 JDBC TLS 与连接池。生产安装包、反向代理、持久化与峰值配置在第 24–26 步确定。平台仍依赖知序专用 AppID、名称、服务类目、备案和合法域名。
