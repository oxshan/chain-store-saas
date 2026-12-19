# V1 第一期联调与验收总报告

> 关联 Issue：`#38`（V1 第一期联调与验收）  
> 验收日期：`2026-12-19`  
> 主干基线：`origin/main` `8d038f6`（覆盖 F1–F21 全部 V1 第一期功能，含验收合入 PR `#156`、`#157`、`#158`）  
> 明细报告：  
> - 后端验收明细报告（场景 5 / 6 / 8 / 9）：[`v1-acceptance-backend.md`](./v1-acceptance-backend.md)  
> - 全栈网页验收明细报告（场景 1 / 2 / 3 / 4 / 7）：[`v1-acceptance-web.md`](./v1-acceptance-web.md)

---

## 一、验收背景、范围与总结论

### 1.1 验收背景与范围

围绕 GitHub Issue `#38` 定义的 V1 第一期 9 个核心业务联调场景，在所有 F1–F21 功能合入主干后，分两条互补路径完成全链路端到端验证：

1. **真实全栈网页双端走查（场景 1 / 2 / 3 / 4 / 7）**：在独立隔离的 Docker Compose 真实全栈环境（`backend` + 4 个 `mock-services` + `admin-web` + `mall-h5` + MySQL 8.4 + Redis 7.4 + RocketMQ 5.5.0）中，严格遵守仓库约束，全程使用 `ego-browser`（`ego-lite`）在桌面端（`1440×900`）与移动端（`390×844`）真实交互操作并实时采集控制台错误，留存 24 张脱敏截图（详见 [`v1-acceptance-web.md`](./v1-acceptance-web.md)，PR `#158`）。
2. **真实 HTTP + 中间件容器后端自动化验收（场景 5 / 6 / 8 / 9）**：基于 Testcontainers 启动真实 `mysql:8.4`、`redis:7.4-alpine` 与 `RocketMQ 5.5.0`，通过随机端口真实 HTTP（`java.net.http.HttpClient`）和多线程并发压测，对优惠叠加计价与售后分摊守恒、超时取消全量资源回退、跨商户/门店权限隔离、停用与套餐到期拦截、高并发库存/时段争抢与支付/退款回调幂等完成逐项断言（详见 [`v1-acceptance-backend.md`](./v1-acceptance-backend.md)，PR `#156` / `#157`）。

### 1.2 总结论

- **场景通过率**：**9 / 9 全部通过**（场景 1–9 无遗留阻塞项；全部网页走查场景均保持 `0 console.error` / `0 未捕获异常`）。
- **缺陷闭环情况**：联调期间共暴露 **6 项业务缺陷**（后端 3 项、前端 3 项），已分别通过 PR `#156`、`#157`、`#158` 完成最小化修复、补充自动化测试并复验通过，**闭环率 100%**。
- **门禁基线状态**：后端全量 `./mvnw verify` **1639/1639**（0 failures，0 errors，3 skipped）、`ModuleBoundaryTest` **13/13**、`admin-web` **22 files / 178 tests**、`mall-h5` **32 files / 238 tests**、以及 `docker compose config` 全部通过。
- **阶段放行结论**：**V1 第一期联调验收通过，具备进入下一阶段条件**。
- **后续事项**：保留 2 项非阻塞体验观察供后续迭代优化；**CI 自动化端到端方案**（替代已作废的 Playwright 建议）待主人审阅第六节方案并拍板，拍板后由架构师关闭 Issue `#38`。

---

## 二、场景 1–9 验收总览

### 2.1 总览表

| 场景 | 验收范围 | 验证方式 | 最终结论 | 关键证据（测试类/方法或截图） | 发现与闭环情况 |
|---|---|---|---|---|---|
| **场景 1**：商户入驻 → 审核 → 开店引导 → C 端可访问 | C 端提交入驻 → 平台创建套餐并审核（分配 `shopCode` 与微信子商户号）→ 首次短信登录设密 → F18 开店引导 5 步 → 未开店拦截占位页 → 02 概况首页与商品下发 → C 端访问 | 真实全栈 `ego-browser` 双端走查 | **通过** | [s1-01](../screenshots/v1-acceptance/s1-01-h5-apply-submitted.png)、[s1-02](../screenshots/v1-acceptance/s1-02-platform-approve.png)、[s1-03](../screenshots/v1-acceptance/s1-03-merchant-setup-wizard.png)、[s1-04](../screenshots/v1-acceptance/s1-04-merchant-dashboard-home.png)、[s1-05](../screenshots/v1-acceptance/s1-05-h5-shop-home.png) | 全链路畅通，`0 console.error`；记录 2 项非阻塞体验观察（见第 6.1 节） |
| **场景 2**：独立库存快递全链路 | `PER_STORE` 选门店加购 → 快递下单支付 → 门店独立库存扣减 → 分包发货（2 包裹）→ `mock-logistics` 实时订阅与 4 节点推进 → 签收缩短倒计时与确认收货 | 真实全栈 `ego-browser` 双端走查 | **通过** | [s2-01](../screenshots/v1-acceptance/s2-01-h5-order-paid.png)、[s2-02](../screenshots/v1-acceptance/s2-02-admin-split-shipment.png)、[s2-03](../screenshots/v1-acceptance/s2-03-admin-logistics-timeline.png)、[s2-04](../screenshots/v1-acceptance/s2-04-h5-logistics-timeline.png)、[s2-05](../screenshots/v1-acceptance/s2-05-h5-order-received.png) | 修复 `WEB-03` 操作日志枚举未翻译（PR `#158`），复验通过，`0 console.error` |
| **场景 3**：自提全链路 | `PICKUP` 选门店与预约时段 → 免运费下单支付 → MQ 自动生成 12 位核销码 → 店员手机 H5 核销 → 概况首页待自提实时回落 → C 端已核销状态 | 真实全栈 `ego-browser` 双端走查 | **通过** | [s3-01](../screenshots/v1-acceptance/s3-01-h5-pickup-code.png)、[s3-02](../screenshots/v1-acceptance/s3-02-staff-pickup-verify.png)、[s3-03](../screenshots/v1-acceptance/s3-03-dashboard-pickup-dropped.png)、[s3-04](../screenshots/v1-acceptance/s3-04-h5-pickup-verified.png) | 修复 `WEB-01` 自提码 `USED` 状态兼容（PR `#158`），复验通过，`0 console.error` |
| **场景 4**：共享库存商户的快递与自提 | `SHARED` 永久锁定 → 自动建默认总部仓并隐藏下发菜单 → 免单店库存初始化 → 快递发货扣减总仓 → PC 后台工作台自提核销扣减总仓 | 真实全栈 `ego-browser` 双端走查 | **通过** | [s4-01](../screenshots/v1-acceptance/s4-01-shared-inventory-and-express.png)、[s4-02](../screenshots/v1-acceptance/s4-02-shared-pickup-verified.png) | 修复 `WEB-02` `ShipmentDialog` 首次打开空白（PR `#158`），复验通过，`0 console.error` |
| **场景 5**：优惠叠加计价与金额一致性 | 非整除单价多行加购 → 叠加满减 + 券 + 积分 + 运费预览/下单/支付 → 落库与双端详情一致 → 单行/多行/整单/分次尾差售后退款试算守恒 | 真实 HTTP + Testcontainers（MySQL 8.4 + Redis 7.4） | **通过** | [`V1AcceptanceBackendIntegrationTest`](../../backend/app/src/test/java/com/chainstore/qa/V1AcceptanceBackendIntegrationTest.java)`#scenario5_stackedDiscountsAndAfterSalePreviewAmountConsistency` | 全链路金额与分摊分毫不差，零舍入误差 |
| **场景 6**：超时未支付取消与全量资源回退 | 待支付自提单同时占用库存/券/积分/容量 1 自提时段 → 未到期保护 → 到期触发 `OrderTimerScanService` 关单 → 4 类资源与流水回退 → 幂等校验 → 同券同时段二次下单闭环 | 真实 HTTP + Testcontainers（MySQL 8.4 + Redis 7.4） | **通过** | [`V1AcceptanceBackendIntegrationTest`](../../backend/app/src/test/java/com/chainstore/qa/V1AcceptanceBackendIntegrationTest.java)`#scenario6_unpaidTimeoutCancelReleasesAllResourcesAndAllowsReuse` | 4 类资源与流水精确回退，同券与同时段二次复用闭环通过 |
| **场景 7**：未发货退款、已发货退货退款、部分退款分摊 | 7A 未发货仅退款自动免审极速退款至 `REFUNDED`；7B 已发货多行多件含积分抵扣部分退货退款试算 → 审核同意 → 寄回运单与物流订阅 → 确认收货并退款 → 双端 `REFUNDED` | 真实全栈 `ego-browser` 双端走查（含真实 RocketMQ 5.5.0 与模拟微信退款回调） | **通过** | [s7-01](../screenshots/v1-acceptance/s7-01-h5-refund-only-apply.png)、[s7-02](../screenshots/v1-acceptance/s7-02-h5-refund-only-done.png)、[s7-03](../screenshots/v1-acceptance/s7-03-h5-partial-return-apply.png)、[s7-04](../screenshots/v1-acceptance/s7-04-admin-approve-return.png)、[s7-05](../screenshots/v1-acceptance/s7-05-h5-return-shipment.png)、[s7-06](../screenshots/v1-acceptance/s7-06-admin-confirm-receipt-refund.png)、[s7-07](../screenshots/v1-acceptance/s7-07-admin-refunded.png)、[s7-08](../screenshots/v1-acceptance/s7-08-h5-refunded.png) | 联调定位后端 `OrderPaidPointsService` 缺 MQ 消费者导致退款回调 500；PR `#157` 补齐 `OrderPaidPointsConsumer` 后双端重跑 7A / 7B 均流转 `REFUNDED`，`0 console.error` |
| **场景 8**：商户隔离、店长权限边界、停用/到期商户 | 8a 商户后台 6 模块与 C 端跨商户隔离（返回空或不存在）；8b `STORE_MANAGER` 门店范围隔离与 403/401 边界；8c 停用（`SUSPENDED`）/恢复与套餐到期/续期拦截（`111001`）与恢复 | 真实 HTTP + Testcontainers（MySQL 8.4 + Redis 7.4） | **通过** | [`V1AcceptanceBackendIntegrationTest`](../../backend/app/src/test/java/com/chainstore/qa/V1AcceptanceBackendIntegrationTest.java)`#scenario8a_*` / `#scenario8b_*` / `#scenario8c_*` | 跨商户与门店隔离、权限边界及生命周期拦截恢复全部符合规范 |
| **场景 9**：高并发库存/时段争抢与回调幂等 | 9a 6 线程抢最后 1 件库存；9b 6 线程抢最后 1 个自提时段；9c 6 线程并发 + 重放支付回调、并发消费 `order-paid`、6 线程并发 + 重放退款回调全套结算幂等 | 真实 HTTP + Testcontainers（MySQL 8.4 + Redis 7.4 + RocketMQ 5.5.0） | **通过** | [`V1AcceptanceBackendIntegrationTest`](../../backend/app/src/test/java/com/chainstore/qa/V1AcceptanceBackendIntegrationTest.java)`#scenario9a_*` / `#scenario9b_*` / `#scenario9c_*`、[`RocketMqEndToEndTest`](../../backend/app/src/test/java/com/chainstore/app/mq/RocketMqEndToEndTest.java) | 修复 2 处真实 MySQL `REPEATABLE READ` 并发幂等 Bug（PR `#156`）并补齐 `order-paid-points` 真实 RocketMQ 端到端验证（PR `#157`）后全部通过 |

### 2.2 分场景核心核对要点

1. **场景 1（商户入驻与开店）**：商户 A「星辰烘焙连锁」（`shopCode = 39kp4qw2`）完成 C 端入驻、平台建套餐审核、短信登录改密与 F18 开店 5 步；未完成引导前 C 端准确跳转 `/preparing` 占位页；总部建品经 RocketMQ `product-sync` 异步同步至门店后，C 端正常展示门店与商品。详情见 [`v1-acceptance-web.md` 第三节（场景 1）](./v1-acceptance-web.md#场景-1商户入驻--平台审核--开店引导--c-端可访问)。
2. **场景 2（独立库存快递）**：订单 `202612190832150001`（实付 ¥210）准确扣减「静安寺旗舰店」独立库存（`50 → 49`、`50 → 48`），完成 2 包裹分包发货（顺丰 + 中通），经 RocketMQ `shipment-created` 自动订阅 `mock-logistics` 并推送 4 节点轨迹至本人签收，触发 `shipment-signed` 缩短确认收货倒计时并由顾客确认收货。详情见 [`v1-acceptance-web.md` 第三节（场景 2）](./v1-acceptance-web.md#场景-2独立库存per_store快递全链路)。
3. **场景 3（自提核销）**：订单 `202612190839150001`（¥128，免运费）支付后由 `order-paid-pickup` 自动生成 12 位核销码，概况首页「待自提」实时 `0 → 1`；店员手机 H5 核销后待自提实时回落 `1 → 0`，C 端正常呈现绿色「已核销」印章与核销时间。详情见 [`v1-acceptance-web.md` 第三节（场景 3）](./v1-acceptance-web.md#场景-3自提pickup全链路)。
4. **场景 4（共享库存）**：商户 B「云仓优品连锁」（`shopCode = ah86qhn6`）锁定 `SHARED` 后自动生成唯一默认「总部仓」并隐藏下发菜单，商品无需单店初始化库存；快递发货扣减总仓 `20 → 18`、PC 后台工作台自提核销再扣减 `18 → 17`，流水精确一致。详情见 [`v1-acceptance-web.md` 第三节（场景 4）](./v1-acceptance-web.md#场景-4共享库存shared商户的快递与自提)。
5. **场景 5（优惠叠加计价）**：两款非整除单价 SKU（`103×3 + 197×2 = 703` 分）叠加满减 `15` 分、券 `25` 分、积分 `37` 分、运费 `240` 分，校验 `703 - 40 - 37 + 240 === 866` 与明细行守恒，并验证单行/多行/整单及分次部分退款尾差补齐精确等于实付与用分。详情见 [`v1-acceptance-backend.md` 第二节（场景 5）](./v1-acceptance-backend.md#场景-5优惠叠加计价满减--券--积分--运费与金额一致性)。
6. **场景 6（超时取消回退）**：待支付自提单占用库存 2 件、优惠券、30 积分及容量 1 自提时段；触发 `OrderTimerScanService#scanUnpaidTimeoutOrders()` 后三级订单均变为 `CANCELED (TIMEOUT)`，4 类资源及对应台账流水精确回退，重跑关单幂等，且同券同时段二次下单支付闭环通过。详情见 [`v1-acceptance-backend.md` 第二节（场景 6）](./v1-acceptance-backend.md#场景-6超时未支付取消库存--券--积分--自提时段全量回退)。
7. **场景 7（售后与部分退款分摊）**：7A 未发货仅退款（实付 ¥82.00 含运费 ¥10.00）免审自动退款，2 秒内回调流转 `REFUNDED`；7B 已发货多行含 838 积分抵扣订单申请退单行 1 件（实付 `6899` 分/2 件、分摊 `301` 积分），精准分摊现金退款 `¥34.49`（不含运费）与退分 `150`，走通商户同意、顾客寄回与物流订阅、商户确认收货并退款，双端均流转 `REFUNDED`。详情见 [`v1-acceptance-web.md` 第三节（场景 7）](./v1-acceptance-web.md#场景-7售后与退款全链路闭环含部分退款分摊)。
8. **场景 8（隔离与权限边界）**：验证跨商户访问（含伪造 `merchantId` / `locationId` 参数）仅返回空或不存在错误码（`163001`/`133001`/`143001`）；验证店长跨门店隔离与越权写操作 403、平台接口 401；验证停用（`SUSPENDED`）与套餐到期拦截 C 端返回 `111001` 及恢复/续期后立即放行。详情见 [`v1-acceptance-backend.md` 第二节（场景 8）](./v1-acceptance-backend.md#场景-8商户隔离店长权限边界停用--到期商户)。
9. **场景 9（并发与回调幂等）**：6 线程争抢最后 1 件库存与最后 1 个自提时段均精确产生 1 名胜者与 5 名失败者、无负库存与超约；6 线程并发 + 重放支付回调、并发消费 `order-paid`、6 线程并发 + 重放退款回调全部返回 HTTP `200 SUCCESS`，支付入账、赠分/扣分、库存扣减/回补、核销码生成/作废、返券与短信通知均严格单次生效。详情见 [`v1-acceptance-backend.md` 第二节（场景 9）](./v1-acceptance-backend.md#场景-9并发抢最后库存抢最后自提时段支付退款重复回调)。

---

## 三、已发现并闭环的全部联调缺陷汇总（共 6 项）

联调期间累计发现并闭环 **6 项业务缺陷**（后端 3 项 + 前端 3 项），全部以最小化改动修复并补齐对应单测/集成测试与回归验证。

### 3.1 后端缺陷（3 项）

| 序号 | 缺陷名称 | 对应 PR / Commit | 根因分析 | 修复方案 | 回归验证结果 |
|---|---|---|---|---|---|
| **BE-01** | 并发支付回调返回 HTTP 500 | PR `#156` (`061f04e`) | [`PaymentSettlementServiceImpl`](../../backend/module-payment/src/main/java/com/chainstore/payment/service/impl/PaymentSettlementServiceImpl.java)`#settleInTransaction` 在 MySQL 默认 `REPEATABLE READ` 事务内执行；`markSuccessCas == 0` 后调用普通快照读 `selectById`，仍读到事务初始快照中的 `CREATED`，误抛 `IllegalStateException` 导致回调入口返回 HTTP 500 `FAIL` | 将 CAS 未命中后的重查替换为既有当前读 `payments.lockByPayNo(payment.getPayNo())`（`SELECT ... FOR UPDATE` 且 `flushCache="true"`），正确识别已提交 `SUCCESS` 并幂等返回 `DUPLICATE_IGNORED`（HTTP 200） | 新增单测 [`PaymentSettlementServiceImplTest`](../../backend/module-payment/src/test/java/com/chainstore/payment/service/impl/PaymentSettlementServiceImplTest.java)（2/2 通过）；`scenario9c` 6 并发 + 1 重放支付回调全部返回 HTTP `200 SUCCESS` |
| **BE-02** | 并发核销码创建失败 | PR `#156` (`061f04e`) | [`PickupCodeApiImpl`](../../backend/module-fulfillment/src/main/java/com/chainstore/fulfillment/service/impl/PickupCodeApiImpl.java)`#createForOrder` 在 `REPEATABLE READ` 事务中并发创建核销码时，触发唯一索引 `DuplicateKeyException` 后仍调用非锁定快照读 `selectByShopOrderId`，受事务快照与 MyBatis 一级缓存影响持续读到 `null`，耗尽 10 次重试抛异常 | 在 `PickupCodeMapper` 与 XML 新增当前读 `selectByShopOrderIdForUpdate`（`SELECT ... FOR UPDATE` + `flushCache="true"`），在 `DuplicateKeyException` 分支中调用当前读精准复用已创建记录 | 更新单测 [`PickupCodeApiImplTest`](../../backend/module-fulfillment/src/test/java/com/chainstore/fulfillment/service/impl/PickupCodeApiImplTest.java) 通过；`scenario9c` 6 并发消费 `order-paid` 全部成功且仅生成 1 条核销码 |
| **BE-03** | `OrderPaidPointsConsumer` 生产 MQ 消费接线缺失（导致正实付退款回调 HTTP 500） | PR `#157` (`33929ba`) | `OrderPaidPointsServiceImpl#handleOrderPaid` 在生产代码无 RocketMQ 消费者调用（`order-paid` 仅被履约消费组 `order-paid-pickup` 消费），导致正实付订单支付后未写入 `EARN` 赠分流水；全栈场景 7 退款回调执行 `RefundEarnedPointsServiceImpl#revoke` 时因缺少原赠分流水恒抛 `163003 (ORDER_STATUS_CONFLICT)` 返回 HTTP 500 | 按架构师决策新增独立消费组 `order-paid-points` 的 [`OrderPaidPointsConsumer`](../../backend/module-order/src/main/java/com/chainstore/order/mq/OrderPaidPointsConsumer.java)（不可解析载荷与确定性 `BizException` 返回 `SUCCESS` 防毒消息死循环，瞬态异常返回 `FAILURE` 重试），并在 [`deploy/docker-compose.yml`](../../deploy/docker-compose.yml) `rocketmq-init` 登记消费组 | 新增单测 [`OrderPaidPointsConsumerTest`](../../backend/module-order/src/test/java/com/chainstore/order/mq/OrderPaidPointsConsumerTest.java)（4/4 通过）；[`RocketMqEndToEndTest`](../../backend/app/src/test/java/com/chainstore/app/mq/RocketMqEndToEndTest.java)（4/4 通过，真实 RocketMQ 验证 `markPaid → Outbox → Consumer → EARN → revoke`）；PR `#158` 全栈重跑场景 7A / 7B 双端 2 秒内流转 `REFUNDED` |

> **测试基建注记（非业务缺陷）**：PR `#156` 同步为 [`IntegrationTest`](../../backend/app/src/test/java/com/chainstore/app/support/IntegrationTest.java) 的 Testcontainers MySQL 容器追加 `--max-connections=500`，解决全量 `./mvnw verify` 时 `app` 模块多 Spring TestContext 共享单实例触发默认 151 连接上限的问题（仅限测试代码，不影响生产配置）。

### 3.2 前端缺陷（3 项）

| 序号 | 缺陷名称 | 对应 PR / Commit | 所属端 | 根因分析 | 修复方案 | 回归验证结果 |
|---|---|---|---|---|---|---|
| **WEB-01** | 自提码 `USED` 状态兼容 | PR `#158` (`8d038f6`) | `mall-h5` | 后端 `PickupCodeStatus` 枚举为 `UNUSED / USED / VOID`，而 [`OrderDetailPage.vue`](../../mall-h5/src/views/order/OrderDetailPage.vue) 与 [`AfterSaleApply.vue`](../../mall-h5/src/views/afterSale/AfterSaleApply.vue) 硬编码比对 `status === 'VERIFIED'`，导致核销后 C 端仍显示「待核销」 | 兼容判断 `status === 'USED' \|\| status === 'VERIFIED'`，同步更新单测覆盖 `USED` 状态 | [`OrderDetailPage.test.ts`](../../mall-h5/src/views/order/OrderDetailPage.test.ts) 与 [`AfterSaleApply.test.ts`](../../mall-h5/src/views/afterSale/AfterSaleApply.test.ts) 全绿；`ego-browser` 复验 [s3-04](../screenshots/v1-acceptance/s3-04-h5-pickup-verified.png) 正常展示绿色「已核销」印章与核销时间 |
| **WEB-02** | `ShipmentDialog` 首次打开空白 | PR `#158` (`8d038f6`) | `admin-web` | 订单列表按 `v-if="shippingOrder"` 条件挂载 `<ShipmentDialog>` 时 `modelValue` 初始即为 `true`，[`ShipmentDialog.vue`](../../admin-web/src/views/order/ShipmentDialog.vue) 中 `watch(() => props.modelValue, ...)` 缺少 `{ immediate: true }`，首次挂载未触发 `resetForm()` 导致弹窗显示待发 0 件且禁用提交 | 为对应 `watch` 补充 `{ immediate: true }` | 新增 [`ShipmentDialog.test.ts`](../../admin-web/src/views/order/ShipmentDialog.test.ts) 通过；在场景 7B 订单列表首次点击「发货」完成 `ego-browser` 实测发货验证 |
| **WEB-03** | 操作日志中文文案补齐 | PR `#158` (`8d038f6`) | `admin-web` | [`admin-web/src/views/order/order.ts`](../../admin-web/src/views/order/order.ts) 的 `OPERATE_TYPE_LABEL` 未映射定时流转与售后相关系统操作类型，页面直接暴露原始枚举名 `SIGNED_SHORTEN_CONFIRM` | 补全 `SIGNED_SHORTEN_CONFIRM`、`AUTO_CONFIRM_RECEIVE`、`AUTO_COMPLETE`、`PICKUP_OVERDUE`、`AFTER_SALE_APPLY`、`REFUND_SUCCESS`、`CLOSE` 中文文案 | 更新 [`order.test.ts`](../../admin-web/src/views/order/order.test.ts) 断言通过；`ego-browser` 复验页面正常展示「签收缩短确认收货」 |

---

## 四、24 张脱敏截图索引

全部 24 张全链路关键截图存放于 `docs/screenshots/v1-acceptance/`，均已做脱敏处理（不含真实手机号、密码、Token 或个人隐私信息），按场景分组索引如下：

### 4.1 场景 1：商户入驻 → 审核 → 开店引导 → C 端可访问（5 张）

| 序号 | 端别 | 截图文件 | 页面与核验说明 |
|---:|---|---|---|
| 1 | C 端 H5 | [s1-01-h5-apply-submitted.png](../screenshots/v1-acceptance/s1-01-h5-apply-submitted.png) | C 端提交品牌入驻申请成功，自动跳转进度提示页 |
| 2 | 平台后台 | [s1-02-platform-approve.png](../screenshots/v1-acceptance/s1-02-platform-approve.png) | 平台后台审核通过申请并查看商户详情（生成 `shopCode`、分配模拟子商户号与审计日志） |
| 3 | 商户后台 | [s1-03-merchant-setup-wizard.png](../screenshots/v1-acceptance/s1-03-merchant-setup-wizard.png) | 商户首次登录改密后自动进入 F18 开店初始化 5 步向导 |
| 4 | 商户后台 | [s1-04-merchant-dashboard-home.png](../screenshots/v1-acceptance/s1-04-merchant-dashboard-home.png) | 完成开店引导后进入 02 概况首页，展示今日待处理与经营概况卡片 |
| 5 | C 端 H5 | [s1-05-h5-shop-home.png](../screenshots/v1-acceptance/s1-05-h5-shop-home.png) | 总部商品下发并初始化门店库存后，C 端店铺首页 `/s/39kp4qw2` 正常展示在售商品 |

### 4.2 场景 2：独立库存（`PER_STORE`）快递全链路（5 张）

| 序号 | 端别 | 截图文件 | 页面与核验说明 |
|---:|---|---|---|
| 6 | C 端 H5 | [s2-01-h5-order-paid.png](../screenshots/v1-acceptance/s2-01-h5-order-paid.png) | 顾客模拟微信支付成功回调后返回 `/pay-result` 展示实付金额 ¥210.00 |
| 7 | 商户后台 | [s2-02-admin-split-shipment.png](../screenshots/v1-acceptance/s2-02-admin-split-shipment.png) | 商户后台订单详情完成 2 个包裹分包发货（顺丰 + 中通）并展示完整包裹明细 |
| 8 | 商户后台 | [s2-03-admin-logistics-timeline.png](../screenshots/v1-acceptance/s2-03-admin-logistics-timeline.png) | 商户后台实时呈现 4 节点物流轨迹时间线与「本人签收」状态 |
| 9 | C 端 H5 | [s2-04-h5-logistics-timeline.png](../screenshots/v1-acceptance/s2-04-h5-logistics-timeline.png) | C 端 H5 订单详情实时呈现双包裹 4 节点物流轨迹与签收状态 |
| 10 | C 端 H5 | [s2-05-h5-order-received.png](../screenshots/v1-acceptance/s2-05-h5-order-received.png) | 顾客点击确认收货后订单流转为「已收货（`RECEIVED`）」完成状态 |

### 4.3 场景 3：自提（`PICKUP`）全链路（4 张）

| 序号 | 端别 | 截图文件 | 页面与核验说明 |
|---:|---|---|---|
| 11 | C 端 H5 | [s3-01-h5-pickup-code.png](../screenshots/v1-acceptance/s3-01-h5-pickup-code.png) | 自提订单支付后由 MQ 自动生成 12 位核销码并在 C 端订单详情展示核销码与二维码 |
| 12 | 店员 H5 | [s3-02-staff-pickup-verify.png](../screenshots/v1-acceptance/s3-02-staff-pickup-verify.png) | 店员手机核销端查码并确认核销成功结果页 |
| 13 | 商户后台 | [s3-03-dashboard-pickup-dropped.png](../screenshots/v1-acceptance/s3-03-dashboard-pickup-dropped.png) | 核销完成后刷新 02 概况首页，「待自提」计数实时由 `1 → 0` |
| 14 | C 端 H5 | [s3-04-h5-pickup-verified.png](../screenshots/v1-acceptance/s3-04-h5-pickup-verified.png) | 修复 `WEB-01` 后 C 端自提订单详情正确展示绿色「已核销」印章与核销时间 |

### 4.4 场景 4：共享库存（`SHARED`）商户的快递与自提（2 张）

| 序号 | 端别 | 截图文件 | 页面与核验说明 |
|---:|---|---|---|
| 15 | 商户后台 | [s4-01-shared-inventory-and-express.png](../screenshots/v1-acceptance/s4-01-shared-inventory-and-express.png) | 共享库存商户免单店初始化库存，快递下单发货后总部仓可售库存准确扣减（`20 → 18`）与流水记录 |
| 16 | 商户后台 | [s4-02-shared-pickup-verified.png](../screenshots/v1-acceptance/s4-02-shared-pickup-verified.png) | PC 商户后台「自提核销工作台」完成共享库存自提单核销并扣减总部仓库存（`18 → 17`） |

### 4.5 场景 7：售后与退款全链路闭环（8 张）

| 序号 | 端别 | 截图文件 | 页面与核验说明 |
|---:|---|---|---|
| 17 | C 端 H5 | [s7-01-h5-refund-only-apply.png](../screenshots/v1-acceptance/s7-01-h5-refund-only-apply.png) | 7A 未发货仅退款 09a 页面实时试算（含商品 ¥72.00 + 可退运费 ¥10.00 = ¥82.00） |
| 18 | C 端 H5 | [s7-02-h5-refund-only-done.png](../screenshots/v1-acceptance/s7-02-h5-refund-only-done.png) | 7A 提交后免审自动发起退款并在退款回调后 2 秒内流转为「已退款（`REFUNDED`）」 |
| 19 | C 端 H5 | [s7-03-h5-partial-return-apply.png](../screenshots/v1-acceptance/s7-03-h5-partial-return-apply.png) | 7B 已发货多行含积分抵扣订单申请部分退货退款（1 件），精准试算现金 `¥34.49` + 退分 `150` |
| 20 | 商户后台 | [s7-04-admin-approve-return.png](../screenshots/v1-acceptance/s7-04-admin-approve-return.png) | 7B 商户后台审核同意退货并填写退货地址，状态流转为「待顾客寄回」 |
| 21 | C 端 H5 | [s7-05-h5-return-shipment.png](../screenshots/v1-acceptance/s7-05-h5-return-shipment.png) | 7B C 端售后详情登记寄回顺丰运单并自动订阅退货物流轨迹（展示「揽收」节点） |
| 22 | 商户后台 | [s7-06-admin-confirm-receipt-refund.png](../screenshots/v1-acceptance/s7-06-admin-confirm-receipt-refund.png) | 7B 商户后台「确认收货并退款」核对弹窗（核对单号、退款额、退还积分与寄回运单） |
| 23 | 商户后台 | [s7-07-admin-refunded.png](../screenshots/v1-acceptance/s7-07-admin-refunded.png) | 7B 退款回调完成后商户后台售后列表与详情同步流转为「已退款（`REFUNDED`）」 |
| 24 | C 端 H5 | [s7-08-h5-refunded.png](../screenshots/v1-acceptance/s7-08-h5-refunded.png) | 7B C 端售后详情流转为「已退款（`REFUNDED`）」且 4 步进度条全部完成闭环 |

---

## 五、本地全量测试门禁基线数据

以下数据汇总自最新主干 `origin/main`（含 PR `#156` / `#157` / `#158`）的本地全量实测与主干 CI 验证记录：

### 5.1 门禁总览

| 检查项 | 执行命令 / 环境 | 实测结果 | 备注 |
|---|---|---|---|
| **后端全量验收** | `cd backend && ./mvnw verify`（OpenJDK `25.0.2`、Maven `3.9.9`、Testcontainers MySQL 8.4 + Redis 7.4 + RocketMQ 5.5.0） | **`BUILD SUCCESS`：1639 tests, 0 failures, 0 errors, 3 skipped** | 14/14 模块全绿；3 项 skipped 为既有依赖外部 `mock-wechatpay` 的 opt-in E2E |
| **架构与模块边界守护** | [`ModuleBoundaryTest`](../../backend/app/src/test/java/com/chainstore/app/arch/ModuleBoundaryTest.java)（ArchUnit） | **13 / 13 通过** | 校验跨模块 `api` 边界、表前缀归属、Mapper XML 规范、禁止 Service 拼 Wrapper |
| **后端新增核心验收套件** | `V1AcceptanceBackendIntegrationTest` / `RocketMqEndToEndTest` / `OrderPaidPointsConsumerTest` / `OrderPaidPointsIntegrationTest` | **8/8** · **4/4** · **4/4** · **7/7** 全部通过 | 覆盖场景 5 / 6 / 8 / 9 与真实 RocketMQ `order-paid` 双消费组闭环 |
| **管理后台 `admin-web`** | `pnpm lint && pnpm test && pnpm build`（Node 22+） | **0 warning · 22 files / 178 tests passed · build 通过** | 含新增 `ShipmentDialog.test.ts` 与 `order.test.ts` 回归用例 |
| **移动端 `mall-h5`** | `pnpm lint && pnpm test && pnpm build`（Node 22+） | **0 warning · 32 files / 238 tests passed · build 通过** | 明细报告记录 `32 files passed`（`0 unhandled error`），主干 CI 实测合计 `238 tests` |
| **部署编排校验** | `docker compose -f deploy/docker-compose.yml config` | **退出码 0（校验通过）** | 含 `rocketmq-init` 新增 `order-paid-points` 消费组登记 |

### 5.2 后端 14 模块 `./mvnw verify` 细分基线（1639 Tests）

> 说明：[`v1-acceptance-backend.md`](./v1-acceptance-backend.md) 第五节记录的是 PR `#156` 阶段全量数据（`1634` tests）；随后 PR `#157` 在 `module-order` 新增 `OrderPaidPointsConsumerTest`（`+4`）并在 `app` 的 `RocketMqEndToEndTest` 新增真实 RocketMQ 赠分与退分端到端用例（`+1`），主干最新全量基线达到 **1639** tests（耗时 `03:53 min`，0 failures，0 errors，3 skipped）。

| 模块 | Tests run | Failures | Errors | Skipped | 说明 |
|---|---:|---:|---:|---:|---|
| `chain-store-backend` (parent) | - | 0 | 0 | 0 | Reactor 父 POM |
| `common` | 144 | 0 | 0 | 0 | |
| `module-platform` | 14 | 0 | 0 | 0 | |
| `module-store` | 4 | 0 | 0 | 0 | |
| `module-auth` | 17 | 0 | 0 | 0 | |
| `module-fulfillment` | 77 | 0 | 0 | 0 | 含更新后的 `PickupCodeApiImplTest` |
| `module-product` | 30 | 0 | 0 | 0 | |
| `module-inventory` | 7 | 0 | 0 | 0 | |
| `module-mall` | 18 | 0 | 0 | 0 | |
| `module-member` | 22 | 0 | 0 | 0 | |
| `module-marketing` | 4 | 0 | 0 | 0 | |
| `module-order` | 439 | 0 | 0 | 0 | PR `#156` 435 + PR `#157` `OrderPaidPointsConsumerTest` 4 |
| `module-payment` | 124 | 0 | 0 | 2 | 含新增 `PaymentSettlementServiceImplTest`；跳过 2 项外部 `mock-wechatpay` opt-in E2E |
| `app` | 739 | 0 | 0 | 1 | PR `#156` 738 + PR `#157` `RocketMqEndToEndTest` 1；含 `ModuleBoundaryTest` 13/13、`V1AcceptanceBackendIntegrationTest` 8/8；跳过 1 项外部 `mock-wechatpay` opt-in E2E |
| **合计** | **1639** | **0** | **0** | **3** | **0 failures, 0 errors** |

---

## 六、非阻塞体验观察 & 待主人拍板项

### 6.1 非阻塞体验观察（承接自 `v1-acceptance-web.md` 第 4.3 节）

以下 2 项现象不阻塞业务主流程与正常操作路径，留待后续迭代酌情优化：

1. **开店引导页店铺预览链接域名**：在本地分离端口部署（`admin-web:18081`、`mall-h5:18082`）且未显式配置 `VITE_MALL_BASE_URL` 时，F18 向导右侧店铺预览链接默认使用 `window.location.origin`（指向管理后台端口）。生产同域部署或显式注入 `VITE_MALL_BASE_URL` 时不受影响。
2. **后台门店表单校验失败时的控制台日志**：当门店新增接口返回业务校验错（如行政区划未选全返回「行政区划编码无效」）时，页面正常弹出 Toast 提示，但调用侧未吞掉被拒绝的 Promise 时可能在控制台留下一条 `ApiError` 记录；正常填报路径全程 `0 console.error`。

### 6.2 CI 自动化端到端方案建议（待主人拍板）

**决策背景**：Issue `#38` 原定产出「e2e 主流程（原建议 Playwright）纳入 CI」；主人补充约束已明确：**网页测试一律使用本地 `ego-lite` 浏览器（`ego-browser`），不使用 Chrome，原 Playwright 建议作废；CI 里的自动化端到端方案由架构师与主人确认**。

#### 备选方案对比

| 方案 | 运行形态 | 优点 | 缺点 / 风险 | 结论 |
|---|---|---|---|---|
| **方案 A（推荐）：线上 CI 分层自动化 + 发版前本地 `ego-browser` 网页门禁** | 每次 PR 在 GitHub Actions 跑后端单测/ArchUnit + 模拟服务单测 + 双端前端 `lint/test/build`（含 Vitest 页面组件单测）；Nightly / 发版前跑 Testcontainers API 级全链路验收（`V1AcceptanceBackendIntegrationTest` + `RocketMqEndToEndTest`）；发版/里程碑前在本机用隔离 Compose + `ego-browser` 跑网页 E2E 清单并留档截图 | 100% 遵守禁用 Chrome 约束；CI 执行快速稳定（无头环境零桌面依赖）；前后端核心逻辑、并发、隔离、MQ 与页面状态机均有自动化守护 | 网页真实浏览器交互不在 GitHub Actions 每次 PR 自动触发，需在发版前按清单由本机 `ego-browser` 执行一次 | **推荐** |
| **方案 B：GitHub Actions 中引入无头 Chrome / Playwright 跑网页 E2E** | 在云端 Linux Runner 安装无头浏览器跑场景 1–3 UI 自动化 | 可在每次 PR 自动执行网页点击 | 直接违背仓库「网页测试一律用 `ego-lite`、不使用 Chrome」硬约束；且维护成本与脆弱性高 | **不推荐（违背硬约束）** |
| **方案 C：接入带桌面会话的 Self-hosted Runner 跑 `ego-browser`** | 维护一台常驻桌面环境的自托管 Runner，安装 `ego-lite` 并接入 GitHub Actions | 理论上可在 CI 触发真实 `ego-browser` 走查 | 需额外维护桌面物理机/常驻会话、密钥隔离与 GUI 锁屏稳定性，当前 V1 阶段投入产出比偏低 | **暂缓（后续按需演进）** |

#### 推荐方案落地要点（方案 A）

1. **线上 CI（每次 PR / 推送 `main` 自动执行）**：
   - 保持现有 6 项检查（`Detect changes`、`backend (mvn verify)`、`mock-services (mvn verify)`、`admin-web`、`mall-h5`、`docker-compose config`）；
   - 双端前端通过 Vitest 覆盖核心页面组件与状态机（如 `OrderDetailPage`、`AfterSaleApply`、`ShipmentDialog`、`AfterSaleConfirmReceiptDialog`、`MerchantHome`）；
   - 结合 `V1AcceptanceBackendIntegrationTest` 与 `RocketMqEndToEndTest`，在本地全量 `./mvnw verify` 以及后续增设的 Nightly / 发版前 Workflow 中自动运行真实 MySQL / Redis / RocketMQ 全链路 HTTP 验收，守护金额分摊、超时回退、商户隔离与并发幂等。
2. **发版前 / 重大里程碑本地门禁（本机 `ego-browser`）**：
   - 在独立工作区一键拉起隔离 Docker Compose 全栈，使用 `ego-browser` 按本报告场景 1 / 2 / 3 / 4 / 7 清单完成真实双端 UI、模拟微信支付/退款回调、模拟物流推进与 `0 console.error` 核验并留档脱敏截图。

#### 待主人拍板事项

- [ ] **请主人确认**：是否采纳 **方案 A**（CI 保留组件单测 + API 级真实集成验收，真实网页端到端走查归口本地 `ego-browser` 发版门禁）？
  - 若确认采纳：后续里程碑将沉淀标准化 `ego-browser` 回归脚本与发版检查清单，并由架构师据本报告正式关闭 Issue `#38`。
  - 若倾向 **方案 C**（自托管桌面 Runner）：请明确 Runner 托管环境与维护边界，再另开任务实施。
