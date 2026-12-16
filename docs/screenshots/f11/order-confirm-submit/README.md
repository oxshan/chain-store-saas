# F11 H5 确认订单建单防重验证记录

2026-12-16，分支 `feature/h5-order-confirm-submit`（基线 `origin/main` `5ea74cf`，含 `#79`、`#82`、`#85` 正式建单接口）。所有网页走查与截图均使用 ego-lite 浏览器（`ego-browser` CLI）完成，测试数据均为合成数据，验证完成后已清理所有隔离容器、进程与浏览器登录态。

---

## 一、HTTP 夹具场景验证（ego-lite + 本地夹具服务）

通过本地独立端口 HTTP 夹具服务驱动真实 `mall-h5` 页面，覆盖异常态与边界态：

| 场景 | 验证要点 | 结果 | 脱敏截图 |
|---|---|---|---|
| 购物车结算 + 换地址 + 连点防重 + 服务端最终金额 | 切换地址触发重报价（¥15.00 → ¥18.00），快速连续点击两次「提交订单」仅发出 1 次 `POST /orders`；服务端返回最终金额 ¥18.99，收据页按服务端金额与北京时间支付截止展示，无支付按钮 | 通过（`calls=1`） | [fixture-cart-created.png](fixture-cart-created.png) |
| 立即购买 + 自提 + 同商户切店 + 选券 + 积分 + 零元 `PAID` | 从商品详情选加购项（少冰）进入确认页，切换自提并同商户切换门店（静安旗舰店 → 徐汇分店），叠加满10减5券与 500 积分后实付 ¥0.00，提交后进入「零元订单已支付」 | 通过（`calls=1`，`status=PAID`） | [fixture-direct-paid.png](fixture-direct-paid.png) |
| `103002` 结果未确认锁定 + 原幂等键同参显式重试 | 首次提交命中 `103002`，`<fieldset>` 保持 `disabled` 与 `inert` 锁定表单，底部显示「下单结果未确认，请核对订单或按原信息重试」及「按原信息重试」按钮；显式重试复用完全相同的 `Idempotency-Key` 与请求体并建单成功 | 通过（`calls=2`，`sameKey=true`，`sameBody=true`） | [fixture-unknown-locked.png](fixture-unknown-locked.png) |
| `162002` 明确业务拒绝 + 解锁重报价 + 新键建单 | 首次提交被 `162002` 拒绝，表单解锁并展示「重新报价」；点击重新报价更新实付（¥15.00 → ¥17.00）后再次提交，生成新 `Idempotency-Key` 并按新金额建单成功 | 通过（`calls=2`，`newKey=true`，`1500 → 1700`） | [fixture-rejected-requote.png](fixture-rejected-requote.png) |

---

## 二、隔离 dev 环境真实 `POST /orders` 复验（ego-lite + 真实后端）

独立拉起隔离 MySQL 8.4（`127.0.0.1:13306`）、Redis 7.4（`127.0.0.1:16379`）、`mock-sms`（`127.0.0.1:18092`）与本仓 `5ea74cf` 构建的 Spring Boot `dev` 后端（`127.0.0.1:18180`），通过真实接口写入合成商户（共享库存两门店）、商品、运费模板、自提时段、优惠券与合成顾客（未触碰共享环境，未拦截或篡改任何接口响应）。

| 场景 | 真实接口与落库核验 | 结果 | 脱敏截图 |
|---|---|---|---|
| 购物车结算（快递配送） | 进入确认页真实预览（商品 ¥20.00 + 运费 ¥6.00 = 实付 ¥26.00）；提交真实 `POST /api/mall/v1/{shopCode}/orders` 生成三级订单 `202612162113190000`（PAY）/ `...0001`（SHOP）/ `...0002`（ITEM），`status=CREATED`、`pay_amount=2600`、`expired_at=2026-12-16 21:28:19.233`，且购物车条目已清空（`ord_cart_item` 剩余 0 行） | 通过 | [dev-express-confirm.png](dev-express-confirm.png)、[dev-cart-created.png](dev-cart-created.png) |
| 立即购买（到店自提 + 切店 + 5 元券零元单） | 商品详情进入确认页，切换自提并切换至徐汇演示店，选中「联调立减5元券」后实付 ¥0.00，选定预约时段后提交真实 `POST /api/mall/v1/{shopCode}/orders` 生成三级订单 `202612162113380000`（PAY）/ `...0001`（SHOP）/ `...0002`（ITEM），`status=PAID`、`goods_amount=500`、`promotion_amount=500`、`pay_amount=0`、`expired_at=NULL`，页面展示「零元订单已支付」 | 通过 | [dev-direct-zero-paid.png](dev-direct-zero-paid.png) |

验证结束后已关闭 ego-lite 任务空间、清理浏览器登录态与门店缓存，并停止删除全部隔离容器与进程。
