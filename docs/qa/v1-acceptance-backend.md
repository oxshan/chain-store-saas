# V1 第一期后端联调验收报告（场景 5 / 6 / 8 / 9）

> 关联 Issue：#38（V1 第一期联调与验收）  
> 验收分支：`test/v1-qa-1-backend-scenarios`  
> 验收环境：OpenJDK 25.0.2、Apache Maven 3.9.9（`./mvnw`）、Testcontainers 真实 `mysql:8.4` + `redis:7.4-alpine` + 随机端口真实 HTTP（`java.net.http.HttpClient`）

---

## 一、总览

| 场景 | 验收项 | 结果 | 关键测试类与方法 | 发现与处理 |
|---|---|---|---|---|
| **场景 5** | 优惠叠加计价（满减 + 券 + 积分 + 运费）与金额一致性、售后部分/整单退款试算 | **通过** | 新增 `V1AcceptanceBackendIntegrationTest#scenario5_stackedDiscountsAndAfterSalePreviewAmountConsistency`<br>既有 `MallOrderPreviewTest`、`MallOrderCreateTest`、`MallAfterSalePreviewIntegrationTest` | 全链路金额与分摊分毫不差，零舍入误差 |
| **场景 6** | 超时未支付取消、库存 / 券 / 积分 / 自提时段全量回退与二次复用 | **通过** | 新增 `V1AcceptanceBackendIntegrationTest#scenario6_unpaidTimeoutCancelReleasesAllResourcesAndAllowsReuse`<br>既有 `OrderCancelIntegrationTest`、`MallOrderCreateCancelTest`、`OrderTimerWiringIntegrationTest` | 4 类资源与流水精确回退，同券与同时段二次下单核销通过 |
| **场景 8** | 多商户隔离、店长权限边界、停用 / 套餐到期商户拦截与恢复 | **通过** | 新增 `V1AcceptanceBackendIntegrationTest#scenario8a_crossMerchantIsolationAcrossMerchantAndMallEndpoints`、`#scenario8b_storeManagerScopeAndPermissionBoundaries`、`#scenario8c_suspendedAndExpiredMerchantInterceptAndRecovery`<br>既有 `MerchantLifecycleTest`、`MerchantDashboardIntegrationTest`、`OrderQueryIntegrationTest`、`AfterSaleQueryIntegrationTest`、`MerchantInventoryApiTest`、`ProductIsolationTest`、`StoreLocationControllerTest`、`StaffPermissionTest` | 跨商户与门店隔离、403/401 权限边界、停用/到期拦截（`111001`）与恢复均符合规范 |
| **场景 9** | 6 并发抢最后 1 件库存、6 并发抢最后 1 个自提时段、6 并发支付/退款重复回调幂等 | **修复 2 处真实并发 Bug 后通过** | 新增 `V1AcceptanceBackendIntegrationTest#scenario9a_sixThreadsRacingForLastStockUnitProducesExactlyOneWinner`、`#scenario9b_sixThreadsRacingForLastPickupSlotProducesExactlyOneWinner`、`#scenario9c_concurrentPaymentAndRefundCallbacksAreStrictlyIdempotent`<br>新增单测 `PaymentSettlementServiceImplTest`、`OrderPaidPointsConsumerTest`，更新 `PickupCodeApiImplTest`、`RocketMqEndToEndTest`<br>既有 `MallOrderCapacityRaceTest`、`PaymentCoreIntegrationTest`、`AfterSaleRefundSettlementIntegrationTest` | 发现并最小化修复 2 处 MySQL `REPEATABLE READ` 并发幂等 Bug（详见第三节）；原记录的 `OrderPaidPointsService` 生产 MQ 消费接线遗留风险已通过独立消费组 `order-paid-points` 完成生产接线、`docker-compose` 登记及真实 RocketMQ 端到端验证，已闭环消除（详见第四节） |

---

## 二、逐场景验收详情

### 场景 5：优惠叠加计价（满减 + 券 + 积分 + 运费）与金额一致性

- **新增端到端用例**：`com.chainstore.qa.V1AcceptanceBackendIntegrationTest#scenario5_stackedDiscountsAndAfterSalePreviewAmountConsistency`
- **复用既有覆盖**：`MallOrderPreviewTest`、`MallOrderCreateTest`、`MallAfterSalePreviewIntegrationTest`、`OrderPromotionSnapshotIntegrationTest`
- **验证链路（全程真实 HTTP）**：
  1. 两款非整除单价商品加购（`POST /api/mall/v1/{shopCode}/cart/items`）：SKU1（门店价 `103` 分 × 3 件 = `309` 分）+ SKU2（门店价 `197` 分 × 2 件 = `394` 分），合计商品总额 `703` 分、共 `5` 件。
  2. 新增收货地址（`POST /api/mall/v1/{shopCode}/addresses`）。
  3. 结算预览（`POST /api/mall/v1/{shopCode}/orders/preview`）：叠加满减（满 `300` 减 `15`）+ 优惠券（满 `200` 减 `25`）+ 积分抵扣（`37` 积分 = `37` 分）+ 快递运费（首件 `120` + 续 `4` 件 × `30` = `240` 分）。
     - 校验主等式：`703 - (15 + 25) - 37 + 240 === 866`。
     - 校验明细行守恒：`Σitem.goodsAmount == 703`、`Σitem.fullReductionAmount == 15`、`Σitem.couponAmount == 25`、`Σitem.promotionAmount == 40`、`Σitem.pointsUsed == 37`、`Σitem.pointsAmount == 37`、`Σitem.payAmount + 240 == 866`。
  4. 提交订单（`POST /api/mall/v1/{shopCode}/orders`）→ 发起支付（`POST /api/mall/v1/{shopCode}/payments`）→ 微信支付成功回调（`POST /api/callback/v1/payments/wechat`）。
  5. 核对落库 `ord_order`（`PAY` / `SHOP` / `ITEM` 三级）以及 C 端订单详情（`GET /api/mall/v1/{shopCode}/orders/{shopOrderId}`）和商户端订单详情（`GET /api/merchant/v1/orders/{shopOrderId}`），金额与预览完全一致。
  6. 售后退款试算（`POST /api/mall/v1/{shopCode}/after-sales/preview`）：
     - 单行部分退（1 件 / 3 件全行）：运费 `0`，全行金额与积分精确等于该明细行实付与用分；
     - 多行部分退（SKU1 1 件 + SKU2 1 件）：明细和等于合计，不退运费；
     - 整单全退（5 件）：退运费 `240`、退实付 `866`、退抵扣积分 `37`，明细和 + 运费精确守恒；
     - 分次退款尾项补差：先真实提交并结算 SKU1 1 件部分退款（`POST /api/mall/v1/{shopCode}/after-sales`），再试算剩余 4 件，验证 `首次实退 + 剩余试算 == 866`、`首次退分 + 剩余退分 == 37`，无舍入误差。
- **实际结果**：通过。

### 场景 6：超时未支付取消、库存 / 券 / 积分 / 自提时段全量回退

- **新增端到端用例**：`com.chainstore.qa.V1AcceptanceBackendIntegrationTest#scenario6_unpaidTimeoutCancelReleasesAllResourcesAndAllowsReuse`
- **复用既有覆盖**：`OrderCancelIntegrationTest`、`MallOrderCreateCancelTest`、`OrderTimerWiringIntegrationTest`、`OrderTimerServiceIntegrationTest`
- **验证链路（全程真实 HTTP + 真实定时扫描服务）**：
  1. 真实 HTTP 创建同时占用「SKU 库存 2 件（初始 3 → 1）+ 优惠券（`LOCKED`）+ 抵扣积分 30（余额 200 → 170）+ 容量为 1 的自提时段（`booked=1`）」的待支付自提订单（`CREATED`）。
  2. 验证未到期时调用 `OrderTimerScanService#scanUnpaidTimeoutOrders()` 不误关单，且同自提时段二次下单被拒（`132003`）。
  3. 将该单 `expired_at` 置为到期，执行 `OrderTimerScanService#scanUnpaidTimeoutOrders()` 真实超时关单路径。
  4. 严格校验：
     - C 端订单详情与库内 `PAY` / `SHOP` / `ITEM` 均变为 `CANCELED`（`cancelReason = TIMEOUT`）；
     - 可用库存恢复为 `3`，`inv_stock_ledger` 精确存在 `ORDER_DEDUCT:-2` 与 `ORDER_CANCEL_RETURN:2`；
     - 优惠券恢复 `UNUSED` 且 `shop_order_id = NULL`；
     - 积分余额恢复为 `200`，`mbr_points_ledger` 精确存在 `USE:-30` 与 `USE_RETURN:30`；
     - 自提时段 `booked = 0`、预占记录 `RELEASED`、`GET /api/mall/v1/{shopCode}/locations/{storeId}/pickup-slots` 返回 `remaining = 1`；
     - 重复执行 `OrderUnpaidTimeoutService#handleUnpaidTimeout` 严格幂等。
  5. **二次复用闭环**：通过真实 HTTP 使用同一张优惠券 + 同一个自提时段 + 恢复的库存与积分再次下单并完成支付，校验优惠券核销为 `USED` 且绑定新订单，`booked` 再次变为 `1`。
- **实际结果**：通过。

### 场景 8：商户隔离、店长权限边界、停用 / 到期商户

- **新增端到端用例**：
  - `scenario8a_crossMerchantIsolationAcrossMerchantAndMallEndpoints`
  - `scenario8b_storeManagerScopeAndPermissionBoundaries`
  - `scenario8c_suspendedAndExpiredMerchantInterceptAndRecovery`
- **复用既有覆盖**：`MerchantLifecycleTest`、`MerchantDashboardIntegrationTest`、`OrderQueryIntegrationTest`、`AfterSaleQueryIntegrationTest`、`MerchantInventoryApiTest`、`ProductIsolationTest`、`StoreLocationControllerTest`、`StaffPermissionTest`、`StaffManagementTest`
- **验证内容**：
  1. **多商户隔离（8a）**：商户 B `OWNER` 访问/篡改商户 A 的订单（列表/详情/卖家备注）、售后（列表/详情）、门店（列表/详情/编辑）、库存（列表/流水/调整）、总部商品（列表/详情）、概况首页（含伪造 `?merchantId=A` 与 `?locationId=storeA`），全部返回空或明确不存在错误码（`163001`/`133001`/`143001`），绝不泄露数据；C 端顾客在店铺 B 访问店铺 A 的订单详情、售后详情及售后试算均返回 `163001`。
  2. **店长权限边界（8b）**：仅绑定门店 A 的 `STORE_MANAGER` 访问概况首页、订单列表/详情、售后列表/详情、库存列表时仅可见门店 A；传入 `locationId=门店 B` 或访问门店 B 资源时按模块规范返回空交集或 `403`/`163001`；尝试调用无权限写操作（改店铺设置 `PUT /settings`、新增门店 `POST /locations`、新建总部商品 `POST /hq-products`、新建券模板 `POST /coupons`、会员调积分 `POST /members/{id}/points-adjust`、给门店 B 新增店员 `POST /staff`）全部返回 `403`，调用平台接口（`GET /api/platform/v1/merchants`）返回 `401`。
  3. **停用 / 套餐到期商户（8c）**：
     - 平台停用（`POST /api/platform/v1/merchants/{id}/suspend`，代码状态枚举为 `SUSPENDED`）后，C 端店铺信息、商品列表/详情、聚合商品浏览、结算预览、下单全部被拦截返回 `111001`（店铺暂停营业），商户后台返回 `401`；平台恢复（`POST .../resume` → `ACTIVE`）后 C 端立即恢复访问与下单。
     - 套餐到期（`plan_expire_at` 过期）后，C 端店铺信息、商品列表/详情、结算预览、下单全部被拦截返回 `111001`，商户后台仍可查看设置并返回 `planExpired = true`；平台续期（`PUT .../plan`）后 C 端立即恢复访问与下单。
- **实际结果**：通过。

### 场景 9：并发抢最后库存、抢最后自提时段、支付/退款重复回调

- **新增端到端用例**：
  - `scenario9a_sixThreadsRacingForLastStockUnitProducesExactlyOneWinner`
  - `scenario9b_sixThreadsRacingForLastPickupSlotProducesExactlyOneWinner`
  - `scenario9c_concurrentPaymentAndRefundCallbacksAreStrictlyIdempotent`
- **复用既有覆盖**：`MallOrderCapacityRaceTest`、`PaymentCoreIntegrationTest`、`AfterSaleRefundSettlementIntegrationTest`、`OrderPayIntegrationTest`
- **验证内容**：
  1. **6 并发抢最后 1 件库存（9a）**：`available = 1`，6 个独立顾客通过 `ExecutorService + CountDownLatch` 同步发起真实 HTTP 下单；恰好 `1` 笔成功、`5` 笔失败（库存不足 `162002`/`152002`），最终库存 `0` 无负库存，`inv_stock_ledger` 与 `ord_order` 仅胜者 1 笔。
  2. **6 并发抢最后 1 个自提时段名额（9b）**：`capacity_per_slot = 1`，6 个独立顾客购买 6 个库存充足的独立 SKU 同步并发预约同一时段；恰好 `1` 笔成功、`5` 笔失败（时段已满 `132003`/`162014`），`booked == 1` 无超约，5 名败者库存全部维持 `5` 且无流水残留。
  3. **支付/退款 6 并发 + 重复回调幂等（9c）**：
     - 对同一支付单 6 线程并发 + 1 次顺序重放投递 `POST /api/callback/v1/payments/wechat`：全部返回 HTTP `200 SUCCESS`，`pay_payment` 状态 `SUCCESS` 且 `version == 1`，三级订单操作日志仅 3 条，库存仅扣 1 次，券核销 1 次，`order-paid` 仅登记 1 条；
     - 6 线程并发消费 `order-paid`（`OrderPaidPointsService` + `OrderPaidFulfillmentService`）：赠分流水 `EARN` 仅 1 条、`order_count == 1`、自提核销码仅 1 条；
     - 发起整单退款后对同一退款单 6 线程并发 + 1 次顺序重放投递微信退款成功回调：全部返回 HTTP `200 SUCCESS`，`pay_refund = SUCCESS`、`pay_payment.refunded_amount` 精确等于单笔退款额，售后 `REFUNDED`，三级关单 `CLOSED` + `CLOSE` 日志 3 条 + `REFUND_SUCCESS` 日志 1 条，库存回补 1 次、退还抵扣积分 `USE_RETURN` 1 条、扣回赠分 `EARN_REVOKE` 1 条、余额精确还原、整单返券 `UNUSED`、自提核销码 `VOID`、自提时段 `RELEASED`、`REFUND_SUCCEEDED` 短信仅 1 条。
- **实际结果**：修复以下 2 处真实后端并发 Bug 后全部通过。

---

## 三、发现并修复的后端 Bug 与测试基建问题

### Bug 1：`PaymentSettlementServiceImpl` 并发支付成功回调误报 HTTP 500

- **根因**：`PaymentSettlementServiceImpl#settleInTransaction` 运行在 MySQL 默认 `REPEATABLE READ` 事务内。方法开头 `payments.selectSuccessByPayOrderId(...)` 开启了 InnoDB 一致性读快照（此时支付单仍为 `CREATED`）；当多条并发支付成功回调同时进入并竞争 `payments.markSuccessCas(...)` 时，胜出线程提交 `SUCCESS`，其余线程 `markSuccessCas` 返回 `0`。随后代码调用普通快照读 `payments.selectById(payment.getId())`，在 `REPEATABLE READ` 下依然读到事务初始快照中的 `CREATED`，误判为异常并抛出 `IllegalStateException("支付单入账 CAS 更新未命中")`，导致微信回调入口返回 **HTTP 500 `FAIL`** 并记录 `pay_notify_log.process_result = FAILED`。
- **修复**：将 `PaymentSettlementServiceImpl.java` 中 CAS 未命中后的重查替换为既有当前读方法 `payments.lockByPayNo(payment.getPayNo())`（`SELECT ... FOR UPDATE` 且 `flushCache="true"`），确保绕过事务快照与一级缓存读取已提交最新状态并幂等返回 `DUPLICATE_IGNORED`（HTTP 200 `SUCCESS`）。
- **回归证据**：
  - 新增单测：`backend/module-payment/src/test/java/com/chainstore/payment/service/impl/PaymentSettlementServiceImplTest.java`（2 用例通过）；
  - 集成验证：`V1AcceptanceBackendIntegrationTest#scenario9c_concurrentPaymentAndRefundCallbacksAreStrictlyIdempotent`（6 并发 + 1 重放全部返回 HTTP `200 SUCCESS`）。

### Bug 2：`PickupCodeApiImpl#createForOrder` 并发幂等创建核销码抛异常

- **根因**：`OrderPaidFulfillmentServiceImpl#handleOrderPaid` 在默认 `REPEATABLE READ` 事务中调用 `PickupCodeApiImpl#createForOrder`。当同一笔自提订单的 `order-paid` 事件被并发消费时，先前的 `selectByShopOrderId(shopOrderId)` 开启了一致性读快照并缓存了 `null`；后提交线程 `insert` 触发 `(merchant_id, shop_order_id)` 唯一索引 `DuplicateKeyException` 后，在 `catch` 块里再次调用非锁定快照读 `pickupCodeMapper.selectByShopOrderId(shopOrderId)`，受 InnoDB `REPEATABLE READ` 快照与 MyBatis 一级缓存影响持续读到 `null`，重试 10 次全部失败并抛出 `IllegalStateException("生成 12 位核销码连续冲突超过最大重试次数")`。
- **修复**：在 `PickupCodeMapper` 与 `PickupCodeMapper.xml` 新增当前读 `selectByShopOrderIdForUpdate`（`SELECT ... FOR UPDATE`、`flushCache="true"`），在 `PickupCodeApiImpl#createForOrder` 的 `DuplicateKeyException` 分支中调用该方法，精准识别并发已创建记录并幂等返回。
- **回归证据**：
  - 更新单测：`backend/module-fulfillment/src/test/java/com/chainstore/fulfillment/service/impl/PickupCodeApiImplTest.java`；
  - 集成验证：`V1AcceptanceBackendIntegrationTest#scenario9c_concurrentPaymentAndRefundCallbacksAreStrictlyIdempotent`（6 并发消费 `order-paid` 全部成功且仅生成 1 条核销码）。

### 测试基建修复：`IntegrationTest` 单 JVM 全量跑满 MySQL 默认连接上限

- **现象**：全量 `./mvnw verify` 时 `app` 模块共 738 个测试、跨 25 个缓存 Spring TestContext（各含独立 HikariCP 连接池）共用同一 Testcontainers `mysql:8.4` 实例，默认 `max_connections=151` 被耗尽，导致末尾执行的并发集成测试出现 `SQLNonTransientConnectionException: Too many connections`。
- **修复**：在 `backend/app/src/test/java/com/chainstore/app/support/IntegrationTest.java` 为测试容器追加 `--max-connections=500` 启动参数（仅限测试代码，不影响生产配置或表结构）。

---

## 四、遗留风险与闭环记录（已消除）

### 风险：`OrderPaidPointsService` 尚未接入生产 RocketMQ `order-paid` 消费者（已闭环消除）

- **原现象与根因**：
  1. 订单支付成功后，`OrderPayApiImpl#markPaid` 在事务内仅向 `sys_mq_outbox` 写入 `order-paid` 事件，不直接同步调用 `PointsApi#earn`。
  2. V1-QA-1 初次验收时，订阅 `order-paid` 主题的唯一消费者 `OrderPaidConsumer`（消费组 `order-paid-pickup`）仅调用 `OrderPaidFulfillmentService#handleOrderPaid(event)`（生成自提码与短信），全仓生产代码中无消费者调用 `OrderPaidPointsService#handleOrderPaid(event)`。
  3. 在开启 RocketMQ 的完整部署环境中，正实付订单支付后不会自动发放购物赠分（`mbr_points_ledger` 无 `EARN` 流水）；后续一旦对该订单发起售后退款结算，`AfterSaleRefundSettlementServiceImpl` 调用 `RefundEarnedPointsServiceImpl#revoke` 会因缺少原 `EARN` 流水抛出 `163003 (ORDER_STATUS_CONFLICT)` 导致退款结算回滚失败。
- **闭环处理与验证（分支 `fix/order-paid-points-consumer`）**：
  1. **架构决策与生产消费接线**：按架构师决策采用独立消费组 `order-paid-points`（与履约消费组 `order-paid-pickup` 解耦），新增 `backend/module-order/src/main/java/com/chainstore/order/mq/OrderPaidPointsConsumer.java` 订阅 `order-paid` 并调用 `OrderPaidPointsService#handleOrderPaid(event)`；对不可解析消息与确定性 `BizException` 返回 `ConsumeResult.SUCCESS` 避免毒消息死循环重试，对其他瞬态 `RuntimeException` 返回 `ConsumeResult.FAILURE` 交由 RocketMQ 重试。
  2. **单元测试**：新增 `OrderPaidPointsConsumerTest`（4 用例全部通过），覆盖正常消费、非法/空载荷丢弃、`BizException`（`ORDER_NOT_FOUND` / `ORDER_STATUS_CONFLICT`）确定性拒收及瞬态 `RuntimeException` 重试路径。
  3. **部署登记**：在 `deploy/docker-compose.yml` 的 `rocketmq-init` 中紧邻 `group order-paid-pickup` 登记 `group order-paid-points`，并通过 `docker compose -f deploy/docker-compose.yml config` 校验通过。
  4. **真实 RocketMQ 端到端验证**：更新并补强 `RocketMqEndToEndTest`，核对全部监听容器 `(topic, consumerGroup)` 订阅对（含 `order-paid` 下的 `order-paid-pickup` 与 `order-paid-points`）均处于 `isRunning()` 状态，并新增端到端用例 `orderPaidEventAwardsPointsThroughRealRocketMqIdempotentlyAndEnablesRefundRevoke`，走通 `OrderPayApi#markPaid` → `sys_mq_outbox` → `OutboxRelay` → 真实 RocketMQ `order-paid` → `OrderPaidPointsConsumer` 自动写入 `EARN` 流水 → 重复投递严格幂等 → `RefundEarnedPointsService#revoke` 正常读取原赠分流水并扣回全额赠分。
  5. **结论**：该遗留风险已闭环消除。

---

## 五、本地全量 `./mvnw verify` 实测数据

执行环境：`JAVA_HOME=/opt/homebrew/opt/openjdk@25`（OpenJDK `25.0.2`）、`./mvnw`（Apache Maven `3.9.9`）、Docker 29.8.2  
执行命令：`cd backend && ./mvnw verify`  
结果：**`BUILD SUCCESS`**（总耗时 `03:46 min`，全 14 模块全部通过，含 `ModuleBoundaryTest` 13/13 与 `V1AcceptanceBackendIntegrationTest` 8/8）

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
| `module-order` | 435 | 0 | 0 | 0 | |
| `module-payment` | 124 | 0 | 0 | 2 | 含新增 `PaymentSettlementServiceImplTest`；跳过 2 项既有外部 `mock-wechatpay` 联调 E2E |
| `app` | 738 | 0 | 0 | 1 | 含 `ModuleBoundaryTest`（13/13）与新增 `V1AcceptanceBackendIntegrationTest`（8/8）；跳过 1 项既有外部 `mock-wechatpay` 联调 E2E（`AfterSaleRefundFlowMockE2ETest`） |
| **合计** | **1634** | **0** | **0** | **3** | **0 failures, 0 errors** |
