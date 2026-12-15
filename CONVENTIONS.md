# 代码规范（CONVENTIONS）

> 状态：已确认（2026-12-15）。参考 comment-system-demo 的 CONVENTIONS.md 与包结构，适配本项目的多模块结构。
> **所有代码（包括 AI 工作者写的）必须遵守。** 违反规范的 PR 不合并；能自动检查的由 ArchUnit / lint 在 CI 里强制。
> 与本文并列的约束：`docs/architecture/api-conventions.md`（接口规范，**以它为准**：成功码 `0`、RESTful 路径、ID 转字符串、金额用分）、`docs/architecture/data-model.md`（表结构，雪花 ID）、`docs/plan/git-workflow.md`（分支与 PR）。

---

## 一、后端

### 1.1 模块内包结构

每个业务模块（`backend/module-*`）统一为：

```
com.chainstore.<module>/
├── api/              对外契约：其他模块只能依赖这里
│   ├── XxxApi.java           跨模块调用接口
│   ├── dto/                  跨模块传递的对象（不放 Controller 的 DTO）
│   ├── event/                领域事件（MQ 消息体）
│   └── XxxErrorCode.java     本模块错误码枚举
├── controller/       XxxController：参数校验 → 调 Service → 返回 DTO
├── service/          XxxService 接口（一个业务能力一个接口）
│   └── impl/         XxxServiceImpl；api 接口的实现命名 XxxApiImpl，也放这里
├── mapper/           XxxMapper 接口（继承 MyBatis-Plus BaseMapper<Xxx>）
├── model/            Xxx：数据库实体，一张表一个类
├── dto/              Controller 入参 / 出参：XxxReqDTO、XxxRspDTO（一个类一个文件）
├── bo/               XxxBO：Service 内部组装的业务对象
├── enums/            业务枚举
├── convert/          XxxConvert：model / bo / dto 之间的转换
├── config/           配置类、拦截器、@ConfigurationProperties
├── job/              定时任务（XxxJob）
└── mq/               消息消费者（XxxConsumer）/ 生产者封装
```

- 用不到的包不建。包名全小写。
- 业务代码**禁止**放回 `internal` 平铺包。
- `common` 模块按技术能力分子包（`web`、`error`、`security`、`tenant`、`mq`、`sms`、`storage`、`geo`…），每个子包内部同样按上面的角色划分（接口与实现分开，配置放 `config`）。
- `mock-services/*` 是独立小应用，按单应用结构：`controller / service / service.impl / mapper / model / dto / config`。

### 1.2 分层规则（ArchUnit 强制）

| 层 | 可以依赖 | 禁止 |
|---|---|---|
| controller | service 接口、dto、convert、common | 直接调用 mapper；方法签名出现 model |
| service.impl | mapper、model、bo、本模块 service、**其他模块的 api** | 依赖其他模块的 service / mapper / model |
| mapper | model | 被 controller 或其他模块使用 |
| api | api 自身、common | 依赖本模块 api 以外的任何包 |

- 跨模块只能通过对方的 `api` 包；表只能由所属模块访问（表名前缀 = 模块）。
- 模块依赖方向：`platform` 不依赖其他业务模块，下游模块通过实现 `platform.api` 的扩展接口协作（已定）。

### 1.3 命名

| 类型 | 规则 | 示例 |
|---|---|---|
| Controller | 端前缀 + 资源 + `Controller` | `PlatformPlanController`、`MerchantStaffController`、`MallAddressController` |
| Service | `XxxService` / `XxxServiceImpl` | `PlanService` / `PlanServiceImpl` |
| 跨模块接口 | `XxxApi` / `XxxApiImpl` | `MerchantSettingApi` / `MerchantSettingApiImpl` |
| Mapper | `XxxMapper` + `XxxMapper.xml` | `PlanMapper` |
| 实体 | 表名去前缀转 PascalCase | `plat_plan` → `Plan` |
| 请求 / 响应 DTO | `XxxReqDTO` / `XxxRspDTO` | `PlanSaveReqDTO`、`PlanRspDTO` |
| 分页查询入参 | `XxxPageReqDTO`（继承公共分页入参） | `MerchantPageReqDTO` |
| 业务对象 | `XxxBO` | `ApproveResultBO` |
| 转换 | `XxxConvert` | `PlanConvert` |
| 枚举 | 业务名，值大写 | `MerchantStatus.ACTIVE` |
| 常量 | `UPPER_SNAKE_CASE` | `MAX_ADDRESSES` |

### 1.4 MyBatis

- **条件查询、多表查询、批量操作、带业务条件的更新**（例如 `WHERE status = 'PENDING'`、`available >= ?`）一律写在 `resources/mapper/<module>/XxxMapper.xml`。
- 每个 Mapper XML 必须定义 `BaseResultMap` 和 `Base_Column_List`，查询用 `<include refid="Base_Column_List"/>`，不写 `SELECT *`。
- **只按主键**的单表增删改查（`insert`、`selectById`、`updateById`、`deleteById`）可以用 MyBatis-Plus `BaseMapper` 内置方法。
- **禁止在 Service 中使用 `Wrappers` / `LambdaQueryWrapper` / `LambdaUpdateWrapper` / `QueryWrapper` 拼查询条件**（ArchUnit 强制）。
- 不用 MyBatis 注解写 SQL（`@Select`、`@Update` 等）。
- 多租户插件对 XML 同样生效：商户业务表的 SQL 不手写 `merchant_id` 条件，由插件注入；平台级表在忽略清单里。

### 1.5 实体、DTO、BO

- 使用 Lombok：实体 `@Data`；DTO / BO `@Data`（需要时 `@Builder`、`@NoArgsConstructor`、`@AllArgsConstructor`）。不手写 getter / setter。
- **一个类一个文件**，禁止把多个 DTO 写成一个文件里的嵌套 record。
- Controller 入参用 `XxxReqDTO` 并加 Bean Validation 注解；出参用 `XxxRspDTO`；**实体不出 Controller**。
- 转换集中在 `XxxConvert`（静态方法即可），不在 Controller / Service 里散落 set。
- 金额字段 `Long`，单位分，名字以 `Amount` / `Price` 结尾；ID 用 `Long`（JSON 自动转字符串）。

### 1.6 Service

- 先定义接口再写实现；Controller、其他 Service、`XxxApiImpl` 依赖接口。
- 事务注解放在 `ServiceImpl` 的 public 方法上；跨模块调用在调用方事务内执行（见各 api 的 Javadoc）。
- 业务错误只抛 `BizException(本模块 ErrorCode)`。

### 1.7 配置

- `application.yml`（公共）+ `application-dev.yml` + `application-prod.yml`（`application-test.yml` 给测试）。
- 敏感配置一律来自环境变量（`deploy/.env`），yml 里只写 `${ENV_NAME:}`，不写默认密钥。

### 1.8 测试

- 单元测试放与被测类相同的包；集成测试放 `app` 模块，按业务分包。
- 每个功能必须有商户隔离测试；涉及并发的写操作必须有并发测试。
- **网页测试（手动验证、截图、端到端走查）一律使用 ego-lite 浏览器（ego-browser skill），不使用 Chrome**（包括 chrome-devtools、无头 Chrome）。

---

## 二、前端（`admin-web`、`mall-h5`）

### 2.1 目录

```
src/
├── api/            按模块拆文件：platform.ts、merchant.ts、member.ts…；统一用 request 实例
├── types/          类型定义，按模块拆文件；接口响应类型必须定义
├── stores/         Pinia：useXxxStore.ts，一个 store 一个文件
├── views/          页面，按业务分子目录（views/platform/、views/member/…）
├── components/     公共组件（PascalCase.vue）
├── composables/    组合式函数 useXxx.ts
├── layouts/        布局
├── router/         路由
├── styles/         全局样式与设计 token（mall-h5 的 tokens.css）
└── utils/          工具函数
```

### 2.2 规则

- TypeScript：**禁止 `any`**（必要时 `unknown`），ESLint 强制。
- 组件用 `<script setup lang="ts">`；组件文件 PascalCase，hooks / 工具 camelCase。
- 请求层拦截器解包统一响应体：`code === 0` 返回 `data`，否则抛出（并按 401 跳登录）；业务代码只拿 `data`。
- 颜色只用 token / CSS 变量，不写死色值（mall-h5 用 `tokens.css`，后台用 Element Plus 主题变量）。
- 环境配置拆分 `.env.development`、`.env.production`。

---

## 三、提交与 PR

见 `docs/plan/git-workflow.md`：Conventional Commits（`<type>(<模块>): <说明>`）、一个功能一个分支一个 PR、Squash 合并。PR 模板中的规范自查项必须逐项确认。
