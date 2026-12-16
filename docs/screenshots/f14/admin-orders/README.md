# F14-4 商户后台（`admin-web`）订单列表、详情分包发货与 PC 自提核销视觉验收截图

以下脱敏截图均使用 `ego-browser`（ego-lite）在 1440×920 桌面视口下，基于本地隔离脱敏夹具联调真实 `admin-web` 应用截取：

| 截图 | 页面 / 状态 | 验收要点 |
| --- | --- | --- |
| [08-order-list.png](./08-order-list.png) | `08 订单列表` | 7 个状态 Tab、多维筛选栏（订单号、买家手机号、履约方式、门店、下单日期范围、逾期未自提开关）、部分发货/超期未取标签与快捷发货/去核销入口、分页器 |
| [09-order-detail.png](./09-order-detail.png) | `09 订单详情`（头部与核心信息） | 状态进度条、收货与配送信息、金额与优惠/积分拆解、卖家备注内联编辑保存 |
| [09a-order-detail-shipments.png](./09a-order-detail-shipments.png) | `09 订单详情`（多包裹与商品明细） | 已发包裹列表（含签收绿标与疑难件红标高亮）、商品明细表（购买数量 / 已发数量 / 剩余可发数量）、继续分包发货入口 |
| [09b-partial-shipment-dialog.png](./09b-partial-shipment-dialog.png) | `09b 分包发货弹窗` | 仅展示剩余可发商品并限制发货数量上限防超发、启用快递公司下拉、运单号输入与幂等提交 |
| [10-pickup-verify-preview.png](./10-pickup-verify-preview.png) | `10 自提核销`（非预约时段弱提示预览） | 12 位核销码输入自动查询、黄色弱提示横幅（非预约时段不拦截核销）、订单商品预览与确认核销按钮、核销记录筛选 |
| [10b-pickup-verify-success.png](./10b-pickup-verify-success.png) | `10b 自提核销`（核销成功与记录刷新） | 确认核销成功绿色反馈、详情跳转与继续核销入口、下方核销记录实时刷新 |
