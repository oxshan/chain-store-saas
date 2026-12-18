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

## 橘子蛋糕三店演示（F21 第二批）

需要单独体验 C 端时，在**独立工作区**的仓库根目录执行本节。无需启动下文的常规开发环境。脚本用项目自带的 Compose 配置创建随机命名的本机 `dev` 项目，单独分配 MySQL、Redis、RocketMQ 卷和网络。只向 `127.0.0.1` 发布 H5 和短信模拟服务的随机端口，后端及其余 mock 走内部网络。业务数据全部经公开 API 创建。

### 准备与运行

使用 macOS / Linux、Bash、Python 3.9+、OpenSSL、上表的 Java / Node 工具和支持 `config --format json`、`up --wait --wait-timeout` 的 Docker Compose。Docker 必须通过本机 Unix socket 访问，使用默认或当前本地 context，移除 `DOCKER_HOST`、`DOCKER_CONTEXT`、`COMPOSE_PROJECT_NAME`、`BASE_URL` 等目标覆盖变量。先在本机备好 `mysql:8.4`、`redis:7.4-alpine`、`apache/rocketmq:5.5.0`、`eclipse-temurin:25-jre` 和 `nginx:1.29-alpine` 镜像，脚本不会拉取或构建镜像。

```bash
# 仅准备当前工作区的构建产物。确认 java -version 为 25
java -version
(cd backend && ./mvnw -DskipTests package)
(cd mock-services && ./mvnw -DskipTests package)
(cd mall-h5 && pnpm install --frozen-lockfile && pnpm build)

# 首跑创建新实例，自动下两单、模拟支付、核销和发货
SPRING_PROFILES_ACTIVE=dev ./scripts/seed-demo.sh --init

# 同一工作区无参数复跑，核对各店数据并重新打印入口
SPRING_PROFILES_ACTIVE=dev ./scripts/seed-demo.sh
```

脚本不读取 `deploy/.env`，自动生成本次测试凭据。`target/seed-demo/` 下的 Compose 配置和状态包含本地测试密钥与登录会话，仅当前用户可读，勿分享、提交或复制到其他工作区。不要让其他人使用这套实例。缺少 `dev`、传入目标 URL、缺少本次初始化状态、容器身份或隔离配置不符都会拒绝写入。已有目录时 `--init` 会退出。

本批需要新建隔离项目。第一批实例缺少内部支付回调配置，脚本会拒绝运行。需要保留旧数据时请另用独立工作区。移除 `WECHATPAY_BASE_URL`、`WECHATPAY_NOTIFY_URL`、`WECHATPAY_MOCK_PUBLIC_URL`、`KUAIDI100_URL` 和 `LOGISTICS_CALLBACK_URL` 等覆盖变量。收银台只在内部网络可用，脚本通过 H5 容器内的 `wget` 访问固定模拟地址，使用模拟服务的签名回调。宿主机浏览器不能直接打开该收银台，无需填写真实支付信息。

### 切店和订单验收

1. 用 ego-lite 打开脚本输出的 `http://127.0.0.1:<端口>/s/<shopCode>`，在首页顶部选择门店。依次进入三家店，点「橘子云朵生日蛋糕」和「已选规格」，核对 6 寸 / 8 寸 × 原味奶油 / 海盐奶油、蜡烛、生日牌和提前 4 小时预订提示。返回首页再切店。
2. 对照下表核对起价、规格库存和脚本输出。每店各有 12 款、21 个独立 SKU、21 笔初始入库流水。每日一条通用自提规则，从 10:00 到 20:00，每小时一段。脚本通过 C 端 API 检查次日 10 个不重复时段。

| 门店 | 橘子云朵起价 | 每个 SKU 初始库存 | 全店初始 → 履约后库存 | 每段自提容量 |
|---|---:|---:|---:|---:|
| 静安寺烘焙坊 | ¥168 | 8 | 168 → 167 | 10 |
| 新天地手作店 | ¥169 | 12 | 252 → 251 | 20 |
| 徐家汇店 | ¥170 | 16 | 336 → 336 | 30 |

3. 测试顾客 `13900002102` 已有一个默认上海地址。可从店铺 `/login` 获取验证码，在打印的本地短信页查看。刚初始化后需等同号 60 秒发送间隔。老板测试号为 `13900002101`。
4. 登录后进入店铺 `/orders`。静安寺的橘子云朵生日蛋糕 1 件，¥168，预约次日首段，模拟付款后由店主提前核销。新天地的黄油海盐卷 1 件，¥13 加运费 ¥10，付款后由店主发出 1 个模拟顺丰包裹。两单均通过 C 端商品详情、立即购买试算、下单和 H5 支付接口生成。核对两笔实付和收货、发货状态，物流后续可能自动推进。
5. 无参数复跑应显示 `业务写请求 0`，下发任务仍为 1，三店流水依次为 22、22、21 笔，各有 10 个次日时段。脚本等待进行中的同步，按总部商品和门店只下发缺失组合。根据门店 SKU 的既有流水和库存跳过已入库项，首次入库使用稳定的业务单号和幂等键。请勿在此实例混入其他业务数据。

若生成数据时中断，保留 `state.json` 并无参数复跑。脚本在下单前保存试算金额和配送参数，按履约方式查询商户订单，再从顾客端核对门店、备注、规格和金额。支付前保存模拟支付单，复跑先查支付状态和收银台，已支付的订单直接检查履约。下单、发起支付、核销和发货各用固定幂等键。同步、支付回调或核销码生成超时可检查本地服务后复跑。若订单已取消、支付关闭或数据冲突，脚本会停止，保留现场供检查。

跨日复跑时，脚本从顾客订单详情读取创建时间，按上海时区从创建日开始查询核销记录，不设结束日。即使提前核销且成功响应丢失，也能找到原订单的唯一核销记录。可在核销次日无参数复跑，核对 `业务写请求 0`、两单各履约一次及上表库存。

### 范围与清理

演示包含套餐、连锁入驻与审核、独立库存、三店门店价、首页五类商品（生日蛋糕、慕斯、千层、切块、面包）、面包配送满 99 元包邮模板、满 60 减 6 券和满 200 减 20 活动。独立库存不建总部仓。公开接口的蜡烛和生日牌为不加价选项。演示未连接对象存储，商品使用页面默认占位图。

确认不再需要这套演示数据后，可在原工作区清理。将 `project` 设为初始化输出的完整项目名，核对 `ps` 中的容器名称，再执行最后一行。该操作会永久删除本次演示卷。若初始化在服务启动期间失败且未生成 `state.json`，也可按此方法清理后重新初始化。

```bash
project=$(python3 -c 'import json; print(json.load(open("target/seed-demo/compose.json"))["name"])')
docker compose --env-file /dev/null -p "$project" -f target/seed-demo/compose.json ps -a
docker compose --env-file /dev/null -p "$project" -f target/seed-demo/compose.json down -v && rm -r target/seed-demo
```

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

GitHub Actions（`.github/workflows/ci.yml`）对 PR 和推送到 `main` 的提交按变更路径选择检查，手动触发时运行所有检查。三种触发方式都只跑以下 Maven 轻测，完整的 `./mvnw verify` 在提 PR 前由开发者在本地执行。

- 后端运行 `./mvnw -B -ntp test -DexcludedGroups=integration`，覆盖单元测试和 ArchUnit。
- 模拟服务运行 `./mvnw -B -ntp test -Dtest='!*ApplicationTest'`，排除使用 Testcontainers 的应用集成测试。

为兼容分支保护，两个检查名称仍显示 `mvn verify`。
