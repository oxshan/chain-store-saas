# AGENTS.md —— 编码规范

> **开工前必读根目录 `CONVENTIONS.md`（代码规范：包结构、命名、Mapper XML、Lombok、前端目录），所有代码必须遵守。**

给所有在这个仓库里写代码的人和 AI。先读这份，再读它引用的文档；规范和已定文档冲突时以文档为准，并在 issue 里提出来。

**已定文档（硬约束）**
- 需求：`docs/requirements/PRD-v1.md`
- 技术选型与仓库结构：`docs/architecture/tech-selection.md`
- 接口规范：`docs/architecture/api-conventions.md`
- 数据模型：`docs/architecture/data-model.md`
- 分支、提交、PR、迁移脚本命名：`docs/plan/git-workflow.md`（这里不重复）
- 功能拆分与依赖：`docs/plan/backlog.md`

不要修改 `docs/requirements`、`docs/architecture` 里已定的内容。实现时发现它们有问题或互相矛盾：停下来，在 issue / PR 里说明，等架构师确认。

## 0. 构建环境

- **JDK 25**。构建前确认 `java -version` 是 25；不是的话把 `JAVA_HOME` 指到 JDK 25（有的机器默认 `mvn` 走的是 JDK 21，会被 enforcer 拒绝或编译失败）。
- 后端和模拟服务构建：CI 用 `./mvnw test`（固定 Maven 3.9.9），后端排除 `integration` 标签，模拟服务排除 `*ApplicationTest`。提 PR 前在本地分别执行完整的 `./mvnw verify`。本地如果镜像 / 本地仓库配置在 Maven 安装目录的 `conf/settings.xml`，`./mvnw` 读不到（它只读 `~/.m2/settings.xml`），此时用本机 Maven 3.9.x 或把 settings 链到 `~/.m2/`。不要因为 wrapper 下载慢就往项目里加镜像配置。
- 本地仓库和镜像源沿用各自机器的 Maven `settings.xml`。**不要提交 `settings.xml`，不要在项目里改 `localRepository`，不要把本机镜像地址写进 `pom.xml` 或 wrapper 配置。**
- 前端用 pnpm（Node 22+）。

## 1. 模块边界

后端是模块化单体：`backend/common`、`backend/module-*`、`backend/app`。

- 每个业务模块的根包是 `com.chainstore.<模块>`，按 `CONVENTIONS.md` §1.1 划分标准分层包，**彻底禁止**使用 `internal` 平铺包：
  - `api`：对其他模块暴露的契约接口、跨模块 DTO、事件、**错误码枚举**。只放别的模块需要的东西。
  - 实现分层：`controller`、`service` / `service.impl`、`mapper`、`model`、`dto`、`bo`、`enums`、`convert`、`config`、`job`、`mq`（用不到的包不建）。
- **模块之间只能依赖对方的 `api` 包**。`api` 只能依赖本模块 `api` 与 `common`（不要把实体或实现类型暴露出去）。
- **模块只能读写自己前缀的表**（前缀见数据模型第 0 节，例如 order → `ord_`）。需要别的模块的数据就调用它的 `api`，不要联表、不要写别人的表。
- `common` 不依赖任何业务模块；业务模块不依赖 `app`。`common` 和 `app` 只用 `sys_` 前缀的表。
- 模块内分层与 MyBatis 规范：`controller` 禁止直接依赖 `mapper` 且公共方法签名不暴露 `model` 实体；`mapper` 必须放在 `mapper` 包、以 `Mapper` 结尾，且仅允许本模块 `service.impl` / `job` / `mq` 使用；生产代码禁止 `Wrappers` / `*Wrapper` 与 MyBatis SQL 注解；`mapper/**/*.xml` 禁止 `SELECT *` 且含 SQL 的 XML 必须定义 `BaseResultMap` 与 `Base_Column_List`。
- 以上由 `backend/app` 里的 `ModuleBoundaryTest` 与 `ConventionsArchTest`（ArchUnit + Mapper XML 巡检）在 CI 中全量强制，违反会让 CI 失败。**用 `JdbcClient` / `JdbcTemplate` 手写的 SQL 字符串检查不到**，靠自觉和代码审查——业务模块里请用 MyBatis-Plus + Mapper XML，不要用 JdbcClient 访问表。
- 新增模块时：建 Maven 模块 → 加进 `backend/pom.xml` 和 `app` 的依赖 → 在 `ModuleRules.MODULE_TABLE_PREFIX` 登记表前缀 → 更新数据模型文档。

## 2. 商户隔离（最高优先级）

- 商户业务表必带 `merchant_id`，实体**继承 `MerchantEntity`**；平台级表（多租户忽略清单里的）继承 `BaseEntity`。
- `merchant_id` 由多租户插件按当前商户上下文自动写入和过滤。**不要自己在 SQL 里写 `merchant_id` 条件或给它赋值**（INSERT / UPDATE 里自己写 `merchant_id` 会被直接拒绝）。
- 商户上下文 `MerchantContext`：商户后台请求由认证过滤器从 **token** 里取 merchantId 自动设置；**绝不接受前端传入的 merchantId**。C 端按路径里的 `shopCode` 查出商户后用 `MerchantContext.callAs(merchantId, ...)`；定时任务、消息消费按消息里的 merchantId 用 `callAs`。上下文不会自动传到其他线程。
- 没有商户上下文时访问商户业务表会抛异常，这是有意的：宁可报错也不能查出所有商户的数据。不要为了"让它跑通"把表加进忽略清单。
- 新增平台级表：先改数据模型文档第 0 节，再改 `TenantProperties.DEFAULT_IGNORE_TABLES`。
- **每个功能都必须有商户隔离的集成测试**：商户 A 读不到、改不了、删不了商户 B 的数据（参考 `MerchantIsolationTest`）。门店维度的数据还要测"他店不可见"。
- 访问别的商户的资源，一律按"不存在"处理，不要返回"无权限"（那会泄露资源存在）。

## 3. 接口规范要点（全文见 api-conventions.md）

- 路径：`/api/platform/v1/...`、`/api/merchant/v1/...`、`/api/mall/v1/{shopCode}/...`、`/api/callback/v1/...`；资源用复数名词、kebab-case；业务动作用 `POST /资源/{id}/动作`。
- 所有接口返回 `ApiResponse<T>`（`{code,msg,data,traceId}`），成功用 `ApiResponse.ok(data)`。
- 出错只抛 `BizException(错误码, 参数...)`，不要自己拼错误响应、不要在 Controller 里 try/catch 后返回。
  - 错误码：每个模块在 `api` 包里定义一个实现 `ErrorCode` 的枚举，6 位 = 模块号(2) + 类别(1) + 序号(3)。
  - 业务失败是 HTTP 200；只有 401 / 403 / 404 / 500 用对应状态码（已由 `common` 统一处理，业务错误码不要覆盖 `httpStatus()`）。
  - `msg` 是给用户看的，不要带堆栈、SQL、内部标识。
- 参数校验用 Bean Validation（`@Valid` + 约束注解，`message` 写中文），失败时自动返回 `100001` 和 `data.errors`。
- 分页：后台列表用 `PageQuery`（可继承它加筛选条件）→ `PageResult`；排序字段必须走白名单（`PageQuery.toPage(白名单)`），列名不能来自用户输入。C 端无限滚动用 `CursorQuery` → `CursorPageResult`。
- 数据类型：
  - ID 是雪花 ID，`Long` 类型，JSON 里自动序列化成**字符串**。
  - 金额是 `Long`、单位**分**，字段名以 `Amount` / `Price` 结尾（这样 JSON 里才是数字）；数量等其他要按数字输出的 `Long` 字段加 `@JsonFormat(shape = NUMBER)`，或者直接用 `Integer`。
  - 时间在 JSON 里是 ISO 8601 带时区（`2026-12-15T16:30:00+08:00`），实体里用 `LocalDateTime`（含义是 Asia/Shanghai），数据库用 `DATETIME(3)`。
  - 枚举用大写字符串，接口和数据库一致；`null` 字段不省略，空列表返回 `[]`。
- 取当前时间一律注入 `Clock`，不要直接 `LocalDateTime.now()`，否则没法写时间相关的测试。
- 写操作防重：创建订单、支付、退款、核销等接口加 `@Idempotent`（要求请求头 `Idempotency-Key`，24 小时内同 key 返回同一结果）。这只是接口层防重，涉及资金、库存、积分的业务还必须有自己的业务唯一键（订单号、流水的 `biz_no` 唯一索引等）。
- 鉴权：三端各一套 token。需要登录的 C 端接口加 `@PreAuthorize("hasAuthority('REALM_CUSTOMER')")`；角色用 `@PreAuthorize("hasRole('OWNER')")` 这类方法级注解。当前用户用 `@AuthenticationPrincipal LoginUser`。
- Controller 放在所属模块的 `controller` 包里（以 `Controller` 结尾），加 springdoc 注解（`@Tag`、`@Operation`），接口会自动出现在对应端的文档分组里。

## 4. 数据库

- 表结构以数据模型文档为准；字段增删要同步改文档。公共列、金额、枚举、时间的约定见文档第 0 节。
- 迁移脚本放 `backend/app/src/main/resources/db/migration`，命名和规则见 `docs/plan/git-workflow.md`。已合并的脚本不可修改。
- 不建物理外键；商户业务表的索引以 `merchant_id` 开头。
- 并发更新靠数据库条件更新（`WHERE available >= ?`）或乐观锁（`@Version`），不要"先查再改"。唯一性靠唯一索引兜底，捕获 `DuplicateKeyException` 转成业务错误。

## 5. 消息（RocketMQ）

- 业务里发消息一律用 `MqOutbox`（本地消息表 `sys_mq_outbox`），**在业务事务里调用**；不要直接用 `MqSender` 或 RocketMQ 的 template。延时消息用 `publishAt(..., deliverAt)`。
- 投递是"至少一次"：消费端必须幂等（按 `msgKey` 或业务唯一键去重）。
- 消费者用官方 starter 的 `@RocketMQMessageListener`（`org.apache.rocketmq.client.annotation`），并加 `@ConditionalOnProperty(name = "chainstore.mq.enabled", havingValue = "true")`；消费时按消息里的 merchantId 设置 `MerchantContext`。
- 新的主题和消费组要在 `deploy/docker-compose.yml` 的 `rocketmq-init` 里登记（RocketMQ 5 的 gRPC 客户端要求主题预先存在）。

## 6. 测试要求

- 每个功能：单元测试 + 集成测试，**含商户隔离测试**。`./mvnw verify` 必须全绿才能提 PR。
- 集成测试继承 `IntegrationTest`（真实 MySQL / Redis，Testcontainers），走完整的过滤器链和真实 SQL；不要用 H2，也不要 mock Mapper 来测 SQL。
- 测试要验证行为和边界：越权、重复提交、并发（超卖、超发、重复回调）、空值、最大值。断言具体的值，不要只断言"不报错"。
- 多线程测试必须带超时并在 `finally` 里释放资源，不能有卡死的可能。
- 各测试用自己的 merchantId 和数据，不依赖执行顺序。
- 修 bug 先写一个能复现的失败测试。

## 7. 前端

- `admin-web`（Element Plus）、`mall-h5`（Vant），TypeScript，`pnpm lint && pnpm test && pnpm build` 必须通过（lint 零警告）。
- 所有请求走 `src/api` 的请求层（`platformHttp` / `merchantHttp` / `mallHttp(shopCode)`）：它已经处理了 token、401 跳登录、`code≠0` 提示 `msg`，并在成功时直接返回 `data`。页面里不要直接用 axios，也不要自己判断 `code`。
- 需要自己处理错误（如表单就地展示校验错误）时传 `{ silent: true }` 并捕获 `ApiError`。创建订单、支付等写操作传 `{ idempotent: true }`。
- ID 一律当字符串处理，不要 `Number(id)`；金额是整数分，展示时再除以 100。
- 商户后台不传 merchantId。接口类型按 OpenAPI 生成，不手写（生成脚本后续加入）。

## 8. 提交与 PR

见 `docs/plan/git-workflow.md`：一个功能一个 `feature/<名字>` 分支，Conventional Commits（`<type>(<模块>): <说明>`），PR 按 `.github/pull_request_template.md` 填写，由主人合并。

## 9. 不要做的事

- 不要提交密钥、密码、token（`deploy/.env` 已被忽略；配置里的密钥都从环境变量读，没有默认值）。
- 不要为了通过检查而放宽规则（关掉 ArchUnit 规则、把表加进忽略清单、`@Disabled` 测试、`eslint-disable`）。规则确实挡了合理的做法时，在 PR 里说明并让架构师决定。
- 不要在一个 PR 里顺手做别的功能。
