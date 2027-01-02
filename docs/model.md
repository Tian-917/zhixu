# 知序首发数据模型

知序单体使用一个 MySQL 业务库。首发范围见 [PRD](prd.md) 与 [页面原型](pages.md)。[OpenAPI 3.1 契约](openapi.yaml) 定义 `/api/v1` 的操作、输入输出与示例。本步交付接口契约及数据库基础，业务控制器和各功能联调在后续步骤实现。

## 实体关系

```mermaid
erDiagram
    app_user ||--o{ auth_session : authenticates
    app_user ||--o{ semester : owns
    semester ||--o{ lesson_slot : defines
    semester ||--o{ course : contains
    course ||--o{ schedule : schedules
    lesson_slot ||--o{ schedule : bounds
    course o|--o{ exam : hosts
    course ||--o{ paper : groups
    paper o|--o{ exam : review_target
    app_user ||--o{ stored_file : owns
    stored_file ||--o| parse_job : processed_by
    course ||--o{ parse_job : destination
    course ||--o{ import_draft : destination
    parse_job o|--o| import_draft : produces
    paper o|--o| import_draft : confirms_to
    paper ||--o{ paper_version : versions
    paper_version o|--o| paper : current_release
    paper_version ||--o{ question_version : freezes
    question_version ||--o{ question_option : offers
    paper_version ||--o{ practice : uses
    practice ||--|{ practice_item : orders
    question_version ||--o{ practice_item : references
    practice_item ||--o| answer : saves
    practice ||--o| submission : submits
    submission ||--|{ grade : records
    practice_item ||--o| grade : evaluates
    question_version ||--o| wrong_item : aggregates
    wrong_item ||--|{ wrong_occurrence : counts
    grade ||--o| wrong_occurrence : contributes
    app_user ||--o{ todo_series : owns
    app_user ||--o{ todo : owns
    todo_series o|--o{ todo : recurs
    course o|--o{ todo : scope
    paper o|--o{ todo : review_target
    wrong_item o|--o{ todo : retry_target
    course o|--o{ todo_series : scope
    paper o|--o{ todo_series : review_target
    wrong_item o|--o{ todo_series : retry_target
    app_user ||--o{ local_import_batch : previews
    app_user ||--o{ local_import_mapping : maps
    app_user ||--o{ deletion_request : requests
    deletion_request ||--o{ deletion_object : queues
    app_user ||--o{ idempotency_record : deduplicates
```

练习题项、判分、错题贡献的最少数量由业务事务保证。复合外键及可接受的数据库中间状态见 [V2 迁移](../zhixu-server/src/main/resources/db/migration/V2__initial_domain.sql)。首页与统计从业务表聚合。

## 数据字典

- 各表采用 InnoDB 与 utf8mb4。普通资源 ID 为自增正整数 `BIGINT`，成员表可以使用复合主键。JSON 的资源 ID 以十进制字符串传输，校验 Java `long` 上限。
- `user_id` 表示所有权。存在 `created_at`、`updated_at`、`revision` 的表分别记录创建、最近变更和修订号。修订号从 1 开始，由服务端在有效写入时递增。
- 时间点存 UTC 的 `DATETIME(6)`，应用连接的会话时区固定为 UTC。教学周日期、节次和重复待办钟面时间按 Asia/Shanghai 解释。分值用 `DECIMAL(7,2)`，聚合采用更大的精度。JSON 正文的结构和大小由应用校验。

| 表 | 字段与含义 | 键与生命周期 |
| --- | --- | --- |
| `app_user` | 微信身份 `appid`、`openid`，状态 `status`，创建时间 | `(appid, openid)` 唯一。注销清除两个标识，关闭记录随最后一张回执到期清理 |
| `auth_session` | `token_digest` 为会话令牌摘要，`expires_at` 和可空 `revoked_at` | 令牌摘要唯一。有效会话还要求用户 ACTIVE |
| `semester` | `name`、`first_monday`、`total_weeks`、`is_current`、`archived`、审计及修订 | 首日须周一，周数 1–30。生成列 `current_owner` 唯一，限制每用户最多一个当前学期 |
| `lesson_slot` | `semester_id`、`slot_no`、本地 `starts_at`、`ends_at` | 主键 `(user_id, semester_id, slot_no)`。服务校验不同节次时间是否重叠 |
| `course` | `semester_id`、`name`、可空 `teacher`、`color`、`location`、`archived_at`、审计及修订 | 课程用 ID 区分，名称允许重复。创建后所在学期固定 |
| `schedule` | `semester_id`、`course_id`、`weekday`、`start_slot`、`end_slot`、`start_week`、`end_week`、`week_pattern`、可空 `location` 及修订 | 节次与周次为闭区间，按 ALL、ODD、EVEN 展开。课程和两个节次同用户同学期。结束周不得超过学期总周数，由服务验证 |
| `exam` | `course_id`、`review_paper_id`、`title`、`starts_at`、`ends_at`、可空 `location`、`seat`、`note`、`cancelled_at` 及修订 | 新建必有课程，存量未关联考试可空。复习卷必须同用户同课程，绑定稳定试卷 ID。时间区间为左闭右开 |
| `todo_series` | 周重复模板，含 `title`、`note`、`priority`、可空课程或复习目标、`first_due_local`、可空 `last_day`、`disabled_at` 及修订 | 每周按上海时间的星期和钟面时间生成。系列拆分保留已完成实例 |
| `todo` | 待办或模板快照，含标题、备注、优先级、可空课程、`paper_id` 或 `wrong_item_id`、`due_at`、`completed_at`、`removed_at` 及修订。重复实例含 `series_id`、`occurrence_at` | `(user_id, series_id, occurrence_at)` 唯一。改截止时间保留原实例键；删除实例保留标记，避免重新生成 |
| `stored_file` | 随机私有 `object_key`、`original_name`、`media_type`、可空 `size_bytes`、`status`、`expires_at`、创建时间、`purge_reason`、`purge_attempts`、`retry_at`、`purged_at` | 对象键唯一。状态为 UPLOADING、READY、PURGE_PENDING、PURGED；按状态和到期时间清理对象 |
| `parse_job` | `file_id`、`course_id`、`status`、`attempt`、`available_at`、可空 `lease_token`、`lease_until`、`failure_code`、`progress_percent`、审计时间 | 每文件一条任务，重试复用。状态为 QUEUED、RUNNING、REVIEW、CONFIRMED、FAILED、CANCELLED。只允许 RUNNING 带租约 |
| `import_draft` | `course_id`、`source_type`、可空 `parse_job_id`、`paper_id`、`title`、`source_excerpt`、`candidates`、`status`、`expires_at`、审计及修订 | 文本直接创建；文件任务最多生成一份草稿。候选包含题目、答案、校对状态、歧义信息及来源。确认结果绑定唯一同课程试卷 |
| `paper` | `course_id`、列表 `title`、可空 `current_version_id`、`archived_at`、审计及修订 | 列表状态 DRAFT、ACTIVE、ARCHIVED 由发布指针和归档时间导出 |
| `paper_version` | `paper_id`、`version_no`、`title`、可空 `instructions`、`published_at`、生成列 `draft_marker`、修订及创建时间 | 版本号按卷唯一。未发布标记为 1，各卷最多同时维护一个草稿，发布历史固定 |
| `question_version` | `paper_id`、`paper_version_id`、`position`、`question_type`、`stem`、`max_score`、可空 `reference_answer`、`auto_rule`、`explanation`、`source_location` | 题序只在卷版本内唯一。原题号属于来源，可分节重号。题型覆盖单选、多选、判断、填空、简答、计算和论述 |
| `question_option` | `question_version_id`、`option_key`、`position`、`body` | 题内选项键与位置各自唯一。答案引用键，重排只改位置 |
| `practice` | `course_id`、`paper_id`、`paper_version_id`、`mode`、`status`、`current_position`、修订号、`started_at`、`updated_at` | 固定开始时的版本。支持顺序、随机、按题型及错题重练，状态 IN_PROGRESS 或 SUBMITTED |
| `practice_item` | `practice_id`、`paper_id`、`paper_version_id`、`question_version_id`、`position` | 题目版本与题序在一次练习内各自唯一。题项与练习必须使用同卷同版本 |
| `answer` | `practice_id`、`practice_item_id`、可空 JSON `payload`、`revision`、`updated_at` | 每练习题项一份当前答案。清空后保留修订号拦截迟到写入 |
| `submission` | `practice_id`、首次 `request_key`、`submitted_at` | `(user_id, practice_id)` 唯一，作为稳定回执 |
| `grade` | `practice_id`、`practice_item_id`、`status`、可空 `score`、修订及更新时间 | 一个已交卷题项一条判分。状态 AUTO、UNANSWERED、PENDING_SELF、SELF。分值上限在事务中取题目满分 |
| `wrong_item` | `course_id`、`paper_id`、`paper_version_id`、`question_version_id`、`question_type`、`status`、`wrong_count`、`last_wrong_at`、可空 `note`、修订 | `(user_id, question_version_id)` 唯一。题型从题目快照复制，状态 LEARNING 或 MASTERED |
| `wrong_occurrence` | `practice_id`、`practice_item_id`、`question_version_id`、`wrong_item_id`、`occurred_at` | `(user_id, practice_item_id)` 唯一。已判题项最多贡献一次，且题项与错题聚合源必须相同 |
| `local_import_batch` | `dataset_key`、`status`、可空 `normalized_payload`、`resolution`、`created_at`、`expires_at`、修订 | PREVIEW、CONFIRMED、EXPIRED。确认后清除预览载荷并保留映射回执 |
| `local_import_mapping` | `dataset_key`、`entity_type`、`legacy_id`、可空 `target_id` | 主键 `(user_id, dataset_key, entity_type, legacy_id)`。按实体表检查目标所有权，删除目标后置空 |
| `deletion_request` | `scope`、`status`、`receipt_token_digest`、`request_key`、`expires_at`、创建及完成时间 | `request_key` 是客户端预先选择的回执 UUID，与凭证摘要分别唯一。公开范围 LEARNING、ALL_DATA、ACCOUNT。内部 PAPER、FILE、DRAFT 另存 `resource_id`。重试见 `retry_at` |
| `deletion_object` | `request_id`、`object_key` | 待删除对象的联合主键，物理删除后移除 |
| `idempotency_record` | `operation`、`request_key`、`input_digest`、`resource_id`、`expires_at` | 主键 `(user_id, operation, request_key)`，与对应业务写入同事务。读回资源时复核所有权及存续 |

## 所有权和课程归档

从服务端会话取 `user_id`，每次读、写、聚合及存在性检查都带本人范围。路径父子资源也按复合依赖读取。例如保存答题使用 `(user_id, practice_id, practice_item_id)`。没有该资源、属于另一账号或路径父级不匹配统一返回 404。复习卷属于本人但在别的课程，也不符合此关联上下文。

复合外键再次验证关联。考试的 `(user_id, course_id, review_paper_id)` 匹配试卷的用户、课程与 ID。排课匹配学期与课次，练习题项匹配练习版本与题目版本，错题贡献匹配判分和题源。MySQL 组合外键有 NULL 分量时可跳过检查，考试和待办加 CHECK 限制无课程时的复习目标。启用条件、归档状态和发布状态还需在相同写事务中检查。

课程归档可以恢复。归档课程退出日常课表、默认课程列表及首页待考候选。历史课次、待办、考试、试卷、错题和练习仍可通过课程或历史查询读取。归档时暂停生成新的课内重复待办实例，阻止新增排课、考试、课内待办、试卷、导入确认和练习。已有待办可完成、撤销或清理，已开始的练习可继续、交卷与自评。恢复课程后再按资源自身状态加入日常视图，子试卷的独立归档状态继续生效。课程单独删除仅适用于无引用的记录。V2 所有课程外键均为限制删除，命中引用时保留原行并归档。彻底清理关联数据留给账号数据管理。

第 11 步追加 [V3 学期归档](../zhixu-server/src/main/resources/db/migration/V3__semester_archive.sql)。删除学期时，空学期连同节次模板一起移除，有课程的学期整学期归档并取消当前标记。恢复学期后需重新设为当前，子课程原有的归档状态不变。学期和课程的 DELETE 都返回 `{archived}`。同一用户的课表写入在事务内先锁定用户行，避免调整模板时并发新增无效课次。

校历按上海日期与第 1 周周一的相差天数向下整除 7 后加 1。节次从 1 连续编号、按时间递增，可首尾相接。单双周以教学周编号判定，起止周与奇偶条件须有交集。按指定周先过滤课程，再按日期和起始节次排序。同日闭区间重叠的两个时段互列冲突 ID，仍显示两条。

## 试卷、导入和重复待办

- 试卷使用稳定 ID 与递增版本。发布事务锁定试卷及草稿，校验至少一道有效题、稳定选项键、分值和答案的题型匹配，设置 `published_at`、`current_version_id` 和列表标题。已发布卷的编辑创建新草稿，原版本及其题目和选项固定。新练习使用发布指针，续答使用原版本。编辑区有独立的答案预览接口。
- 归档试卷停止新开原卷练习及错题重练，保留已有练习。考试的绑定继续可查，进入课程时按当前可练性回退到选卷或建卷。绑定新复习卷时检查本人、同课程和可练状态。
- 解析任务按 `(status, available_at, id)` 领取，按 `(status, lease_until, id)` 恢复。每次领取递增尝试号并生成租约。完成时按任务 ID、所有者、状态、当前租约令牌和截止时间条件更新。取消或清理先撤销租约并作废未确认稿，之后到达的旧结果不能写回。
- 文本候选保留行号，PDF 保留页码，DOCX 保留段落范围。答案来源可独立于题目来源。用分节和原题号区分原文中的重号，存在歧义时标明问题并保留为空。校对稿确认前允许替换候选题、调整顺序、排除和保留缺答案题。确认只接受结构有效且已校对的保留题，锁定草稿后创建试卷、发布首版并绑定试卷。重复确认先检查已有绑定，返回同一试卷与首版 ID。确认后清理原件和冗余校对正文，试卷删除后草稿保留作废凭据并返回 410。
- 编辑本次待办只作用于指定实例。以原 `occurrenceAt` 进行系列拆分，保留已完成实例，尚未生成或未完成实例按新规则处理。实例唯一键去重。交卷结果返回仍未完成且与试卷或原错题匹配的待办 ID，由用户确认完成。

### 第 12 步 · 待办筛选和修改范围

查询以服务端一次读取的 UTC 时刻为准，精确到微秒。自然日按上海时间从零时开始，至次日零时前结束。所有视图只查本人未删除项，可叠加本人课程筛选。未完成在前，按截止升序、无期限置后，已完成按完成时间倒序，同值按 ID 升序。

| 视图 | 包含范围 |
| --- | --- |
| 未完成 ACTIVE | 默认视图，所有未完成项 |
| 今天 TODAY | 今天截止且未完成，含今天已逾期的项 |
| 未来 FUTURE | 未完成且截止时间大于或等于明天零时 |
| 无期限 NO_DEADLINE | 未完成且没有截止时间 |
| 已完成 COMPLETED | 完成时间非空，不显示逾期 |
| 逾期 OVERDUE | 未完成、有截止时间且当前时刻严格晚于截止时间，恰好相等时不算 |
| 全部 ALL | 已完成和未完成的并集 |

- 普通待办可不选学期和课程。每周系列按上海日期与时分创建首个实例，结束日含当天。最新实例完成或单独删除时，在同一事务内补下一次。首屏查询还会补齐截至今天的缺周，较早的未完成项会保留。归档期间暂停新增，恢复后在下次首屏查询补齐。系列只生成实际需要的实例，未来列表不展开无限周次。
- 创建复用 24 小时幂等键。每个用户的写入和补齐先锁用户行，V2 的 `uq_todo_instance (user_id, series_id, occurrence_at)` 再保证唯一。仅提交 `completed` 且目标状态已达成时，当前或上一修订号可重放，无额外写入。撤销只清空该次完成时间，保留后续实例和状态。旧请求若要改变现状仍返回 412。
- 「仅保存本次」用实例 ID 与实例修订号更新快照，移动截止时间也保留原 `occurrenceAt` 和系列规则。单次删除保留删除标记。「同时修改后续每周任务」用系列修订号与未完成实例的原 `fromOccurrenceAt` 定位，停用旧模板，保留之前的任务和全部已完成记录。新系列按表单重新排期，原来已完成或删除的位置按周序跳过。停止重复只移除边界起的未完成项，不创建新系列。两种更新均接受 PATCH 和微信 PUT。
- 复习目标必须绑定同一用户、同一课程，试卷与错题互斥。试卷需未归档且有已发布的当前版本。第 12 步仅验证试卷选择器的输入输出契约。第 21 步接入真实选择、导航和交卷完成提示。

## 续答、交卷和错题

1. 创建练习一次写入题序及首题位置。练习视图提供题面、选项、已保存答案与修订号。保存答案按题目的 `expectedRevision` 比较，未保存为 0。相同内容可返回当前记录。迟到请求内容不同则返回 409，客户端读取并比较本机待同步项。有效写入同步推进练习总修订号。
2. 交卷锁住本人练习，优先查 `submission(user_id, practice_id)`。存在时返回原回执，即使客户端换了幂等键或总修订号已经改变。首次交卷核对总修订号、练习状态和漏答确认，同一事务写入提交回执、题目判分、错题贡献并切换练习状态。唯一键保护并发交卷，重复键应读回已提交的回执。事务失败后整次回滚，可安全重试。
3. 单选与判断精确匹配，多选按稳定选项键集合全等，填空只按已配置规则判分。自动可判题漏答为 0 分及 UNANSWERED。主观题、缺答案或未选择自动规则的填空为 PENDING_SELF。任何题都可统计实际是否已答，待自评不计当期正确率分母。自评保存 0 至该题满分，编辑自评按同一题项更新。
4. 错题聚合键为 `(user_id, question_version_id)`，以已判低于满分的题项贡献。提交或自评时按 `(user_id, practice_item_id)` 写入一次贡献，聚合次数和最近错误时间从有效贡献更新。新增错误把 MASTERED 变回 LEARNING。自评修订从错转对时移除该次贡献并重算；聚合无贡献时解除复习待办目标并移除。移出错题会删除其当前贡献和笔记，保留提交、答案、判分及历史统计。已判错的题项重复保存自评不复建被移出的记录，下一次独立错答或从对转错时才重新入册。
5. 首页续答选最近修改的进行中练习。按卷进度从最近有效原卷练习读取，错题重练单独计次，同时纳入总体统计。正确率为满分题次除以已判题次，分母为零返回 null。统计错题数为时间窗口内已判低于满分的不同题目版本数。错题本摘要按当前聚合行统计。统计口径以留存判分为准。

## 删除和匿名数据映射

- 试卷永久删除先读预览。确认凭证绑定本人、试卷、影响范围及期限。服务锁定相关资源，复查影响范围，清空试卷发布指针、考试与待办的复习目标，以及对应导入稿和本机迁移映射，再按依赖移除错题贡献、错题、判分、提交、答案、练习题项、练习、选项、题目版本、卷版本和试卷。关联考试、普通待办和课程保留。统计按留存数据重新聚合。删除考试只删除该考试。
- 清理个人数据区分 LEARNING（题库、导入、练习、错题）、ALL_DATA（同时清理云端日程）和 ACCOUNT（再撤销全部会话和清除微信身份）。第 22 步 [V7](../zhixu-server/src/main/resources/db/migration/V7__privacy.sql) 在同一用户锁事务内完成关系删除、撤销全部会话和清除身份，直接进入 CLOSED。客户端凭预存随机凭证查询 30 天内的回执。工作器处理 PENDING、RUNNING、DONE 和可重试 FAILED。隔离恢复须重放独立保存的删除记录，详见[隐私复核](privacy-review.md)。
- 匿名迁移支持学期、课程、排课、考试、普通待办。设备生成稳定的 `datasetKey`，批次传递旧 ID 和明确关系。旧课表中的同一课程可映射到一个新课程并展开为多个排课条目；先按稳定旧 ID 与用户确认的归并关系处理。名称仅用于辅助预览。未绑定课程的旧考试可保留空课程并提示补关联。收到导入确认前，服务只保存预览。确认时复查归属与冲突、按父子次序写入并记录映射。允许创建、复用本人目标或跳过。已确认批次重放返回原结果，旧映射已删除时提示本人再次确认。客户端保留旧记录副本。旧版匿名存储读取和重复待办转换需独立实现并实测。

## API 约定与分页索引

请求和成功响应使用定义好的 JSON 结构。上传用 multipart，下载走本人认证流。错误含 `code`、`message`、`requestId` 与可选 `details`；所有响应发送 `X-Request-Id`。日志按请求号定位，避免记录令牌、对象键、正文及作答。PATCH 省略字段时保留现值，指定 null 时按 schema 清空。所有修改资源的版本锁及幂等要求以对应操作为准。

| HTTP 状态 | 适用情况或错误码 |
| --- | --- |
| 400 / 401 / 404 | `VALIDATION_ERROR`、`INVALID_CURSOR`、`UNAUTHENTICATED`、`NOT_FOUND`、`NO_CURRENT_SEMESTER` |
| 409 | `ARCHIVED`、`INVALID_STATE`、`EXAM_OVERLAP`、`ANSWER_VERSION_CONFLICT`、`PRACTICE_VERSION_CONFLICT`、`UNANSWERED_CONFIRMATION_REQUIRED`、`NOT_SUBMITTED`、`IDEMPOTENCY_CONFLICT`、`DELETION_IMPACT_CHANGED`、`IMPORT_PREVIEW_STALE` |
| 410 / 412 / 428 | `RESOURCE_GONE` 或确认凭证到期、`VERSION_CONFLICT`、`VERSION_REQUIRED`。资源修订号用强 ETag，修改携带 `If-Match` |
| 413 / 415 / 422 | `PAYLOAD_TOO_LARGE`、`UNSUPPORTED_MEDIA`、`INVALID_CONTENT`、`OUTSIDE_TEACHING_WEEKS` |
| 429 / 500 / 503 | `RATE_LIMITED`、`INTERNAL_ERROR`、`WECHAT_UNAVAILABLE` |

创建操作的 `Idempotency-Key` 绑定本人、操作、路径资源及规范化输入，异参返回 409。普通创建重放返回已创建资源，资源已清理时使用 410。同一草稿确认和同一练习交卷有独立的数据库业务键。收到超时或断网时按原操作标识重试。时间点采用 UTC RFC 3339（以 Z 结尾），时间筛选通常用左闭右开区间。考试倒计时按上海日期相减，当天按开始和结束时间切换状态，取消优先。

列表默认 20 条、最大 100 条，正文为 `{items, nextCursor}`。排序键包含唯一 ID，游标绑定本人、筛选条件和排序方式。末页 `nextCursor=null`。列表为实时读，更新排序键后重新从首页刷新。课程与时间筛选使用本人条件及复合索引，服务端用键集边界继续下一页。

| 查询 | 排序与主要索引 |
| --- | --- |
| 学期、课程 | 学期 `first_monday DESC, id DESC`；课程 `archived_at, id`。使用 `ix_semester_page`、`ix_course_page`、`ix_course_owner_page` |
| 课表、考试 | 课表按周内日和节次，`ix_schedule_week`；考试 `starts_at, id`，`ix_exam_page`、`ix_exam_course_page` |
| 待办 | 按完成时间、截止时间和 ID 顺序，系列实例由唯一键检查，`ix_todo_page`、`ix_todo_course_page` |
| 文件任务、导入稿、试卷 | 任务与草稿按 ID 倒序，试卷按更新时间倒序，末位 ID 同向；`ix_job_page`、`ix_draft_page`、`ix_paper_page`、`ix_paper_course_page`。卷版本按版本号降序 |
| 练习和统计 | 练习按 `updated_at DESC, id DESC`，提交时间窗使用 `ix_submission_time`。练习页使用 `ix_practice_page`、`ix_practice_status_page`、`ix_practice_course_page`、`ix_practice_paper_page` |
| 错题与历史作答 | 高频以 `wrong_count DESC, last_wrong_at DESC, id DESC` 排序，最近以时间及 ID 倒序；`ix_wrong_frequency`、`ix_wrong_status_frequency`、`ix_wrong_course_frequency`、`ix_wrong_paper_frequency`、`ix_wrong_recent`。题型可追加过滤，原题历史用 `ix_item_history` 查已交卷题项并以题项 ID 倒序 |

## 复验

V1 已在第 06 步执行，保留原脚本和校验和。空库由 Flyway 依次应用 [V1 探针](../zhixu-server/src/main/resources/db/migration/V1__bootstrap_probe.sql) 与 [V2 业务基线](../zhixu-server/src/main/resources/db/migration/V2__initial_domain.sql)，再应用 V3 学期归档及 V4 私有文件清理。部署迁移从此仅追加版本。旧校园一站的微服务数据库拥有各自版本历史，导入走明确的转换与业务契约。

使用 [Windows 隔离冒烟脚本](../scripts/smoke-windows.ps1) 或 [Linux 隔离库说明](setup.md#linux-构建及开发库复验) 验证。Windows 示例中的路径和端口选本机的 ASCII 临时目录和空闲端口。

```powershell
pwsh -NoProfile -File scripts/smoke-windows.ps1 -MySqlHome C:/tools/mysql-8.4 -ScratchRoot C:/tmp -DbPort 13407 -HttpPort 18407
npx --yes @redocly/cli@2.99.0 lint --extends=minimal docs/openapi.yaml
```

[数据库集成用例](../zhixu-server/src/test/java/com/zhixu/DatabaseSmokeIT.java) 覆盖双用户同名课程及位置相同的题目、同卷分节重号、跨用户和同用户跨课程外键、空课程绕过、归档保留、重复提交与错题约束，以及带分页边界的 `EXPLAIN`。请求响应示例包含在 OpenAPI，实际执行结果与剩余依赖见 [进度记录](progress.md)。

## 第 13 步 · 考试时间与倒计时

- 复用 V2 的 `exam`、本人复合外键和时间索引。创建必须指定未归档学期内的本人活动课程，旧记录允许保留空课程或补选。新绑定的复习卷必须为该课已发布且未归档的本人试卷。换课时清空原卷或重选。删除仅移除这一场考试。
- `POST /exams` 使用幂等键。修改支持 `PATCH` 和微信端的 `PUT`，只更新传入字段。修改、取消、恢复、删除均要求 `If-Match`。同一用户的写操作先锁用户行，避免并发初次录入时双方都没查到冲突。
- 接收 UTC 时间点（Z 结尾，最多 6 位小数），要求开始早于结束。区间为 `[start, end)`。冲突条件为 `已有开始 < 新结束 AND 已有结束 > 新开始`，仅检查本人未取消场次，编辑排除自身。碰到冲突返回 409 `EXAM_OVERLAP`，不写入。按开始时间和 ID 返回至多 100 条 `details`，含 `resourceId`、`field=conflictId` 及课程名、考试名和上海起止时间。确认后携带 `acceptOverlap=true` 提交。取消考试不检查冲突，恢复时重检。
- `GET /exams` 可组合 `courseId`、`month=YYYY-MM`、`status`。月历按上海本月首日零时到下月首日零时取相交场次。刚好结束于次月零时的考试只占前一月。先按开始时间，再按 ID 升序，游标绑定本人及筛选条件。归档课程的历史记录仍可查。
- `GET /exams/next` 用同一时刻计算两个结果。排除取消及课程或学期已归档的考试。严格晚于当前时刻开始的第一场放入 `upcomingExam`，无候选为 null。所有正在进行的考试放入 `ongoingExams`，无记录为空数组。倒计时按上海开考日期减上海今天，当天待考显示「今天待考」。开考即进入进行中，结束即进入历史。非待考的剩余天数为 0，前端仅显示状态。

## 第 14 步 · 手工试卷与顺序练习

- 复用 V2 的 `paper`、`paper_version`、`question_version`、`question_option` 及练习相关表。本人试卷按更新时间和 ID 倒序，试卷版本按版本号倒序。已有可练版本时，列表仍显示发布标题和 ACTIVE，并用 `draftVersionId` 标识改版草稿。此时可在可练习和草稿两个筛选中找到。归档优先，保留所有版本及作答。
- 新建、复制、发布和开始练习使用 `Idempotency-Key`。发布的操作参数包括试卷 ID 和原 `If-Match`，同键同参返回原版本。保存草稿、发布及归档或恢复均校验试卷本身的修订号。缺失返回 428，旧版返回 412。草稿读写的 ETag 为试卷修订号，历史详情的 ETag 为版本自身修订号。客户端首次建卷按修订 1 保存，避免网络重放时覆盖他人修改。
- 在同一事务中先锁定账号再核对本人试卷、活动课程和学期。只有未发布版本可替换题目与选项。发布前重新校验 1 至 500 题及其顺序，设置发布时间并切换当前版本。已发布版本不再写入。下一次保存创建更高版本号的独立草稿。复制按本人指定版本新建另一份卷与题目，保留题内选项键。数据库约束复用原迁移，快照的只读规则由业务层执行。
- 题序取数组位置，从 1 连续编号，提供 `position` 时必须与位置相同。题干与选项不可空白，分值使用 DECIMAL(7,2)，范围 0.01 至 99999.99。单选、多选各 2 至 30 个选项，键区分大小写且题内唯一。显示字母由顺序计算。答案仅引用当前题的选项键，去重校验，单选只允许一个键。判断使用布尔值，填空按空位顺序存字符串数组，简答、计算、论述用文本。
- 无答案时传 null，不设自动规则。单选、判断配置 EXACT，多选配置 SET_EQUAL，填空仅在明确勾选逐空匹配后使用 EXACT。无自动规则的题目在练习视图返回 `selfReview: true`。练习视图不包含参考答案、解析、来源和判分规则。
- 顺序练习固定创建瞬间的发布版本、题目版本和顺序。历史读取不追随当前发布指针。作答按题项和 `expectedRevision` 保存，首写传 0。相同内容重放保持修订号，过期且内容不同返回 409 `ANSWER_VERSION_CONFLICT`。归档后不能新开练习，已交卷练习不能改答案。

## 第 15 步 · 文本解析与确认

- 复用 V2 的 `import_draft`。创建按本人和幂等键去重，列表按 ID 倒序分页，过滤条件和账号参与游标校验。草稿保留完整原文，创建 24 小时后禁止再读写。单体每 5 分钟分批清除至多 100 份过期文本草稿的原文和候选。删除未确认稿立即清除正文并标为 REMOVED。
- 解析器只接收字符串。原文行号从 1 开始，两端均包含。题目与卷尾答案分别记录分节、原题号和行范围。题号从 1 连续递增，分节允许重号。跨节缺标题、同节重号、数量不一致或无法定位时保留原文，禁止顺序补位。拆分沿用原段范围，合并取覆盖范围，两者均重置答案并要求复核。
- 保存使用强 ETag 和 If-Match，候选数组整体替换。无法识别的片段允许 question 为 null。READY 要求结构有效且无待处理原因，EXCLUDED 不入卷，存在 REVIEW 或没有保留题时拒绝确认。保留题按数组顺序连续编号，题目来源写入 source_location，附原答案行 firstAnswerLine 和 lastAnswerLine。
- 确认在同一事务中按本人、草稿顺序加锁。首次确认校验修订、学期课程和题目，创建试卷并发布首版，绑定 paper_id 并清除原文和候选。重试先返回已绑定试卷及 version_no=1 的版本 ID，后续改版不改变此回执。跨账号统一 404，过期或已删除为 410，确认后修改或删除为 409。

## 第 16 步 · 私有原件与删除补偿

[增量迁移 V4](../zhixu-server/src/main/resources/db/migration/V4__private_upload.sql) 只扩展 `stored_file`。服务端从会话取所有者。课程归属、学期与课程是否归档在登记和入队前各检查一次。客户端只拿到元数据和任务编号。本人读取原件使用鉴权接口，固定附件名、禁止嗅探，响应设为 `private, no-store`。匿名访问返回 401，其他账号读、删返回 404，本人访问过期或删除的对象返回 410。

| 阶段 | 持久化与故障恢复 |
| --- | --- |
| 接收 | Servlet 延迟处理 multipart，单文件 5 MiB，整包 6 MiB。开发、测试使用私有目录下的 incoming 接收临时部分，请求结束由容器回收。每 5 分钟补扫超过一小时的 Tomcat 临时文件，忽略符号链接。 |
| 登记 | 用户行锁序列化并发请求。以用户、操作和请求键去重 24 小时，比较课程、内容摘要和文件名。同键同内容重放返回现有结果，异内容 409。在途最多 1 份，滚动 24 小时最多登记 20 份，含校验拒绝，不计服务繁忙的限流回收。 |
| 写入 | 先提交 UPLOADING 和随机 UUID，再持文件行锁流式写入并复核字节数。5 分钟未完成可回收。校验期间不持数据库锁。只允许 1 个校验进程，堆上限 80 MiB，12 秒超时。子进程不继承业务凭据，丢弃输出，仅接收固定退出码。 |
| 就绪 | 校验通过后按 UPLOADING 和有效期条件更新 READY，同事务生成唯一 QUEUED 任务。原件从就绪起 24 小时失效，读取同步检查到期时间。第 17 步实现领取、解析、校对与确认后清理。 |
| 取消 | 客户端中止 UploadTask 后调用 `DELETE /files/upload`，携带上传时的幂等键。取消先到则保留 24 小时取消记录，拒绝迟到上传。上传先到则按本人键定位原件并执行删除。网络不明时刷新 `GET /files/current`。 |
| 清理 | 手动删除、取消、失败和到期均先提交 PURGE_PENDING，清空原名、撤销活动任务与租约并作废未确认的文件草稿。已确认试卷保留。按对象键幂等删除，成功后改为 PURGED。宕机或失败由每分钟最多 100 条的扫描重试。失败不会恢复读取权限，已撤销且尚未尝试物理清理的原件释放在途名额，删除失败的原件仍占在途名额。 |

**文件检查。** 微信临时路径可能没有后缀，`originalName` 取自选择结果，只作元数据。校验后缀、MIME（允许通用二进制）、签名与内部结构。PDFBox 严格读取页树，最多 30 页、页面内容流累计 20 MiB，拒绝密码加密及空密码加密。DOCX 检查 ZIP 目录、实际解压字节、CRC、重复和越界路径、主文档关系、内容类型、正文与 XML 结构。拒绝加密、宏工程、DTD 和实体，限制 512 个条目、20 MiB 总解压量、XML 深度 128。当前支持常规 WordprocessingML 命名空间，严格 OOXML 或特殊布局可能需重新导出。校验不提供恶意软件查杀或文字识别。

**存储部署。** `PrivateStorage` 提供私有写入、验证、受限解析、打开、幂等删除。本地实现仅在 dev/test 装载，默认目录为进程工作目录下的 `.local/private-files`，可用 `ZHIXU_FILES_ROOT` 指定独占磁盘目录，禁止指向 Web 根目录、同步盘或共享目录。POSIX 目录要求 0700，Windows 需核对运行账号继承的 NTFS 权限。禁止静态映射、匿名读、公共桶和客户端直连。prod 未注入私有实现时上传返回 503。生产接入前验证桶策略、禁公共访问、最小权限、匿名请求失败、磁盘和临时文件限额、备份删除策略及受限子进程运行环境。

只查清理元数据，不打印原名、路径、文件内容、请求体或登录凭证。排查时核对积压量、最早到期时刻、原因、尝试次数和下次重试时间。恢复目录写权限或存储连通后等待下一轮扫描。

```sql
SELECT status, purge_reason, COUNT(*) AS files, MIN(expires_at) AS oldest_expiry,
       MAX(purge_attempts) AS attempts, MIN(retry_at) AS next_retry, MAX(purged_at) AS last_purge
FROM stored_file
WHERE status IN ('UPLOADING','PURGE_PENDING','PURGED') OR expires_at <= UTC_TIMESTAMP(6)
GROUP BY status, purge_reason;
```

## 第 17 步 · 文件解析与校对

沿用 V2、V4，无新增迁移。单体每秒检查一次，独立单线程执行解析，忙时跳过调度，等待队列仅存 MySQL。领取、结果提交各用短事务。等待子进程时不持有事务、用户锁或数据库连接。原件和待校对稿共用上传就绪后的 24 小时有效期。

| 状态 | 转换与恢复 |
| --- | --- |
| QUEUED | 上传成功或重试入队。用 `FOR UPDATE SKIP LOCKED` 领取到期且原件有效的任务，在同一事务递增 attempt、生成随机令牌并改为 RUNNING。 |
| RUNNING | 阶段进度 10%，固定租约 75 秒。子进程最长 60 秒，可用 `ZHIXU_PARSER_TIMEOUT` 缩短。每 500 毫秒检查有效性，撤销后强制结束。重启后等原租约到期再领取。旧令牌、过期租约、已删除或过期原件均不能写回。 |
| FAILED | 第一次进程异常 5 秒后自动重排一次。超时和进程异常可凭请求键手动重试。每任务连同宕机重领最多执行 3 次，第三次租约失效后转终态。扫描、损坏、加密、超限需更换文件。 |
| REVIEW | 同事务写入进度 100% 和唯一 FILE 草稿。按用户和任务去重，已有校对结果保持原修订。来源含提取文本行号及页码或段落，表格逐行逐格展开。混合扫描页、表格、图片和公式等疑点会阻止自动采用答案。 |
| CONFIRMED | 校对确认发布一份首版，在该事务中绑定试卷、清除校对内容、撤销原件并登记清理。重复确认读取原回执。 |
| CANCELLED | 删除原件、取消解析、删除文件草稿或到期后作废未确认内容和租约。已确认的任务拒绝取消，原件回收由第 16 步补偿机制处理。 |

解析 JVM 随同一 JAR 启动，使用单处理器配置、Serial GC、80 MiB 堆、16 MiB 直接内存、64 MiB 元空间和 32 MiB 代码缓存上限。以上分项不等同于进程工作集硬上限。独立的第 16 步上传预检可能同时运行。子进程复验结构后用 PDFBox 或 POI 提取内容并调用文本拆题模块，最多 20 万个 UTF-16 单元。通过私有管道回传最多 2 MiB JSON，丢弃诊断输出，不保存额外正文文件。生产仍需限制运行账号权限和整机内存，并按第 24 步进行容量复测。

## 第 18 步 · 练习会话、版本与暂存

- 会话从 `IN_PROGRESS` 开始。创建时读取本人当前发布指针，按原序、一次随机排序或筛选一种题型后按原序，将题目版本和从 1 开始的连续题位写入 `practice_item`。无题时 422 并整体回滚。幂等请求包含试卷、模式和可选题型。重读与同键重放只按保存的题位取题。练习题面不含参考答案、判分规则、解析和来源，`answer` 只代表本人的作答。
- 每题修订号初始 0，总修订号初始 1。同一用户写操作使用现有用户锁串行执行。答案写入校验 `expectedRevision`，相同内容重试返回现状，内容不同的旧修订返回 409。清空写入 null 并保留版本。有效答案变更递增单题及总修订号。题位支持 PATCH 与小程序使用的 PUT，`If-Match` 校验总修订号，缺失 428、过期 412，题位变化只递增总修订号。已交卷 `SUBMITTED` 拒绝两种写入。
- 暂存键包含 AppID、环境、服务地址、已验证账号和练习 ID。每次编辑立即同步写本机，保留题项 ID、基准版本与待发作答，另存题位起点与目标。停止输入 450 毫秒、切题、退后台和保存退出时尝试发出。单页串行发送，途中再改只推进该题的基准版本，保留最新输入。页面销毁或切号后忽略旧回执。网络恢复、回前台与交卷前检查会重读云端。
- 题位冲突时，云端仍在起点才用新版本重试，否则采用云端位置。作答冲突重读后，若已确认同值则消除待同步项，否则由本人选择云端值或以新基准提交本机值。仍有待同步、暂存失败或无法核实服务端状态时不通过检查。退出登录清空内存中的题面与已确认作答，未同步项留给原账号恢复。已同步完毕或已交卷时删除该次暂存。

## 第 19 步 · 交卷与自评

同一账号的写操作先锁定本人行。交卷先读本人练习的唯一回执，已有回执直接返回原 ID 与提交时间。首次交卷检查总修订号与漏答确认，过期返回 409 `ANSWER_VERSION_CONFLICT`，漏答未确认返回 409 `UNANSWERED_CONFIRMATION_REQUIRED`。沿用创建幂等键及 V2 的唯一约束，在同一事务内写回执、判分、错题贡献、聚合及练习状态。未交卷查结果返回 409 `NOT_SUBMITTED`，跨账号查改返回 404。历史按练习题项读取固定版本与已保存判分。

| 情况 | 保存与判分 |
| --- | --- |
| 空白和清空 | 小程序把未选、全空白文字和全空白填空转为 null。直接发送空数组、全空白字符串作答或重复、越界选项键返回 422，不改原答案。未保存和已清空都计入未答数。 |
| 单选、判断、多选 | 单选按键、判断按布尔值精确比较。多选忽略键的排列顺序，少选、多选或选错均为 0 分。 |
| 填空 | 仅 EXACT 且参考答案完整时自动判分。按原字符串逐空比较，空位数、顺序、大小写、首尾和内部空白均保留。部分空位未填算已作答，未完全匹配得 0 分。 |
| 可自动判分的题未答 | 记 UNANSWERED 和 0 分，计入已判与错题。 |
| 缺参考答案、填空参考缺项或未配置规则、简答、计算、论述 | 即使未答也先记 PENDING_SELF，分数为 null。实际未答和待评数可以重叠。未评时不计得分、已判满分、正确率分母或错题。 |

结果按最新判分汇总。正确率取满分题数除以已判题数，四舍五入至四位小数，页面按百分比显示。无已判题返回 null。分值使用 BigDecimal 与 DECIMAL(7,2)，按十进制读取 JSON，最多两位有效小数，超出 0 至本题满分或精度不符返回 422。

自评用 PATCH 或小程序的 PUT 修改同一条判分。`If-Match` 缺失返回 428，旧版本返回 412，自动判分和可判未答题返回 409 `NOT_SELF_GRADABLE`。同版本同分值保持原版本，变更后返回新 ETag。首次低于满分或满分改低分时登记一次贡献，低分互改不重复入册，改回满分只撤回该题次，重算剩余次数和最近错误时间。最后一条撤回时保留待办、解除错题目标并删除聚合。

## 第 20 步 · 错题本与重新练习

错题本以本人、题目版本归集。只有交卷判分及自评变更能根据练习题项和判分产生错误贡献。列表、详情、笔记、掌握与创建重练都不增加次数。每条贡献由用户和练习题项唯一确定。判分事务和错题编辑共用本人行锁。

| 操作 | 当前错题本的变化 |
| --- | --- |
| 已判题低于满分（包括部分分、自动判分的未答） | 该题次首次计一次。最近错误时间取进入错误状态的时间。待自评不计。 |
| 同次交卷重发、自评同分重发或低分改为另一低分 | 次数、时间和掌握状态保持不变。 |
| 自评纠正到满分 | 撤回这一题次，按剩余贡献重算次数及最近时间。最后一条贡献撤回时解除待办目标并移出。满分再改错只产生一条有效贡献。 |
| 手动掌握 | 保留笔记与次数，可恢复待掌握。重练答对不自动掌握，独立再错加一次，回到待掌握。 |
| 确认移出 | 清除本条笔记、贡献和聚合，解除对应待办与模板的目标。保留练习、作答、成绩与统计依据。旧低分重发不恢复；独立再错或满分改错生成新编号，从一次开始。 |

- 旧版题面、选项、答案和解析来自当时发布的题目版本。同版作答历史按题项编号倒序，包含已交卷的正确、错误、待评和移出前的记录，展示最新判分。结果页仅为仍有贡献的题次返回错题链接，移出不改变该次成绩。
- `WRONG_RETRY` 只接收 `wrongItemId`。幂等键命中时重读原练习，首次创建在本人锁内核对归属与归档状态，复用练习创建逻辑，把源版本原题固定为第 1 题。已归档的学期、课程或卷可以回看，禁止新开练习。新版题目有独立编号，互不累计。重练产生独立成绩，不覆盖原卷。
- 笔记与状态支持 PATCH 和小程序 PUT。编辑和移出均要求 `If-Match`，缺失返回 428，过期返回 412。跨用户读取及变更返回 404。按高频或最近时间分页，游标绑定账号和筛选条件。摘要只受课程与试卷范围影响。
- [V5 增量索引](../zhixu-server/src/main/resources/db/migration/V5__wrong_book_filters.sql) 补充题型高频和按状态、课程、试卷、题型的最近排序。高频按次数、时间、编号倒序，最近按时间、编号倒序。组合筛选可利用其中一个前缀并过滤剩余条件。

## 第 21 步 · 首页、课程与统计

- `GET /home` 按一次上海时刻读取当前学期未归档课程，保留无课程考试与独立待办。无当前学期或教学周外返回空课次和 week=0，学期外保留 semesterId。最近待考取一场，进行中最多十场，未完成待办按截止时间、编号升序取十条，无期限排后。续答取最近更新的一份进行中练习，含错题重练。展示最近三张原卷的进度。每次回前台、上海午夜、考试开始或结束、卡片待办截止后重新读取。
- `GET /courses/{id}/summary` 保留历史课次，返回试卷、未完成待办、考试各最多十条和错题本当前待掌握、已掌握数量。传 examId 时另取本课该场考试，即使在预览之外。跨账号或不属于本课返回 404。试卷、课程或学期已归档时 reviewPaper 为空。首页和课程读取时先锁本人再补齐重复任务，沿用实例唯一键。
- [V6](../zhixu-server/src/main/resources/db/migration/V6__review_targets.sql) 为练习保存原错题编号 source_wrong_id，作为历史标识，移出错题仍可回看练习。旧重练没有来源编号时不猜测。待办 updated_at 由数据库维护，和交卷时间使用同一时钟。仅匹配交卷前已存在、之后未改动、未删除、未完成的同课实例。顺序、随机及按题型按稳定试卷编号匹配，重练只匹配来源错题编号。每个提示带标题、ID 和 revision，用户确认时沿用 PUT 和 If-Match。稍后不写入，重读历史结果不会匹配交卷后新建的任务。
- `GET /statistics` 默认全学期含归档历史，可加 courseId、paperId、from、to。校验本人和课程归属。时间为 UTC 的交卷时刻，含下界不含上界。两界都有时要求 from < to。今天、近七天及近三十天均按上海自然日含今天。
- 按唯一交卷回执、练习题项、当前判分和固定题目版本聚合。独立交卷各计一次，包括重练。已答按非空答案计，未答单列。已判漏答计零。满分题次除以已判题次，四舍五入到四位小数。待自评排除在分母外。无交卷 hasData=false，页面显示「暂无数据」。全待评仍展示交卷和作答量，正确率为 null。错题按低于满分的不同题目版本去重，移出或掌握不改统计。改分后重读即按最新分数重算，仍归原交卷时间。
- paperProgress 按每卷最近更新的一次原卷练习展示，含进行中和按题型，以 updated_at、id 倒序定胜负，排除 WRONG_RETRY。latestPaperPractice 为首项或 null。进度不受交卷窗口限制。单卷直接取一行，多卷用 ROW_NUMBER 按卷分区，结果只返回每卷一行。统计从业务表读，未加汇总缓存。
