# V1 第一期全栈网页联调验收报告（场景 1 / 2 / 3 / 4 / 7）

> 关联 Issue：#38（V1 第一期联调与验收）  
> 验收分支：`docs/v1-qa-2-web-e2e`（基于 `origin/main` `33929ba`，含 PR #153 / #154 / #155 / #156 / #157）  
> 浏览器工具：`ego-browser` (`ego-lite` v0.6.5.32 / Chromium 158.0.8127.89，全程真实交互与控制台采集)  
> 互补报告：后端场景 5 / 6 / 8 / 9 见 [`v1-acceptance-backend.md`](./v1-acceptance-backend.md)

---

## 一、验收总览

| 场景 | 验收范围 | 最终结论 | 控制台检查 | 发现与处理 |
|---|---|---|---|---|
| **场景 1** | 商户入驻 → 平台审核 → 开店引导（F18）→ 02 概况首页 → C 端可访问 | **通过** | `0 console.error` / `0 未捕获异常` | 全链路畅通，未完成开店引导前 C 端正确跳转「店铺筹备中」占位页 |
| **场景 2** | 独立库存（`PER_STORE`）快递全链路：选店加购 → 下单支付 → 分包发货 → 物流推进 → 签收与确认收货 | **通过** | `0 console.error` / `0 未捕获异常` | 修复 1 处管理后台操作日志枚举未翻译（`SIGNED_SHORTEN_CONFIRM` →「签收缩短确认收货」） |
| **场景 3** | 自提（`PICKUP`）全链路：选店与自提时段 → 下单支付 → 展示核销码 → 店员手机核销 → 概况首页待自提实时下降 | **通过** | `0 console.error` / `0 未捕获异常` | 修复 1 处 C 端自提已核销状态枚举不匹配 Bug（后端 `PickupCodeStatus.USED` vs 前端硬编码 `'VERIFIED'`），复验通过 |
| **场景 4** | 共享库存（`SHARED`）商户的快递与自提全链路、共享总仓库存扣减、免单店独立库存初始化 | **通过** | `0 console.error` / `0 未捕获异常` | 修复 1 处管理后台订单列表快捷发货弹窗首次挂载为空白 Bug（`ShipmentDialog.vue` 缺少 `{ immediate: true }`），复验通过 |
| **场景 7** | 售后与退款全链路闭环：未发货仅退款自动退款 + 已发货退货退款（含多行多件部分退款金额/积分分摊） | **通过** | `0 console.error` / `0 未捕获异常` | 首轮联调发现 P0 后端阻塞 Bug（`OrderPaidPointsService` 未接入 MQ 消费导致所有正实付退款回调 HTTP 500）；上报后由 PR #157 修复合入，rebase 并复跑 7A / 7B 双端均正常流转 `REFUNDED` |

---

## 二、测试环境与服务端口

在独立工作区内通过隔离 Docker Compose 项目启动完整本地真实全栈服务（不使用任何主干目录或共享数据卷，验收完成后全部关闭销毁）：

| 服务 | 本地访问地址 | 说明 |
|---|---|---|
| 后端 `backend` | `http://127.0.0.1:18080` | JDK 25 / Spring Boot 4.2，`SPRING_PROFILES_ACTIVE=dev`，`ORDER_TIMER_FIXED_DELAY_MS=5000` |
| 管理后台 `admin-web` | `http://127.0.0.1:18081` | Nginx 静态托管 `dist` + `/api/` 反向代理至 `backend:8080`（桌面端视口 `1440×900`） |
| C 端 H5 & 店员核销端 `mall-h5` | `http://127.0.0.1:18082` | Nginx 静态托管 `dist` + `/api/` 反向代理至 `backend:8080`（移动端视口 `390×844`） |
| 微信支付模拟 `mock-wechatpay` | `http://127.0.0.1:18091` | APIv3 服务商模式模拟收银台 + 异步加密回调至 `http://backend:8080/api/callback/v1/payments/wechat` |
| 短信模拟 `mock-sms` | `http://127.0.0.1:18092` | 接收验证码与业务通知短信 |
| 物流模拟 `mock-logistics` | `http://127.0.0.1:18093` | 仿快递 100 订阅与手动轨迹推进，签名推送至 `http://backend:8080/api/callback/v1/logistics/kuaidi100` |
| 地图模拟 `mock-map` | `http://127.0.0.1:18094` | 仿高德 Web 服务 API |
| 中间件 | MySQL 8.4 / Redis 7.4 / RocketMQ 5.5.0 | 含 `rocketmq-init` 全量主题及消费组（含 PR #157 新增 `order-paid-points`） |

**浏览器控制台采集方式**：在每个 `ego-browser` 标签页初始化前通过 CDP `Page.addScriptToEvaluateOnNewDocument` 注入 `console.error`、`window.onerror`、`unhandledrejection` 监听器，并在每个业务关键节点检查 `window.__qaErrors` 为空数组 `[]`。

---

## 三、逐场景验收详情

### 场景 1：商户入驻 → 平台审核 → 开店引导 → C 端可访问

- **测试实体**：商户 A「星辰烘焙连锁」（连锁模式，`shopCode = 39kp4qw2`，老板测试号 `138****1001`）
- **操作步骤与核验结果**：
  1. **C 端提交入驻申请**：在 `ego-browser` 打开 `http://127.0.0.1:18082/apply`，填写品牌名「星辰烘焙连锁」、企业主体与信用代码，选择「连锁多门店」，填写联系人提交（对象存储未配置时免上传营业执照）。提交后自动跳转 `/apply/progress?submitted=1` 提示「申请已提交，平台审核后可在这里查询结果」。
  2. **平台后台审核通过**：打开 `http://127.0.0.1:18081/platform/login` 登录平台管理员；在 `/platform/plans` 创建套餐「连锁标准版」（门店+仓库上限 10、商品上限 500）；在 `/platform/applications` 审核通过该申请，系统自动创建商户并生成唯一 `shopCode: 39kp4qw2`、分配模拟微信子商户号 `1933076235` 并记入审计日志。
  3. **首次登录与 F18 开店初始化引导**：打开 `/merchant/login` 通过短信验证码（从 `mock-sms` 读取）登录，首次登录自动跳转 `/merchant/set-password` 设置密码；进入 `/merchant` 后自动触发重定向至 `/merchant/shop-setup`（F18 开店初始化引导）。
  4. **未完成开店前 C 端拦截核验**：此时访问 `http://127.0.0.1:18082/s/39kp4qw2`，自动重定向至 `/s/39kp4qw2/preparing` 展示「店铺筹备中，敬请期待」。
  5. **完成 F18 全部 5 步**：永久锁定库存模式为「独立库存（`PER_STORE`）」→ 开启「快递发货 + 到店自提」→ 创建门店「静安寺旗舰店」（`S001`，开启到店自提并保存自提时段规则 `10:00–21:00` 每小时 10 席）→ 创建运费模板「标准快递模板」（首费 ¥10.00）→ 向导达成 `5 / 5 已完成 · 正式营业`。
  6. **02 概况首页与 C 端首页核验**：进入 `/merchant`（02 概况首页），实时展示今日待处理（待发货/待自提/售后待审核/库存预警）与今日概况卡片；随后总部新建分类「招牌烘焙」与两款商品（「云朵草莓蛋糕」¥128、「海盐黄油可颂」¥36），批量下发到门店（RocketMQ `product-sync` 异步同步成功），录入初始库存各 50 件；访问 C 端 `http://127.0.0.1:18082/s/39kp4qw2` 正常加载门店与在售商品列表。
- **控制台检查**：全程 `0 console.error`、`0 未捕获异常`。
- **关键截图**：
  - C 端提交入驻成功：[s1-01-h5-apply-submitted.png](../screenshots/v1-acceptance/s1-01-h5-apply-submitted.png)
  - 平台审核通过与商户详情（含 `shopCode` 与审计日志）：[s1-02-platform-approve.png](../screenshots/v1-acceptance/s1-02-platform-approve.png)
  - 首次登录触发 F18 开店初始化引导：[s1-03-merchant-setup-wizard.png](../screenshots/v1-acceptance/s1-03-merchant-setup-wizard.png)
  - 商户后台 02 概况首页实时数据：[s1-04-merchant-dashboard-home.png](../screenshots/v1-acceptance/s1-04-merchant-dashboard-home.png)
  - C 端店铺首页 `/s/39kp4qw2` 正常加载：[s1-05-h5-shop-home.png](../screenshots/v1-acceptance/s1-05-h5-shop-home.png)

---

### 场景 2：独立库存（`PER_STORE`）快递全链路

- **测试实体**：商户 A「静安寺旗舰店」、测试顾客 `139****1001`、订单号 `202612190832150001`
- **操作步骤与核验结果**：
  1. **加购下单与支付**：顾客短信登录 `/s/39kp4qw2/login` 并新建默认收货地址；在「静安寺旗舰店」将「云朵草莓蛋糕 ×1（¥128）」与「海盐黄油可颂 ×2（¥72）」加入购物车，结算页选择「快递配送」（商品总价 ¥200 + 运费 ¥10 = 实付 ¥210），提交订单并跳转模拟微信支付收银台（`18091`）点击「支付成功」；回调 HTTP 200 完成后返回 `/pay-result` 显示「支付成功 ¥210.00」。
  2. **独立库存扣减核验**：`/merchant/inventory` 实时扣减「静安寺旗舰店」独立库存：「云朵草莓蛋糕」`50 → 49`（流水 `-1`）、「海盐黄油可颂」`50 → 48`（流水 `-2`）。
  3. **分包发货**：商户后台 `/merchant/orders` 看到该单处于「待发货」，进入订单详情执行分包发货：
     - 包裹 1：仅勾选「云朵草莓蛋糕 ×1」，顺丰速运 `SF1000000001` → 订单展示「部分发货」标签；
     - 包裹 2：勾选剩余「海盐黄油可颂 ×2」，中通快递 `ZTO1000000002` → 订单流转为「已发货」，2 个包裹明细均完整展示。
  4. **物流实时订阅与推进**：RocketMQ `shipment-created` 自动向 `mock-logistics` 订阅两个运单；在 `mock-logistics` 依次推进两个运单经 `揽收(1) → 在途(0) → 派件(5) → 本人签收(301)`，推送回调均返回 HTTP 200；刷新商户后台订单详情与 C 端 H5 订单详情，双端均实时呈现 2 个包裹完整的 4 节点物流时间线与「本人签收」状态。
  5. **签收缩短倒计时与确认收货**：全部包裹签收后，RocketMQ `shipment-signed` 自动触发订单操作日志记录「签收缩短确认收货（`SIGNED_AUTO_CONFIRM`）」；顾客在 C 端点击「确认收货」，订单状态流转为「已收货（`RECEIVED`）」。
- **控制台检查**：全程 `0 console.error`、`0 未捕获异常`。
- **关键截图**：
  - C 端模拟微信支付成功结果页：[s2-01-h5-order-paid.png](../screenshots/v1-acceptance/s2-01-h5-order-paid.png)
  - 商户后台订单详情分包发货完成（2 个包裹）：[s2-02-admin-split-shipment.png](../screenshots/v1-acceptance/s2-02-admin-split-shipment.png)
  - 商户后台实时物流轨迹时间线（本人签收）：[s2-03-admin-logistics-timeline.png](../screenshots/v1-acceptance/s2-03-admin-logistics-timeline.png)
  - C 端 H5 双包裹实时物流轨迹时间线：[s2-04-h5-logistics-timeline.png](../screenshots/v1-acceptance/s2-04-h5-logistics-timeline.png)
  - C 端确认收货完成状态：[s2-05-h5-order-received.png](../screenshots/v1-acceptance/s2-05-h5-order-received.png)

---

### 场景 3：自提（`PICKUP`）全链路

- **测试实体**：商户 A「静安寺旗舰店」、订单号 `202612190839150001`、自提核销码 `8888 9951 2664`
- **操作步骤与核验结果**：
  1. **预约自提下单支付**：顾客选购「云朵草莓蛋糕 ×1（¥128）」，结算页切换「到店自提」（运费自动变为 `¥0.00`），选择门店「静安寺旗舰店」与当日自提时段 `10:00–11:00`（余 10 席），提交并完成模拟微信支付。
  2. **自提核销码与概况首页实时联动**：RocketMQ `order-paid`（`order-paid-pickup`）自动生成 12 位核销码 `8888 9951 2664`；C 端订单详情展示核销码与二维码；同时商户后台 02 概况首页「待自提」计数实时由 `0 → 1`，今日实付总额更新为 `¥338.00`（2 单）、今日新增会员 `1`。
  3. **店员手机端核销**：打开店员移动核销端 `http://127.0.0.1:18082/staff/39kp4qw2/login` 登录员工账号，输入 `888899512664` 查询订单（提前于预约时段时展示弱提示），点击「确认核销（共 1 件）」完成核销，页面提示「核销成功」。
  4. **概况首页回落与 C 端状态核验**：刷新商户后台 02 概况首页，「待自提」计数实时由 `1 → 0`；修复前端 `PickupCodeStatus.USED` 枚举匹配 Bug（见第四节）后刷新 C 端订单详情，正确展示「已收货」「已于 2026-12-19 08:40 完成到店核销」与二维码上的「已核销」绿色印章。
- **控制台检查**：全程 `0 console.error`、`0 未捕获异常`。
- **关键截图**：
  - C 端订单详情自提核销码与二维码：[s3-01-h5-pickup-code.png](../screenshots/v1-acceptance/s3-01-h5-pickup-code.png)
  - 店员手机 H5 核销成功结果页：[s3-02-staff-pickup-verify.png](../screenshots/v1-acceptance/s3-02-staff-pickup-verify.png)
  - 商户后台 02 概况首页待自提实时回落为 0：[s3-03-dashboard-pickup-dropped.png](../screenshots/v1-acceptance/s3-03-dashboard-pickup-dropped.png)
  - 修复后 C 端自提订单详情「已核销」状态与印章：[s3-04-h5-pickup-verified.png](../screenshots/v1-acceptance/s3-04-h5-pickup-verified.png)

---

### 场景 4：共享库存（`SHARED`）商户的快递与自提

- **测试实体**：商户 B「云仓优品连锁」（连锁模式 + 共享库存，`shopCode = ah86qhn6`，门店「徐汇共享店」`S101`，商品「手工坚果礼盒」¥68）
- **操作步骤与核验结果**：
  1. **入驻与共享模式初始化**：C 端入驻 → 平台审核通过（`shopCode: ah86qhn6`）→ F18 开店引导永久锁定「共享库存（`SHARED`）」→ 系统自动创建默认「总部仓」并自动隐藏「门店商品」「同步任务」「同步策略」入口；创建门店「徐汇共享店」（开启自提 + 时段规则）并通过 F18 第 5 步快捷创建全国统一运费模板，完成开店。
  2. **免单店独立库存初始化核验**：新建商品「手工坚果礼盒」（¥68，快递/自提）后，无需执行总部下发与单店建库存，`/merchant/inventory` 直接仅存在「总部仓」一条 SKU 库存记录；手工入库 `20` 件。
  3. **共享仓快递全链路（订单 `202612190847230001`）**：顾客在 `/s/ah86qhn6` 购买「手工坚果礼盒 ×2」（¥136，满 ¥99 包邮）并支付成功 → 商户后台发货（`SF2000000001`）→ 核验「总部仓」可售库存准确扣减 `20 → 18`（流水 `-2`）。
  4. **共享仓自提全链路（订单 `202612190849330001`）**：顾客再次下单「手工坚果礼盒 ×1」（¥68，选择「徐汇共享店」自提时段 `10:00–11:00`）并支付成功 → 获取核销码 `1599 4327 6181` → 在商户 PC 后台「自提核销工作台」（`/merchant/pickup`）查码并确认核销，核销记录实时落表 → 核验「总部仓」可售库存准确扣减 `18 → 17`（流水 `-1`）。
- **控制台检查**：全程 `0 console.error`、`0 未捕获异常`。
- **关键截图**：
  - 共享总仓库存扣减（20 → 18）与流水核验：[s4-01-shared-inventory-and-express.png](../screenshots/v1-acceptance/s4-01-shared-inventory-and-express.png)
  - PC 商户后台自提核销工作台完成共享库存自提核销：[s4-02-shared-pickup-verified.png](../screenshots/v1-acceptance/s4-02-shared-pickup-verified.png)

---

### 场景 7：售后与退款全链路闭环（含部分退款分摊）

> **说明**：首轮联调中发现后端 `OrderPaidPointsService` 未接入生产 MQ 消费者导致正实付订单退款回调 HTTP 500（详见第四节 4.2）；该问题上报后已通过 PR #157 合入 `main`。以下结果均为 rebase 至最新 `main`（`33929ba`）并在本地 RocketMQ 创建 `order-paid-points` 消费组后完整重跑闭环的真实核验结果。

#### 7A：未发货仅退款（自动免审退款 → `REFUNDED`）
- **测试订单**：订单 `202612190906100001`（海盐黄油可颂 ×2，商品 ¥72 + 运费 ¥10 = 实付 ¥82.00，已支付未发货）→ 售后单 `202612190906530000`
- **操作步骤与核验结果**：
  1. 顾客在订单详情点击「申请售后」进入 09a（`/s/39kp4qw2/after-sales/apply`），默认选中「仅退款（未发货免审极速原路退）」，实时试算返回现金退款 `¥82.00`（含商品 `¥72.00` + 可退运费 `¥10.00`）、退回积分 `0`。
  2. 选择原因「拍错/多拍/不想要」提交后免商家审核自动发起退款；`mock-wechatpay` 异步推送 `REFUND.SUCCESS` 至 `/api/callback/v1/payments/wechat` 返回 HTTP 200，2 秒内售后状态由 `REFUNDING` 自动流转为 `REFUNDED`（「已退款」，退款时间 `2026-12-19 09:06:55`）。

#### 7B：已发货退货退款 + 部分退款分摊（多行多件含积分抵扣 → 双端 `REFUNDED`）
- **测试订单**：订单 `202612190907310001`（海盐黄油可颂 ×2 ¥72.00 折后 ¥68.99 + 云朵草莓蛋糕 ×1 ¥128.00 折后 ¥122.63，使用 838 积分抵扣 ¥8.38 + 运费 ¥10.00 = 实付 ¥201.62；商户使用订单列表快捷发货 `SF4000000001` 发货完成）→ 售后单 `202612190908140000`
- **操作步骤与核验结果**：
  1. **C 端 09a 部分勾选与实时分摊试算**：进入 09a 取消勾选「云朵草莓蛋糕」，将「海盐黄油可颂」数量由 `2` 调减为 `1`（2 件实付 `6899` 分、分摊 `301` 积分）；实时试算精准分摊为：现金退款 **`¥34.49`**（`floor(6899 / 2) = 3449` 分，运费 `¥0.00`）、退回抵扣积分 **`150 积分`**（`floor(301 / 2) = 150`），无超退或舍入溢差。
  2. **提交退货退款与商户同意退货**：选择「商品包装破损」提交 → 状态为「待商家审核」；商户后台 `/merchant/after-sales` 待审核列表可见该单，点击「同意退货」填写退货地址并确认 → 状态变为「待顾客寄回」。
  3. **C 端登记寄回运单**：顾客在售后详情页选择「顺丰速运」并填单号 `SF9000000002` 提交 → 状态变为「待商家收货」，同时自动向 `mock-logistics` 订阅寄回物流轨迹（实测展示「揽收」节点）。
  4. **商户确认收货并退款（PR #155）**：商户后台售后详情点击「确认收货并退款」，弹窗清晰展示并核对售后单号 `202612190908140000`、退款金额 `¥34.49（含运费 ¥0.00）`、退还积分 `150 积分`、寄回物流 `顺丰速运 SF9000000002`；点击确认立即发起退款。
  5. **双端 `REFUNDED` 闭环**：`mock-wechatpay` 推送 `REFUND.SUCCESS` 回调返回 HTTP 200，刷新商户后台售后列表/详情与 C 端售后详情，**双端状态均已流转为「已退款（`REFUNDED`）」**，C 端 4 步进度条全部打勾完成。
- **控制台检查**：全程 `0 console.error`、`0 未捕获异常`。
- **关键截图**：
  - 7A 未发货仅退款 09a 实时试算：[s7-01-h5-refund-only-apply.png](../screenshots/v1-acceptance/s7-01-h5-refund-only-apply.png)
  - 7A 未发货仅退款自动完成（`已退款`）：[s7-02-h5-refund-only-done.png](../screenshots/v1-acceptance/s7-02-h5-refund-only-done.png)
  - 7B 已发货部分退货退款 09a 金额与积分实时分摊试算：[s7-03-h5-partial-return-apply.png](../screenshots/v1-acceptance/s7-03-h5-partial-return-apply.png)
  - 7B 商户后台审核同意退货：[s7-04-admin-approve-return.png](../screenshots/v1-acceptance/s7-04-admin-approve-return.png)
  - 7B C 端售后详情登记寄回运单：[s7-05-h5-return-shipment.png](../screenshots/v1-acceptance/s7-05-h5-return-shipment.png)
  - 7B 商户后台「确认收货并退款」核对弹窗：[s7-06-admin-confirm-receipt-refund.png](../screenshots/v1-acceptance/s7-06-admin-confirm-receipt-refund.png)
  - 7B 商户后台售后列表与详情已流转「已退款」：[s7-07-admin-refunded.png](../screenshots/v1-acceptance/s7-07-admin-refunded.png)
  - 7B C 端售后详情已流转「已退款」与 4 步闭环：[s7-08-h5-refunded.png](../screenshots/v1-acceptance/s7-08-h5-refunded.png)

---

## 四、联调发现问题与修复明细

### 4.1 前端 Bug（已在本 PR 最小修复并验证通过）

| 编号 | 端 | 问题现象 | 根因分析 | 修复内容与测试 |
|---|---|---|---|---|
| **WEB-01** | `mall-h5` | 场景 3 自提订单在店员端核销成功后，C 端订单详情主状态已更新为「已收货」，但自提核销码卡片仍错误展示「待核销」，未展示「已核销」印章与核销时间 | 后端 `PickupCodeStatus` 枚举为 `UNUSED / USED / VOID`（`admin-web` 已对齐 `USED`），而 `mall-h5/src/views/order/OrderDetailPage.vue` 与 `AfterSaleApply.vue` 硬编码比对 `status === 'VERIFIED'` | 兼容判断 `status === 'USED' \|\| status === 'VERIFIED'`，更新 `OrderDetailPage.test.ts` 与 `AfterSaleApply.test.ts` 覆盖 `USED` 状态；`ego-browser` 复验 `s3-04-h5-pickup-verified.png` 正常显示绿色「已核销」印章与核销时间 |
| **WEB-02** | `admin-web` | 场景 4 在商户后台订单列表（`OrderList.vue`）首次点击某待发货订单行的「发货」快捷按钮时，弹窗显示「剩余待发共 0 件 · 当前没有剩余待发商品」且提交按钮禁用 | `OrderList.vue` 通过 `v-if="shippingOrder"` 控制 `<ShipmentDialog>` 挂载，首次打开时组件带 `modelValue = true` 挂载；`ShipmentDialog.vue` 中 `watch(() => props.modelValue, ...)` 缺少 `{ immediate: true }`，导致首次挂载不会调用 `resetForm()` | 在 `ShipmentDialog.vue` 对应 `watch` 补充 `{ immediate: true }`；新增 `ShipmentDialog.test.ts` 单元测试；在场景 7B 订单列表首次点击「发货」完成 `ego-browser` 实测发货验证 |
| **WEB-03** | `admin-web` | 场景 2 全包裹签收后，商户后台订单详情「操作日志」直接暴露原始枚举名 `SIGNED_SHORTEN_CONFIRM` | `admin-web/src/views/order/order.ts` 的 `OPERATE_TYPE_LABEL` 映射表未包含定时流转与售后相关的系统操作类型 | 补全 `SIGNED_SHORTEN_CONFIRM`、`AUTO_CONFIRM_RECEIVE`、`AUTO_COMPLETE`、`PICKUP_OVERDUE`、`AFTER_SALE_APPLY`、`REFUND_SUCCESS`、`CLOSE` 中文文案并补充 `order.test.ts` 断言；`ego-browser` 复验显示「签收缩短确认收货」 |

**前端门禁核验**：
- `admin-web`：`pnpm lint`（0 warning）、`pnpm test`（22 files / 178 tests passed）、`pnpm build` 全绿。
- `mall-h5`：`pnpm lint`（0 warning）、`pnpm test`（32 files passed，0 unhandled error）、`pnpm build` 全绿。

### 4.2 后端阻塞 Bug（联调发现上报，已由 PR #157 修复闭环）

- **问题现象**：首轮执行场景 7A（`out_refund_no = 20261219085314000000`）与场景 7B（`out_refund_no = 20261219085858000000`）时，支付模拟服务推送 `REFUND.SUCCESS` 至 `POST /api/callback/v1/payments/wechat` 持续返回 **HTTP 500** `{"code":"FAIL","message":"处理失败"}`，导致所有正实付金额订单的售后永久停留在 `REFUNDING`（「退款中」）。
- **根因**：`OrderPaidPointsServiceImpl#handleOrderPaid(OrderPaidEvent)` 在生产代码中无任何调用方或 MQ 监听器（仅存在于单测/集成测试中），支付成功发出的 `order-paid` 消息仅被 `OrderPaidConsumer`（`order-paid-pickup`）消费用于生成自提核销码，从未向 `mbr_points_ledger` 写入原单 `EARN` 赠分流水；退款回调执行至 `RefundEarnedPointsServiceImpl#revoke`（第 97 行 `require(originalEarned.isPresent())`）时恒抛出 `BizException(ORDER_STATUS_CONFLICT)`。
- **闭环状态**：第一时间上报协调者后，已由 **PR #157**（`fix(order): wire OrderPaidPointsConsumer for order-paid RocketMQ topic`）在 `origin/main` 完成生产消费接线并登记消费组 `order-paid-points`。本分支 rebase 后重启后端并注册 `order-paid-points` 消费组，重跑场景 7A 与 7B 均在 2 秒内完成退款回调并流转至 `REFUNDED`。

### 4.3 非阻塞体验观察（供后续迭代参考）

1. **开店引导页店铺预览链接域名**：在本地分离端口部署（`admin-web:18081`、`mall-h5:18082`）且未配置 `VITE_MALL_BASE_URL` 时，F18 向导右侧预览链接默认使用 `window.location.origin`（显示为管理后台端口）。生产同域或显式注入 `VITE_MALL_BASE_URL` 时不受影响。
2. **后台门店表单失败提示控制台日志**：当门店新增接口返回业务校验错（如行政区划未选全时返回 `行政区划编码无效`），页面正常弹出 Toast 提示，但未在调用侧吞掉被拒绝的 Promise 时可能在控制台留下 `ApiError` 记录；正常填报路径无任何控制台报错。

---

## 五、CI 自动化端到端方案建议（待主人审阅拍板）

针对 Issue #38 原定的「e2e 主流程纳入 CI」要求及补充约束（网页测试一律使用本地 `ego-lite` / `ego-browser`，禁用 Chrome / Playwright），提出如下分层方案供主人与架构师拍板：

1. **为何不建议在 GitHub Actions 无头 CI 中直接运行 `ego-browser`**：
   - `ego-lite`（`ego-browser`）为面向本机桌面人机协作的浏览器客户端，依赖本地桌面会话与本机安装的 `ego-lite` 运行时，不提供 Linux 无头 CI 镜像，强行在 CI 中替换回无头 Chrome / Playwright 又会违背「网页测试一律用 `ego-lite`、不使用 Chrome」的仓库硬约束。
2. **建议采用「线上 CI API 级集成验收 + 发版前本地 `ego-browser` 网页门禁」双层架构**：
   - **线上 CI（每次 PR / 推送 `main` 自动执行）**：
     - 保留后端单元测试 + ArchUnit（`backend`）、模拟服务单元测试（`mock-services`）、双端前端 `pnpm lint && pnpm test && pnpm build`（含 Vitest 组件渲染与核心状态机单测，覆盖 `OrderDetailPage`、`AfterSaleApply`、`ShipmentDialog`、`AfterSaleConfirmReceiptDialog`、`MerchantHome` 等核心页面）；
     - 结合 V1-QA-1 新增的 `V1AcceptanceBackendIntegrationTest`（本地完整 `./mvnw verify` + 定时/发版前 Nightly Workflow 跑 Testcontainers 真实 MySQL / Redis / RocketMQ 全链路 HTTP 验收），保障后端业务状态机、金额分摊、商户隔离与并发幂等零回归。
   - **发版前 / 重大里程碑本地门禁（本机 `ego-browser` 执行）**：
     - 在独立工作区使用隔离 Compose 栈一键拉起真实全栈（`backend + 4 个 mock-services + admin-web + mall-h5 + MySQL + Redis + RocketMQ`），使用 `ego-browser` 按本报告场景 1 / 2 / 3 / 4 / 7 清单完成真实双端 UI、支付回调、物流推进与 `0 console.error` 核验并留档截图。
3. **待拍板事项**：请主人确认是否采用上述「CI 保留组件单测 + API 集成验收、网页端到端走查归口本地 `ego-browser` 发版门禁」方案；若确认，将在后续里程碑中固化为标准化 `ego-browser` 回归脚本与发版检查清单。
