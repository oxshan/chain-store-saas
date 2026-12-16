# F11 未支付取消与建单约定

建单在锁券的同一事务内把优惠明细写到 SHOP 的 `promotion_detail`，取消只读这份快照。示例金额单位为分。

```json
{
  "fullReductions": [{"activityId": "90000000000000001", "discountAmount": 200}],
  "fullReductionAmount": 200,
  "memberCouponId": "90000000000000002",
  "couponAmount": 100
}
```

- `fullReductions` 保留每个命中活动的 ID 和金额。`fullReductionAmount` 与 `couponAmount` 之和为 SHOP 的 `promotion_amount`。
- `memberCouponId` 是 `MemberCouponApi.lock` 所用的会员券实例 ID。建单写正整数的十进制字符串，读取也支持 JSON 整数。即使券抵扣为零，已锁券仍要写 ID。
- 无券时 `memberCouponId` 为 `null` 或省略，`couponAmount` 为 0。没有任何优惠时也可将整个字段置为 SQL NULL。取消时无券跳过解锁，正券金额缺少 ID 或 ID 非法则整体回滚。
- 取消与支付在事务中先用 `selectPayOrderByIdForUpdate` 锁定同一个 PAY，再按 ITEM、SHOP、PAY 的顺序做带原状态和版本的条件更新。每张 SHOP 用原 `location_id` 和 ITEM 的 `sku_id` 汇总回补，库存、预约和积分沿用 SHOP 单号，券沿用 SHOP 主键。
