# chain-store-saas

面向多商户的线上开店 SaaS：商户可选单店或连锁经营，线上商城支持快递发货和到店自提。

- 需求：[docs/requirements/PRD-v1.md](docs/requirements/PRD-v1.md)
- 架构：[技术选型](docs/architecture/tech-selection.md) · [接口规范](docs/architecture/api-conventions.md) · [数据模型](docs/architecture/data-model.md)
- 计划与流程：[功能拆分](docs/plan/backlog.md) · [Git 流程](docs/plan/git-workflow.md)
- 编码规范（开发者和 AI 都要读）：[AGENTS.md](AGENTS.md)

## 目录

| 目录 | 内容 |
|---|---|
| `backend/` | 后端，Java 25 + Spring Boot 4.2，Maven 多模块：`common`、各业务模块 `module-*`、启动模块 `app` |
| `admin-web/` | 平台后台 + 商户后台，Vue 3 + Vite + Element Plus |
| `mall-h5/` | C 端 H5，Vue 3 + Vite + Vant |
| `mock-services/` | 第三方模拟服务：`sms`（短信）、`wechatpay`（微信支付 APIv3 服务商模式 + 模拟收银台）、`logistics`（物流，仿快递 100）、`map`（地图，仿高德 Web 服务 API），均已实现 |
| `deploy/` | `docker-compose.yml`：MySQL、Redis、RocketMQ、后端、前端、模拟服务 |
| `docs/` | 需求、架构、计划 |

## 环境要求

| 工具 | 版本 |
|---|---|
| JDK | **25**（必须；`java -version` 不是 25 时先把 `JAVA_HOME` 指到 JDK 25，否则构建会被 enforcer 拒绝） |
| Maven | 3.9.9。`backend/` 和 `mock-services/` 自带 Maven Wrapper（`./mvnw`）；本机已装 Maven 3.9.x 也可以直接用（见下方说明） |
| Node.js | 22+ |
| pnpm | 9+ |
| Docker | 带 Compose v2（跑后端测试和本地中间件都需要） |

**JDK 与 Maven 的注意事项**

```bash
export JAVA_HOME=/path/to/jdk-25     # 例如 macOS：export JAVA_HOME=$(/usr/libexec/java_home -v 25)
cd backend && ./mvnw -v              # 确认输出里的 Java version 是 25
```

- `./mvnw` 会自己下载一份 Maven 3.9.9 到 `~/.m2/wrapper`，**只读 `~/.m2/settings.xml`，读不到你本机 Maven 安装目录里的 `conf/settings.xml`**。如果你的镜像源和本地仓库配置写在 Maven 安装目录（例如 `apache-maven-3.9.9/conf/settings.xml`），二选一：
  - 直接用本机的 Maven 3.9.x（`mvn verify`），前提是 `JAVA_HOME` 指向 JDK 25；
  - 或把那份 `settings.xml` 复制 / 软链到 `~/.m2/settings.xml`，再用 `./mvnw`。
- CI 一律用 `./mvnw`。
- 本地仓库位置和镜像源沿用各自机器的 Maven `settings.xml`。**项目里不提交 `settings.xml`，也不在项目里改 `localRepository`**。
- 本机同时装了多个 Docker 运行时（Docker Desktop、OrbStack 等）时，Testcontainers 和 `docker compose` 用的是当前 docker context；`docker context ls` 确认一下。

## 本地启动

### 方式一：全部用 docker-compose（最省事）

```bash
cd deploy
cp .env.example .env      # 填上各个密码、三个 JWT 密钥、短信模拟服务的签名密钥、物流（快递 100）的三项凭证和地图的 AMAP_KEY（都没有默认值；密钥可用 openssl rand -base64 48 生成）
../scripts/gen-wechatpay-mock-keys.sh >> .env   # 生成微信支付模拟服务的测试密钥（APIv3 密钥、商户密钥对、平台密钥对），追加 WECHATPAY_* 那 5 项（同名变量以后面的为准）
docker compose up -d --build
docker compose ps         # 等 backend 变成 healthy
```

| 服务 | 地址 |
|---|---|
| 后端 | http://localhost:8080 ，健康检查 `/actuator/health`，接口文档 `/swagger-ui.html` |
| 管理后台 | http://localhost:8081 （商户后台 `/merchant`，平台后台 `/platform`） |
| C 端 H5 | http://localhost:8082/s/{shopCode} |
| 微信支付模拟 | http://localhost:8091 （订单、退款、回调记录，可重发回调；收银台也在这里） |
| 短信模拟 | http://localhost:8092 （打开就是收到的短信列表，在这里看验证码） |
| 物流模拟 | http://localhost:8093 （运单列表与轨迹，可手动推进状态、重发推送） |
| 地图模拟 | http://localhost:8094 （调用记录，增删改测试 POI） |
| MySQL / Redis | 只绑定本机 `127.0.0.1:3306` / `127.0.0.1:6379` |

停止：`docker compose down`；连数据一起清掉：`docker compose down -v`。

### 方式二：中间件用 docker，代码在本机跑（日常开发）

```bash
# 1. 中间件
cd deploy && cp .env.example .env    # 同上，填好密码和密钥
docker compose up -d mysql redis rocketmq-namesrv rocketmq-broker rocketmq-init

# 2. 后端（另开一个终端；环境变量的值与 deploy/.env 保持一致）
cd backend
export MYSQL_PASSWORD=... REDIS_PASSWORD=...
export JWT_PLATFORM_SECRET=... JWT_MERCHANT_SECRET=... JWT_CUSTOMER_SECRET=...
export SMS_MOCK_APP_SECRET=...       # 与短信模拟服务一致；后端默认调 http://localhost:8092（SMS_MOCK_URL 可改）
export WECHATPAY_API_V3_KEY=... WECHATPAY_MCH_PRIVATE_KEY=... WECHATPAY_MCH_CERT=... WECHATPAY_PLATFORM_CERT=...   # 与 deploy/.env 一致；后端默认调 http://localhost:8091（WECHATPAY_BASE_URL 可改）
export KUAIDI100_CUSTOMER=... KUAIDI100_KEY=... LOGISTICS_CALLBACK_SALT=...   # 物流轨迹；后端默认调 http://localhost:8093（KUAIDI100_URL 可改）
export AMAP_KEY=...                  # 地图（可不设：不设时地图服务未启用）；后端默认调 http://localhost:8094（AMAP_URL 可改）
export SPRING_PROFILES_ACTIVE=dev
./mvnw -q install -DskipTests
./mvnw -pl app spring-boot:run

# 3. 前端（各开一个终端；/api 自动代理到 localhost:8080）
cd admin-web && pnpm install && pnpm dev     # http://localhost:5173
cd mall-h5   && pnpm install && pnpm dev     # http://localhost:5174

# 4. 模拟服务（按需）。C 端登录要用短信模拟服务：
(cd mock-services && MYSQL_PASSWORD=... SMS_MOCK_APP_SECRET=... ./mvnw -pl sms spring-boot:run)   # http://localhost:8092
(cd mock-services && MYSQL_PASSWORD=... WECHATPAY_API_V3_KEY=... WECHATPAY_PLATFORM_PRIVATE_KEY=... WECHATPAY_PLATFORM_CERT=... WECHATPAY_MCH_CERT=... ./mvnw -pl wechatpay spring-boot:run)   # http://localhost:8091
(cd mock-services && MYSQL_PASSWORD=... KUAIDI100_CUSTOMER=... KUAIDI100_KEY=... ./mvnw -pl logistics spring-boot:run)   # http://localhost:8093
(cd mock-services && MYSQL_PASSWORD=... AMAP_KEY=... ./mvnw -pl map spring-boot:run)   # http://localhost:8094
```

说明：

- 数据库表由 Flyway 在后端启动时自动创建，不需要手工执行 SQL。
- 方式二里后端默认**不连 RocketMQ**（本地消息表里的消息会停在 `PENDING`）。要连的话需要让本机能按 broker 登记的地址访问到它，最简单的办法是用方式一；细节见 `backend/common` 的 `MqEnvironmentPostProcessor` 说明。
- **平台后台**（`/platform`）用账号密码登录。初始管理员由 `deploy/.env` 的 `PLATFORM_ADMIN_USERNAME` / `PLATFORM_ADMIN_PASSWORD` 指定，后端启动时自动创建（方式二里 `export` 这两个变量）。
- **开一家店**：打开 C 端的入驻申请页 http://localhost:8082/apply 提交申请 → 平台后台「入驻审核」里审核通过（先在「套餐」里建一个套餐）→ 得到店铺编码 `shopCode` 和商户 ID。进度查询要短信验证码，到短信模拟服务的页面（8092）看。
- **C 端登录**（F4）：打开 `http://localhost:8082/s/{shopCode}/login`（方式二是 5174），输入手机号获取验证码，到短信模拟服务的页面（8092）看验证码后登录。
- **商户后台登录**（F2）：打开 `http://localhost:8081/merchant/login`（方式二是 5173），用入驻申请的联系人手机号选「验证码登录」，到短信模拟服务的页面（8092）看验证码；老板账号首次登录后按提示设置密码，之后可以用密码登录。在「员工」里可以添加管理员、店长、店员（新员工同样先用验证码登录）。
- 营业执照上传走对象存储（缤纷云 Bitiful）。没配置 `BITIFUL_ACCESS_KEY` 时入驻申请不收营业执照文件，其余流程不受影响。

### 试一下示例接口

地基附带一组示例接口（`/api/merchant/v1/demo-notes`），演示统一响应、分页、错误码、幂等和商户隔离：

```bash
# 商户 token：调登录接口（/api/merchant/v1/auth/login 或 login-by-sms）返回的 session.token
TOKEN=<商户 token>
curl -s -X POST localhost:8080/api/merchant/v1/demo-notes \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $(uuidgen)" -H 'Content-Type: application/json' \
  -d '{"title":"hello","priceAmount":1999}'
curl -s "localhost:8080/api/merchant/v1/demo-notes?pageNo=1&pageSize=10&sort=createdAt,desc" -H "Authorization: Bearer $TOKEN"
```

换成另一个商户的员工 token 再查，看不到这个商户的数据。

## 测试与检查

```bash
cd backend       && ./mvnw verify                      # 单元 + 集成测试（Testcontainers 起 MySQL / Redis / RocketMQ，需要 Docker）
cd mock-services && ./mvnw verify
cd admin-web     && pnpm lint && pnpm test && pnpm build
cd mall-h5       && pnpm lint && pnpm test && pnpm build
```

CI（GitHub Actions，`.github/workflows/ci.yml`）在每个 PR 上跑同样的检查。
