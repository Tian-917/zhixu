# 知序试卷解析实验

第 05 步独立 Java 17 原型。PDFBox 3.0.7 提取 PDF 文字、字形位置和绘图信号。Apache POI 5.5.1 读取 DOCX 段落并检查图片、公式等结构。两种文件与 UTF-8 文本共用同一个单选题解析器。

## 复验

在本目录执行。首次构建需要 Maven Central 或含所列依赖的 Maven 镜像及 JDK 17。

```powershell
mvn.cmd -B -ntp package
java -cp 'target/classes;target/dependency/*' com.zhixu.experiment.Main samples/standard.pdf
./measure.ps1 -Runs 3
```

Linux 或 macOS 用 `mvn -B -ntp package`，Java 类路径分隔符改为 `:`。测量脚本使用 Windows 进程工作集接口。

- [样本的人工期望](samples/expected.json) 记录每题的原题号、分节、题干、选项文本与顺序、答案字母、答案来源、题目范围及待校对原因和位置。题目、图形、扫描图和公式均为本实验自编，可随代码分发。
- 测试逐文件比较期望与实际的全部结构字段，并检查每个校对问题都有可读提示。实际 JSON 写到 `target/actual/`，逐样本测试结果写到 `target/surefire-reports/`。
- 二进制样本已随实验保存。需要重建时，在本目录执行 `java '-Djava.awt.headless=true' -cp 'target/test-classes;target/classes;target/dependency/*' com.zhixu.experiment.FixtureWriter`，再执行测试。文件元数据、压缩字节和扫描样本的系统字体可随环境变化。
- 报告包含原题数量、实际候选数、正确答案数、未抽取题数、错绑数、耗时及峰值工作集。[验收与人工校对策略](report.md) · [45 次测量原始记录](evidence/measurements.csv)

## 试卷规则

题号在行首从 1 连续编号，可用 `1. ` 或 `1、 ` 等带空格的分隔方式。每道题使用按字母升序单独起行的选项，从 A 开始，至少两个。未另起标记的普通行续接上一题干或选项。题内的数字和小数按原文保留。可用 `[分节名]` 让题号分节重新从 1 开始。

卷尾用 `Answers` 或 `参考答案` 标题，每行一条 `题号 + 字母`。同名分节和题号组成绑定键，答案行可调整顺序。缺答案、重复答案或字母没有对应选项时，此题答案为 `null`。遇到来源页缺失、复杂版式或题目结构歧义，整卷停止自动绑定，已抽取的题目作为待校对候选保留。

`PARSED` 表示样式与显式答案通过本实验规则，导入仍须本人确认。`REVIEW` 表示需要核对原件或允许保留无答案。文本行、PDF 页内抽取行、DOCX 正文段落及段内行各自从 1 开始计数。PDF 页内行号用于回查抽取结果，原件定位使用页码。
