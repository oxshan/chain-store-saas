# F16-2 双端订单详情包裹物流轨迹与异常高亮视觉验收截图

所有截图均使用 `ego-browser` CLI 在脱敏预览数据下采集，无真实用户信息。

## 1. 商户后台 `admin-web` 订单详情包裹轨迹

- [`admin-order-detail-tracking.png`](./admin-order-detail-tracking.png)：包裹 1（顺丰冷链，已签收绿色标签与绿色签收时间）展开完整倒序时间线与「刷新最新轨迹」按钮；下方包裹 2（京东快递）以红色异常卡片与「物流异常 / 退回」徽章高亮。
- [`admin-order-detail-tracking-abnormal.png`](./admin-order-detail-tracking-abnormal.png)：包裹 1 收起态与包裹 2（退回异常件）完整倒序轨迹时间线（含节点状态标签、地区、最新异常节点红字高亮及刷新按钮）。

## 2. C 端 `mall-h5` 快递订单详情多包裹轨迹（390×844 移动视口）

- [`mall-order-detail-tracking-top.png`](./mall-order-detail-tracking-top.png)：多包裹独立展开态，包裹 1 已签收绿色横条 + 品牌色高亮最新节点 + 「刷新轨迹」按钮，包裹 2 红色「异常 · 退回」警示徽章与异常提示条。
- [`mall-order-detail-tracking-abnormal.png`](./mall-order-detail-tracking-abnormal.png)：包裹 2（异常退回件）展开完整垂直时间线，最新异常节点警示色高亮。
