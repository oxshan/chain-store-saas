# chain-store-saas

面向多商户的连锁零售 SaaS 平台：支持**单店（`SINGLE`） / 连锁（`CHAIN`）**经营模式与**共享库存（`SHARED`） / 独立库存（`PER_STORE`）**模式，提供平台运营后台、商户管理后台、C 端 H5 商城与店员移动核销端，线上商城同时支持**快递发货**与**到店自提核销**。

**V1 里程碑状态**：F1–F21 核心功能已全部落地，9/9 端到端联调场景验收通过（详见 [V1 第一期联调与验收总报告](docs/qa/v1-acceptance.md)），后端与模拟服务均已完成 [CONVENTIONS.md](CONVENTIONS.md) 分层与 MyBatis 规范重构并实现自动化门禁零豁免达标。

> **文档导航**：[需求文档 (PRD)](docs/requirements/PRD-v1.md) · [技术选型](docs/architecture/tech-selection.md) · [接口规范](docs/architecture/api-conventions.md) · [数据模型](docs/architecture/data-model.md) · [代码规范 (CONVENTIONS)](CONVENTIONS.md) · [编码规范 (AGENTS)](AGENTS.md) · [V1 验收总报告](docs/qa/v1-acceptance.md)

---

## 核心功能全景（V1）

| 业务域 | V1 已落地核心能力 |
|---|---|
| **平台运营治理** | 平台管理员认证、套餐管理（门店/商品配额）、C 端品牌入驻申请与审核、自动分配店铺编码 `shopCode` 与微信子商户号、商户停用/恢复与套餐到期拦截/续期、平台审计日志 |
| **商户开店与门店** | F18 五步开店初始化引导（锁定库存模式与未开店 C 端筹备页拦截）、F20 商户概况首页（今日待处理与经营概览）、门店与总部仓管理、员工多角色（老板/管理员/店长/店员）及门店范围隔离、高德地图点选定位、自提时段规则与不可预约日期 |
| **商品与库存** | 商品分类、多规格 SKU 与不加价加购选项、Bitiful 预签名图片上传、连锁复制模式（总部建品、按门店异步下发与更新同步、门店独立改价/上下架、同步策略与任务监控）、原子库存扣减/回补/出入库台账流水与低库存预警 |
| **营销与会员** | 顾客在店铺登录自动入会、会员列表与积分流水/手动调整、满减活动（多档位与商品范围）、优惠券模板/领券中心/我的优惠券与锁定解锁 |
| **交易、支付与履约** | 购物车分组结算、确定性计价引擎（满减 → 优惠券 → 积分抵现 → 运费模板）、三级单表订单（`PAY`/`SHOP`/`ITEM`）、微信支付 APIv3 服务商模式（统一下单、模拟收银台、验签解密回调与定时查单补偿）、多包裹分包发货与快递 100 轨迹自动订阅/签收缩短收货倒计时、12 位自提核销码（PC 后台 + 店员 H5 核销）、未发货免审仅退款与已发货退货退款金额/积分守恒分摊、超时取消/自动确认收货/售后期完结/超期未自提定时兜底、顾客侧即时与延时短信通知 |

---

## 技术栈与系统架构

### 技术栈总览

| 分层 | 核心技术与版本 |
|---|---|
| **后端应用** | Java **25**（虚拟线程）、Spring Boot **4.2.0**、MyBatis-Plus **3.5.19**、Flyway（`flyway-mysql`）、Springdoc OpenAPI **3.3.0**、ArchUnit **1.5.1**、AWS SDK S3 **2.61.0**（Bitiful 预签名）、Jsoup **1.21.1** |
| **管理后台 (`admin-web`)** | Vue **3.5.47**、TypeScript **6.0.3**、Vite **8.4.3**、Pinia **4.1.0**、Vue Router **5.7.1**、Element Plus **2.14.9**、Axios **1.22.0** |
| **移动端 H5 (`mall-h5`)** | Vue **3.5.47**、TypeScript **6.0.3**、Vite **8.4.3**、Pinia **4.1.0**、Vue Router **5.7.1**、Vant **4.10.2**、Axios **1.22.0** |
| **数据与消息基础设施** | MySQL **8.4**、Redis **7.4**（`redis:7.4-alpine`）、Apache RocketMQ **5.5.0**（gRPC Proxy，`rocketmq-v5-client-spring-boot-starter` **2.3.6** / `rocketmq-client-java` **5.2.2**） |
| **模拟服务 (`mock-services`)** | 4 个独立 Spring Boot **4.2.0** + MyBatis-Plus **3.5.19** 应用（`wechatpay` / `sms` / `logistics` / `map`），各自使用同实例独立 MySQL 库与自带 Web 控制台 |

### 后端模块化单体（13 代码模块）

后端位于 `backend/`，包含 `common`、`app` 以及 11 个业务模块（`./mvnw verify` 含父 POM `chain-store-backend` 共 14 模块）。所有业务模块统一采用标准分层包结构（`api / controller / service / service.impl / mapper / model / dto / bo / enums / convert / config / job / mq`），彻底禁止 `internal` 平铺包；跨模块调用只允许依赖对方 `api` 包，且每个模块只能读写归属自己前缀的表（共 **57** 张表，由 30 份 Flyway 迁移脚本自动初始化）。

其中 `module-platform` 位于依赖图最底层，**零下游业务模块依赖**，通过 `platform.api` 定义的 SPI 扩展点（如 `MerchantOpenedListener`、`InventoryModeLockedListener`、`PlanUsageProvider`、`SubMerchantAllocator` 等）由下游模块反转实现，避免循环依赖。

| 模块 | 表前缀 | 表数 | 核心职责 |
|---|---|---:|---|
| `common` | `sys_` | 6 | 统一响应/异常/错误码、多租户插件、三端 JWT 与权限、幂等防重、雪花 ID、Outbox 消息投递、短信/对象存储/地图/通知基础设施 |
| `app` | `sys_` | — | 装配全部模块启动对外 REST、承载 Flyway 迁移脚本、全量集成测试与 ArchUnit 架构守卫 |
| `module-platform` | `plat_` | 5 | 平台管理员、套餐配额、入驻申请与审核、商户生命周期与商户经营设置 |
| `module-auth` | `auth_` | 5 | 员工账号与多店铺登录、商户员工角色与门店范围权限、C 端顾客与收货地址 |
| `module-store` | `store_` | 6 | 门店与总部仓、总分关系、自提时段规则、不可预约日期与时段预约占用 |
| `module-mall` | `mall_` | 1 | C 端店铺首页装修配置 |
| `module-product` | `prd_` | 7 | 商品分类、总部商品/SKU/选项、复制模式总分关系、同步策略与同步任务 |
| `module-inventory` | `inv_` | 2 | 总部仓与门店 SKU 库存、出入库与扣减回补流水 |
| `module-order` | `ord_` | 7 | 购物车、三级单表订单（`PAY`/`SHOP`/`ITEM`）、商品与地址快照、操作日志、售后单与明细 |
| `module-fulfillment` | `ful_` | 8 | 运费模板与规则、物流公司字典、12 位自提核销码、快递包裹明细、物流轨迹与推送日志 |
| `module-payment` | `pay_` | 3 | 支付单、退款单、支付渠道抽象（微信支付 APIv3 服务商模式）与回调日志 |
| `module-member` | `mbr_` | 2 | 店铺会员档案、积分赚取/抵现/扣回/调整流水 |
| `module-marketing` | `mkt_` | 5 | 优惠券模板与适用范围、会员优惠券实例、满减活动与适用范围 |

### 异步事件总线（Outbox → RocketMQ）

业务写库与发消息统一通过本地消息表 `sys_mq_outbox`（`MqOutbox`）在同一数据库事务内落盘，再由定时投递器投递至 RocketMQ 5（支持延时消息 `publishAt`），消费端按 `msgKey` / 业务唯一键幂等处理。`deploy/docker-compose.yml` 的 `rocketmq-init` 共预置 **8 个 Topic 与 9 个消费组**（含 7 个业务 Topic / 8 个业务消费组及 1 个地基端到端验证 Topic）：

| Topic | 消费组（Consumer Group） | 用途说明 |
|---|---|---|
| `customer-logged-in-shop` | `member-customer-logged-in-shop` | 顾客在店铺登录成功后触发会员模块自动入会 |
| `product-sync` | `product-sync` | 总部商品下发与更新异步同步至门店副本 |
| `order-unpaid-timeout` | `order-unpaid-timeout-cancel` | 未支付订单延时超时取消并释放库存/时段/券/积分 |
| `order-paid` | `order-paid-pickup`<br>`order-paid-points` | **双消费组独立消费**：<br>1. 履约生成自提核销码与短信通知<br>2. 订单/会员按原 `PAY` 单幂等发放购物赠分 |
| `shipment-created` | `shipment-created-track` | 包裹发货后自动向物流网关发起轨迹订阅 |
| `shipment-signed` | `order-shipment-signed-confirm` | 包裹首次签收后缩短订单自动确认收货倒计时 |
| `notification-sms` | `notification-sms` | 顾客侧即时与延时短信通知发送 |
| `foundation-demo` | `foundation-demo-consumer` | 地基 Outbox → RocketMQ 端到端链路验证 |

### 多租户与资金安全防线

- **三端独立 JWT Realm**：平台（`PLATFORM`，12h）、商户（`MERCHANT`，12h，token 内携带 `merchantId`）、顾客（`CUSTOMER`，30d）使用三套独立签名密钥，互不通用；商户后台绝不接受前端传入 `merchantId`，跨商户资源访问统一按「不存在」返回。
- **严格多租户拦截器**：`StrictTenantLineInnerInterceptor` + `MerchantTenantLineHandler` 自动为商户业务表读写注入 `merchant_id`；缺少商户上下文访问商户表直接抛 `MissingMerchantContextException` 拒绝执行；在 INSERT / UPDATE 中手写 `merchant_id` 会被直接拦截；仅 **10 项平台级表规则**（`TenantProperties.DEFAULT_IGNORE_TABLES`：`plat_*` 等）在忽略清单内；`@InterceptorIgnore(tenantLine = "true")` 禁止标注在类上，且只允许 `ModuleBoundaryTest.TENANT_IGNORE_WHITELIST` 登记的 **9 个跨商户只读方法**（登录反查、支付/退款/物流异步回调反查、定时补偿与兜底扫描），查出 `merchant_id` 后立即切入 `MerchantContext.callAs` / `runAs`。
- **接口与资金防重**：创建订单、支付、退款、核销等写接口标注 `@Idempotent`（要求请求头 `Idempotency-Key`，Redis 24 小时内同 key 返回相同结果），叠加业务唯一键（订单号、台账 `biz_no` 唯一索引）、SQL 条件原子扣减（`WHERE available >= ?`）与乐观锁（`@Version`）。

### 4 大第三方模拟服务

位于 `mock-services/`，与 `backend` 零代码共享、纯 HTTP 1:1 仿真真实第三方协议，均已完成 MyBatis-Plus 与标准分层重构并自带 Web 控制台：

| 服务目录 | 默认端口 | 独立库名 | 模拟协议与控制台能力 | 文档 |
|---|---:|---|---|---|
| `mock-services/wechatpay` | `8091` | `mock_wechatpay` | 微信支付 APIv3 服务商模式（RSA 签名、AES-GCM 回调、子商户分配、退款）+ 模拟收银台与回调重发控制台 | [README](mock-services/wechatpay/README.md) |
| `mock-services/sms` | `8092` | `mock_sms` | HMAC-SHA256 签名短信发送接口 + 验证码与通知短信收件箱 | [README](mock-services/sms/README.md) |
| `mock-services/logistics` | `8093` | `mock_logistics` | 仿快递 100 实时查询与订阅签名推送 + 运单轨迹查看、手动推进状态与重推控制台 | [README](mock-services/logistics/README.md) |
| `mock-services/map` | `8094` | `mock_map` | 仿高德 Web 服务 API（地理编码、逆地理编码、IP 定位、输入提示）+ 调用记录与测试 POI 管理台 | [README](mock-services/map/README.md) |

---

## 仓库目录结构

| 目录 / 文件 | 说明 |
|---|---|
| `backend/` | Java 25 + Spring Boot 4.2 后端多模块项目（`common`、11 个 `module-*`、`app`） |
| `admin-web/` | 平台后台（`/platform`）+ 商户后台（`/merchant`），Vue 3 + TypeScript + Vite + Element Plus |
| `mall-h5/` | C 端商城与入驻申请（`/apply`、`/s/{shopCode}`）+ 店员移动核销端（`/staff/{shopCode}`），Vue 3 + TypeScript + Vite + Vant |
| `mock-services/` | 4 个独立第三方模拟服务：`wechatpay`、`sms`、`logistics`、`map` |
| `deploy/` | `docker-compose.yml`、`.env.example`、MySQL 多库初始化脚本与 RocketMQ Broker 配置 |
| `scripts/` | 微信支付模拟密钥生成脚本（`gen-wechatpay-mock-keys.sh`）、F21 隔离演示脚本（`seed-demo.sh`）、设计原型同步脚本（`sync-design.sh`） |
| `docs/` | 需求、架构设计、开发计划与 V1 联调验收报告及脱敏截图 |
| `design/` | 由设计工具同步的静态 HTML 原型与截图（只读同步目录，详见 [design/README.md](design/README.md)） |
| `CONVENTIONS.md` | 前后端代码规范（包结构、分层依赖、命名、MyBatis XML、Lombok、前端目录与样式 Token） |
| `AGENTS.md` | 开发者与 AI 工作者必读编码约束 |

---

## 环境要求与快速开始

### 环境要求

| 工具 | 版本 |
|---|---|
| JDK | **25**（必须；`java -version` 不是 25 时先把 `JAVA_HOME` 指到 JDK 25，否则构建会被 enforcer 拒绝） |
| Maven | **3.9.9**。`backend/` 和 `mock-services/` 自带 Maven Wrapper（`./mvnw`）；本机已装 Maven 3.9.x 也可直接使用（见下方说明） |
| Node.js | **22+** |
| pnpm | **9+**（仓库声明 `pnpm@9.0.6`） |
| Docker | 带 Compose v2（跑后端集成测试和本地中间件都需要） |

**JDK、Maven 与 Docker 注意事项**

```bash
export JAVA_HOME=/path/to/jdk-25     # 例如 macOS：export JAVA_HOME=$(/usr/libexec/java_home -v 25)
cd backend && ./mvnw -v              # 确认输出里的 Java version 是 25
```

- `./mvnw` 会自行下载 Maven 3.9.9 到 `~/.m2/wrapper`，**只读 `~/.m2/settings.xml`，读不到本机 Maven 安装目录里的 `conf/settings.xml`**。若镜像源和本地仓库配置在安装目录（例如 `apache-maven-3.9.9/conf/settings.xml`），二选一：
  - 直接使用本机 Maven 3.9.x（`mvn verify`），前提是 `JAVA_HOME` 指向 JDK 25；
  - 或将该 `settings.xml` 复制 / 软链到 `~/.m2/settings.xml`，再用 `./mvnw`。
- CI 一律使用 `./mvnw`。
- 本地仓库位置和镜像源沿用各自机器的 Maven `settings.xml`。**项目里不提交 `settings.xml`，也不在项目里改 `localRepository`**。
- 本机同时装了多个 Docker 运行时（Docker Desktop、OrbStack 等）时，Testcontainers 和 `docker compose` 使用当前 docker context，可用 `docker context ls` 确认。

---

### 方式一：Docker Compose 全栈一键启动（推荐）

在仓库根目录执行：

```bash
cp deploy/.env.example deploy/.env
# 编辑 deploy/.env：填入数据库/Redis 密码、三端 JWT 密钥（各 >= 32 字节，可用 openssl rand -base64 48 生成）、
# 初始平台管理员密码、SMS_MOCK_APP_SECRET、快递 100 三项凭证（KUAIDI100_CUSTOMER / KUAIDI100_KEY / LOGISTICS_CALLBACK_SALT）
# 和地图 AMAP_KEY（均无默认值）

# 追加生成 5 项微信支付模拟服务测试密钥（同名变量以后面的为准）
./scripts/gen-wechatpay-mock-keys.sh >> deploy/.env

# 构建并启动全栈，等待服务健康就绪
docker compose -f deploy/docker-compose.yml up -d --build --wait
```

停止：`docker compose -f deploy/docker-compose.yml down`；连同数据卷清理：`docker compose -f deploy/docker-compose.yml down -v`。

#### 访问入口与端口速查

| 入口 / 服务 | 访问地址 | 说明 |
|---|---|---|
| 平台后台 | `http://localhost:8081/platform/login` | 使用 `deploy/.env` 中 `PLATFORM_ADMIN_USERNAME` / `PLATFORM_ADMIN_PASSWORD` 登录 |
| 商户后台 | `http://localhost:8081/merchant/login` | 审核通过后用入驻联系人手机号验证码登录，首次登录后设置密码 |
| C 端品牌入驻 | `http://localhost:8082/apply` | 提交入驻申请；进度查询 `/apply/progress` |
| C 端店铺商城 | `http://localhost:8082/s/{shopCode}` | 浏览商品、选店加购下单；顾客登录 `/s/{shopCode}/login` |
| 店员移动核销端 | `http://localhost:8082/staff/{shopCode}/login` | 门店员工手机端扫码/输码自提核销 |
| 后端 API 与文档 | `http://localhost:8080` | 健康检查 `/actuator/health`；Swagger 文档 `/swagger-ui.html`（`SWAGGER_ENABLED=true` 时开放） |
| 微信支付模拟控制台 | `http://localhost:8091` | 查看支付单/退款单/回调记录、重发回调、模拟收银台 |
| 短信模拟控制台 | `http://localhost:8092` | 实时查看登录验证码与业务通知短信 |
| 物流模拟控制台 | `http://localhost:8093` | 查看运单轨迹、手动推进签收状态、重发回调推送 |
| 地图模拟控制台 | `http://localhost:8094` | 查看地理编码/定位调用记录、维护测试 POI |
| MySQL / Redis | `127.0.0.1:3306` / `127.0.0.1:6379` | 仅绑定本机回环地址 |

#### 首次开店走通路径

1. 打开 `http://localhost:8082/apply` 提交品牌入驻申请（进度查询验证码在 `http://localhost:8092` 查看）。
2. 登录平台后台 `http://localhost:8081/platform/login` → 先在「套餐」新建套餐 → 在「入驻审核」通过申请，获得店铺编码 `shopCode` 与模拟微信子商户号。
3. 打开商户后台 `http://localhost:8081/merchant/login`，使用申请联系人手机号选择「验证码登录」（`:8092` 看码），首次登录后按提示设置密码；在「员工」页可添加管理员、店长、店员。
4. 按 F18 开店初始化引导完成 5 步配置（选择库存模式、完善门店/履约/运费与上架商品）后，即可访问 `http://localhost:8082/s/{shopCode}` 体验完整 C 端下单与履约链路。

---

### 方式二：本地前后端热更新开发

只用 Docker 启动中间件，应用代码在本机热更新运行：

```bash
# 1. 启动中间件（先按方式一准备好 deploy/.env）
docker compose -f deploy/docker-compose.yml up -d mysql redis rocketmq-namesrv rocketmq-broker rocketmq-init

# 2. 启动后端（环境变量与 deploy/.env 保持一致）
cd backend
export MYSQL_PASSWORD=... REDIS_PASSWORD=...
export JWT_PLATFORM_SECRET=... JWT_MERCHANT_SECRET=... JWT_CUSTOMER_SECRET=...
export PLATFORM_ADMIN_USERNAME=admin PLATFORM_ADMIN_PASSWORD=...
export SMS_MOCK_APP_SECRET=...       # 默认调 http://localhost:8092（SMS_MOCK_URL 可改）
export WECHATPAY_API_V3_KEY=... WECHATPAY_MCH_PRIVATE_KEY=... WECHATPAY_MCH_CERT=... WECHATPAY_PLATFORM_CERT=...   # 默认调 http://localhost:8091（WECHATPAY_BASE_URL 可改）
export KUAIDI100_CUSTOMER=... KUAIDI100_KEY=... LOGISTICS_CALLBACK_SALT=...   # 默认调 http://localhost:8093（KUAIDI100_URL 可改）
export AMAP_KEY=...                  # 可留空（留空时地图服务未启用）；默认调 http://localhost:8094（AMAP_URL 可改）
export SPRING_PROFILES_ACTIVE=dev
./mvnw -q install -DskipTests
./mvnw -pl app spring-boot:run

# 3. 启动前端（另开两个终端；/api 自动代理到 http://localhost:8080）
cd admin-web && pnpm install && pnpm dev     # http://localhost:5173
cd mall-h5   && pnpm install && pnpm dev     # http://localhost:5174

# 4. 按需启动模拟服务（C 端与商户验证码登录需要 sms）
(cd mock-services && MYSQL_PASSWORD=... SMS_MOCK_APP_SECRET=... ./mvnw -pl sms spring-boot:run)   # http://localhost:8092
(cd mock-services && MYSQL_PASSWORD=... WECHATPAY_API_V3_KEY=... WECHATPAY_PLATFORM_PRIVATE_KEY=... WECHATPAY_PLATFORM_CERT=... WECHATPAY_MCH_CERT=... ./mvnw -pl wechatpay spring-boot:run)   # http://localhost:8091
(cd mock-services && MYSQL_PASSWORD=... KUAIDI100_CUSTOMER=... KUAIDI100_KEY=... ./mvnw -pl logistics spring-boot:run)   # http://localhost:8093
(cd mock-services && MYSQL_PASSWORD=... AMAP_KEY=... ./mvnw -pl map spring-boot:run)   # http://localhost:8094
```

本地开发说明：

- **数据库初始化**：后端启动时由 Flyway 自动执行全部迁移脚本，无需手工建表。
- **RocketMQ 连接**：方式二未设置 `ROCKETMQ_ENDPOINTS` 时默认不连 RocketMQ，本地消息表 `sys_mq_outbox` 中的消息会停留在 `PENDING`；需要本机直连时需确保宿主机能按 Broker 登记地址访问，最省事的方式是使用方式一（细节见 `backend/common` 的 `MqEnvironmentPostProcessor`）。
- **对象存储（Bitiful）**：`BITIFUL_ACCESS_KEY` 留空时不启用对象存储，入驻申请不收营业执照文件，其余核心流程不受影响。
- **高德 JS 地图**：`AMAP_JS_KEY` / `AMAP_JS_SECURITY_CODE` 留空时，商户后台门店编辑页仍支持手动输入经纬度。

---

### 方式三：橘子蛋糕三店隔离演示实例（F21）

需要独立体验预置数据的三店连锁商城时，在**独立工作区**的仓库根目录执行本节，无需启动上述常规开发环境。`scripts/seed-demo.sh` 会基于项目 Compose 配置创建随机命名的独立 `dev` 项目（独立 MySQL/Redis/RocketMQ 卷与网络），仅向 `127.0.0.1` 暴露 H5 与短信模拟服务的随机端口，后端与其余模拟服务走内部网络，所有业务数据均经公开 API 创建。

#### 安全约束与运行准备

- **运行条件**：macOS / Linux、Bash、Python 3.9+、OpenSSL、上述 JDK 25 / Node 22+ / pnpm 工具，以及支持 `config --format json` 和 `up --wait --wait-timeout` 的 Docker Compose。
- **镜像预备**：先在本机备好 `mysql:8.4`、`redis:7.4-alpine`、`apache/rocketmq:5.5.0`、`eclipse-temurin:25-jre` 和 `nginx:1.29-alpine` 镜像，脚本不会拉取或构建镜像。
- **环境变量与安全边界**：
  - Docker 必须通过本机 Unix socket 访问，使用默认或当前本地 context；运行前需移除 `DOCKER_HOST`、`DOCKER_CONTEXT`、`COMPOSE_PROJECT_NAME`、`BASE_URL` 以及 `WECHATPAY_BASE_URL`、`WECHATPAY_NOTIFY_URL`、`WECHATPAY_MOCK_PUBLIC_URL`、`KUAIDI100_URL`、`LOGISTICS_CALLBACK_URL` 等目标覆盖变量。
  - 脚本不读取 `deploy/.env`，会自动生成本次演示凭据；`target/seed-demo/` 下的 Compose 配置与 `state.json` 包含本地测试密钥与会话，仅当前用户可读，**切勿分享、提交或复制到其他工作区**，勿让他人使用该实例。
  - 缺少 `SPRING_PROFILES_ACTIVE=dev`、传入目标 URL、缺少初始化状态、容器身份或隔离配置不符均会拒绝写入；已有目录时 `--init` 会退出；本批要求新建隔离项目（第一批缺少内部支付回调配置的旧实例会被拒绝，保留旧数据请另用独立工作区）。
  - 模拟收银台仅在内部网络可用，脚本通过 H5 容器内 `wget` 触发签名回调，宿主机浏览器无法直接打开该收银台，无需填写真实支付信息。

```bash
# 1. 准备当前工作区构建产物（先确认 java -version 为 25）
java -version
(cd backend && ./mvnw -DskipTests package)
(cd mock-services && ./mvnw -DskipTests package)
(cd mall-h5 && pnpm install --frozen-lockfile && pnpm build)

# 2. 首跑创建隔离演示实例（自动建品、下发、入库并跑通两单支付、核销与发货）
SPRING_PROFILES_ACTIVE=dev ./scripts/seed-demo.sh --init

# 3. 同一工作区无参数复跑（校验各店数据幂等性并重新打印入口）
SPRING_PROFILES_ACTIVE=dev ./scripts/seed-demo.sh
```

#### 三店基线、测试账号与验收要点

- **演示范围**：包含套餐、连锁入驻与审核、独立库存（不建总部仓）、三店门店价、五类商品（生日蛋糕、慕斯、千层、切块、面包）、不加价蜡烛与生日牌选项、面包满 99 元包邮模板、满 60 减 6 优惠券、满 200 减 20 满减活动；未接入对象存储，商品使用默认占位图。
- **测试账号**：老板 `13900002101`、顾客 `13900002102`（已含默认上海地址；验证码在脚本打印的本地短信页查看，刚初始化后需等待同号 60 秒发送间隔）。
- **三店起价、库存与自提时段基线**（每店 12 款商品、21 个独立 SKU、21 笔初始入库流水；每日 10:00–20:00 按小时划定 10 个不重复次日自提时段）：

| 门店 | 橘子云朵起价 | 每个 SKU 初始库存 | 全店初始 → 履约后库存 | 每段自提容量 |
|---|---:|---:|---:|---:|
| 静安寺烘焙坊 | ¥168 | 8 | 168 → 167 | 10 |
| 新天地手作店 | ¥169 | 12 | 252 → 251 | 20 |
| 徐家汇店 | ¥170 | 16 | 336 → 336 | 30 |

- **验收与幂等复跑**：使用 `ego-lite` 打开输出的 `http://127.0.0.1:<端口>/s/<shopCode>` 切换三店核对「橘子云朵生日蛋糕」规格（6 寸/8 寸 × 原味/海盐奶油、蜡烛、生日牌与提前 4 小时预订提示）；登录顾客 `/orders` 核对静安寺自提单（¥168，已核销）与新天地快递单（黄油海盐卷 ¥13 + 运费 ¥10，已发模拟顺丰包裹）。无参数复跑（含中断续跑或跨日复跑）均使用固定幂等键校验，应输出 `业务写请求 0`、下发任务为 1、三店流水依次为 `22 / 22 / 21` 笔且各有 10 个次日时段（请勿在演示实例中混入其他业务数据）。

#### 清理演示实例

确认不再需要演示数据时，在原工作区核对 `ps` 输出的容器名后再执行清理（会永久删除本次演示卷；初始化启动失败未生成 `state.json` 时同样适用）：

```bash
project=$(python3 -c 'import json; print(json.load(open("target/seed-demo/compose.json"))["name"])')
docker compose --env-file /dev/null -p "$project" -f target/seed-demo/compose.json ps -a
docker compose --env-file /dev/null -p "$project" -f target/seed-demo/compose.json down -v && rm -r target/seed-demo
```

---

## 多环境配置说明

### 后端 Profile 配置（`backend/app/src/main/resources/`）

- `application.yml`：所有环境公共配置（MySQL/Redis/Flyway `out-of-order: true`/MyBatis-Plus/虚拟线程/三端 JWT TTL）；所有敏感密钥均通过 `${ENV_NAME:}` 注入，严禁写入硬编码默认密钥。
- `application-dev.yml`（`SPRING_PROFILES_ACTIVE=dev`）：默认开启 Swagger 与微信模拟子商户号，上游默认指向本地 `:8091–8094` 模拟服务，`com.chainstore` 日志级别为 `DEBUG`。
- `application-prod.yml`（`SPRING_PROFILES_ACTIVE=prod`）：默认关闭 Swagger（`SWAGGER_ENABLED:false`）与模拟子商户号（`WECHATPAY_MOCK_SUB_MERCHANT:false`），上游切换至真实微信支付、快递 100 与高德生产地址，清空默认服务商商户号/APPID，日志收敛为 `INFO` / `WARN`。
- `application-test.yml`（位于 `src/test/resources/`）：测试专用配置，关闭 Outbox 定时扫描、支付定时查单与订单定时兜底任务（由测试显式触发），并设置 `chainstore.payment.provider=none`。

### 前端环境配置（`admin-web/` 与 `mall-h5/`）

- 两个前端应用均已拆分受 Git 跟踪的 `.env.development` 与 `.env.production`（不含真实密钥）；本机私有覆盖请放入 `.env.*.local`。
- 开发期通过 `VITE_API_BASE_URL=/api` 与 `VITE_API_PROXY=http://localhost:8080` 由 Vite 代理转发至本地后端；`admin-web` 开发期额外指定 `VITE_MALL_ORIGIN=http://localhost:5174` 用于生成开店向导预览链接与二维码。
- 生产构建统一走同源相对路径 `/api`（由容器内 nginx 转发至 `BACKEND_URL`）；`admin-web` 的高德 JS API Key 运行时从 nginx 提供的 `/_amap-config.json` 读取，避免在构建产物中硬编码密钥。

---

## 测试、规范门禁与 CI 说明

### 本地完整验证命令

提 PR 前在本地执行完整验证（需本机 Docker 就绪以支持 Testcontainers 启动真实 MySQL / Redis / RocketMQ）：

```bash
cd backend       && ./mvnw verify
cd mock-services && ./mvnw verify
cd admin-web     && pnpm lint && pnpm test && pnpm build
cd mall-h5       && pnpm lint && pnpm test && pnpm build
```

### 自动化规范门禁

- **架构与模块边界（`ModuleBoundaryTest`）**：零豁免强制跨模块仅依赖对方 `api` 包、`api` 仅依赖本模块 `api` 与 `common`、彻底禁止 `internal` 平铺包、实体与 Mapper 及 XML 仅访问本模块前缀表、商户业务实体必须继承 `MerchantEntity`、`@InterceptorIgnore(tenantLine)` 仅允许 9 个登记的只读白名单方法。
- **分层与 MyBatis 规范（`ConventionsArchTest`）**：强制 Controller 不依赖 Mapper 且公共方法签名不暴露 `model` 实体、Mapper 仅限本模块 `service.impl / job / mq` 调用、生产代码禁止 `Wrappers` / `*Wrapper` 及 MyBatis SQL 注解、Mapper XML 禁止 `SELECT *` 且含 SQL 的 XML 必须定义 `BaseResultMap` 与 `Base_Column_List`、Controller 与 `api` 实现遵守包归属与命名约束。
- **多环境配置安全（`ProfileConfigTest`）**：自动校验 `default / dev / prod / test` 配置加载无冲突、`prod` 安全默认值生效，以及所有敏感配置项在无环境变量时为空字符串。
- **前端质量门禁**：双端 ESLint 启用 `--max-warnings 0` 与 `@typescript-eslint/no-explicit-any: error`；视觉配色统一使用 CSS 变量与设计 Token（`admin-web/src/styles/theme.css`、`mall-h5/src/styles/tokens.css`）。
- **网页端到端走查**：手工验证、截图留档与全栈 UI 走查统一使用 `ego-browser`（`ego-lite`），不使用 Chrome。

### GitHub Actions CI 轻测策略

GitHub Actions（[.github/workflows/ci.yml](.github/workflows/ci.yml)）包含 6 项检查：`Detect changes`、`backend (mvn verify)`、`mock-services (mvn verify)`、`admin-web (lint + test + build)`、`mall-h5 (lint + test + build)` 与 `docker-compose config`。对 PR 和推送到 `main` 的提交按变更路径选择运行，手动触发（`workflow_dispatch`）时全量执行。三种触发方式下的 Maven 作业均执行轻测，完整 `./mvnw verify` 在提 PR 前由开发者在本地执行：

- **后端**：`./mvnw -B -ntp test -DexcludedGroups=integration`，覆盖全部单元测试、`ModuleBoundaryTest`、`ConventionsArchTest` 与 `ProfileConfigTest`。
- **模拟服务**：`./mvnw -B -ntp test -Dtest='!*ApplicationTest'`，排除依赖 Testcontainers 的应用集成测试。

为兼容分支保护规则，两个 Maven 作业的检查名称仍保持 `mvn verify`。

---

## 核心文档索引

### 需求与规范
- [V1 产品需求文档 (PRD-v1)](docs/requirements/PRD-v1.md)
- [代码规范 (CONVENTIONS.md)](CONVENTIONS.md)
- [开发者与 AI 编码规范 (AGENTS.md)](AGENTS.md)

### 架构设计
- [技术选型与模块划分](docs/architecture/tech-selection.md)
- [REST 接口规范](docs/architecture/api-conventions.md)
- [数据模型与表前缀约定](docs/architecture/data-model.md)

### 开发计划与协作流程
- [功能拆分与依赖关系 (Backlog)](docs/plan/backlog.md)
- [Git 分支、提交、PR 与迁移脚本规范](docs/plan/git-workflow.md)
- [未支付取消与建单优惠快照约定](docs/plan/order-cancel.md)

### 验收与测试报告
- [V1 第一期联调与验收总报告](docs/qa/v1-acceptance.md)
- [V1 后端自动化验收明细报告（场景 5 / 6 / 8 / 9）](docs/qa/v1-acceptance-backend.md)
- [V1 全栈网页验收明细报告（场景 1 / 2 / 3 / 4 / 7）](docs/qa/v1-acceptance-web.md)

### 原型与模拟服务文档
- [UI 原型索引](design/README.md)
- [微信支付模拟服务说明](mock-services/wechatpay/README.md)
- [短信模拟服务说明](mock-services/sms/README.md)
- [物流模拟服务说明](mock-services/logistics/README.md)
- [地图模拟服务说明](mock-services/map/README.md)
