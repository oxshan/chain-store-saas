# 数据模型（v1）

> 状态：已定稿 v1.0（2026-12-15），由架构师设计 · 依据：[PRD-v1](../requirements/PRD-v1.md)、[技术选型](tech-selection.md)、[接口规范](api-conventions.md)
> 迁移脚本以本文为准；字段增删需同步修改本文。

## 0. 通用约定

| 项 | 约定 |
|---|---|
| 引擎 / 字符集 | InnoDB，`utf8mb4` / `utf8mb4_0900_ai_ci` |
| 主键 | `id BIGINT` 雪花 ID，非自增 |
| 商户隔离 | 商户业务表必带 `merchant_id BIGINT NOT NULL`，并作为所有业务索引的**第一列**；由多租户插件自动注入 |
| 公共列 | `created_at DATETIME(3)`、`updated_at DATETIME(3)`、`created_by BIGINT`、`updated_by BIGINT`、`deleted TINYINT(1) DEFAULT 0`（逻辑删除，仅配置类表使用；交易流水类表不删除） |
| 乐观锁 | 并发更新的表带 `version INT`（订单、库存、会员积分） |
| 金额 | `BIGINT`，单位分，列名以 `_amount` / `_price` 结尾 |
| 枚举 | `VARCHAR(32)` 存大写字符串，与接口一致 |
| 时间 | `DATETIME(3)`，应用层统一 `Asia/Shanghai` |
| JSON | MySQL `JSON` 类型，仅用于不参与查询的结构（规格、选项快照、规则档位） |
| 表名前缀 = 模块归属 | `plat_` 平台 · `auth_` 账号 · `store_` 门店 · `prd_` 商品 · `inv_` 库存 · `ord_` 订单 · `ful_` 履约 · `pay_` 支付 · `mbr_` 会员 · `mkt_` 营销 · `sys_` 通用。**模块只能读写自己前缀的表**（ArchUnit + 代码审查保证） |
| 外键 | 不建物理外键，靠应用层与索引保证 |

**多租户插件忽略清单（平台级表，无 merchant_id）**：`plat_*`、`auth_staff_account`、`auth_customer`、`auth_customer_address`、`sys_region`、`sys_sms_log`、`ful_logistics_company`、`pay_notify_log`。

下文表格省略公共列。`UK` = 唯一索引，`IDX` = 普通索引。

---

## M0 平台 / 商户（`plat_`，平台级）

**plat_admin** 平台管理员
| 列 | 类型 | 说明 |
|---|---|---|
| username | VARCHAR(64) | UK |
| password_hash | VARCHAR(100) | bcrypt |
| name | VARCHAR(64) | |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**plat_plan** 套餐
| 列 | 类型 | 说明 |
|---|---|---|
| name | VARCHAR(64) | |
| max_stores | INT | 门店 + 仓库总数上限 |
| max_products | INT | 商品数上限 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**plat_merchant_application** 入驻申请
| 列 | 类型 | 说明 |
|---|---|---|
| company_name | VARCHAR(128) | |
| license_no | VARCHAR(64) | 统一社会信用代码 |
| license_file_key | VARCHAR(255) | Bitiful 私有桶 key |
| contact_name / contact_phone | VARCHAR(64) / VARCHAR(20) | IDX(contact_phone) |
| shop_name | VARCHAR(64) | |
| business_mode | VARCHAR(32) | SINGLE / CHAIN |
| status | VARCHAR(32) | PENDING / APPROVED / REJECTED |
| reject_reason | VARCHAR(255) | |
| reviewed_by / reviewed_at | BIGINT / DATETIME(3) | |
| merchant_id | BIGINT | 审核通过后回填 |

**plat_merchant** 商户
| 列 | 类型 | 说明 |
|---|---|---|
| shop_code | VARCHAR(32) | UK，店铺入口 `/s/{shop_code}` |
| name | VARCHAR(64) | |
| logo_key | VARCHAR(255) | |
| business_mode | VARCHAR(32) | SINGLE / CHAIN |
| inventory_mode | VARCHAR(32) | SHARED / PER_STORE；单店固定 PER_STORE；开店初始化后不可改 |
| inventory_mode_locked | TINYINT(1) | 初始化完成后置 1 |
| express_enabled / pickup_enabled | TINYINT(1) | 履约方式开关 |
| plan_id | BIGINT | |
| plan_expire_at | DATETIME(3) | |
| status | VARCHAR(32) | ACTIVE / SUSPENDED |
| wx_sub_mchid | VARCHAR(32) | 微信子商户号（第一期由模拟服务分配） |
| application_id | BIGINT | |

**plat_merchant_setting** 商户配置（1:1，主键 = merchant_id）
| 列 | 类型 | 默认 |
|---|---|---|
| unpaid_cancel_minutes | INT | 15 |
| auto_confirm_days | INT | 7 |
| points_earn_per_yuan | INT | 1（每实付 1 元得 1 分） |
| points_per_yuan | INT | 100（100 积分抵 1 元） |
| points_max_deduct_ratio | INT | 50（积分最多抵实付的 50%） |

---

## M1 账号与权限（`auth_`）

**auth_staff_account** 员工账号（平台级，一个手机号可属于多个商户）
| 列 | 类型 | 说明 |
|---|---|---|
| phone | VARCHAR(20) | UK |
| password_hash | VARCHAR(100) | |
| name | VARCHAR(64) | |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**auth_merchant_staff** 商户员工
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | UK(merchant_id, account_id) |
| account_id | BIGINT | |
| role | VARCHAR(32) | OWNER / ADMIN / STORE_MANAGER / CLERK |
| all_locations | TINYINT(1) | OWNER/ADMIN 为 1 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**auth_staff_location** 员工可访问的库存点（all_locations=0 时生效）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, staff_id, location_id | BIGINT | UK(merchant_id, staff_id, location_id) |

**auth_customer** 顾客（平台级，R8）
| 列 | 类型 | 说明 |
|---|---|---|
| phone | VARCHAR(20) | UK |
| nickname | VARCHAR(64) | |
| avatar_key | VARCHAR(255) | |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**auth_customer_address** 收货地址（平台级，跨商户复用）
| 列 | 类型 | 说明 |
|---|---|---|
| customer_id | BIGINT | IDX |
| receiver_name / receiver_phone | VARCHAR(64) / VARCHAR(20) | |
| province_code / city_code / district_code | VARCHAR(12) | 关联 sys_region |
| detail | VARCHAR(255) | |
| is_default | TINYINT(1) | |

> 登录验证码、token 黑名单放 Redis，不建表。

---

## M2 门店与库存点（`store_`）

**store_location** 库存点（门店或仓库，R4）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status) |
| type | VARCHAR(32) | STORE / WAREHOUSE |
| is_hq_warehouse | TINYINT(1) | 共享库存模式下的总部仓，每商户至多 1 个 |
| name / code | VARCHAR(64) / VARCHAR(32) | UK(merchant_id, code) |
| province_code / city_code / district_code / address | | |
| lat / lng | DECIMAL(10,7) | 就近排序 |
| phone | VARCHAR(20) | |
| business_hours | JSON | `[{"weekday":1,"open":"09:00","close":"21:00"}]` |
| pickup_enabled | TINYINT(1) | 仓库固定 0 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**store_pickup_slot_rule** 自提时段规则
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id | BIGINT | IDX(merchant_id, location_id) |
| weekdays | VARCHAR(16) | `1,2,3,4,5,6,7` |
| start_time / end_time | TIME | 如 10:00–21:00 |
| slot_minutes | INT | 60 |
| capacity_per_slot | INT | 每时段接单上限 |

**store_pickup_blackout** 不可预约日期
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id | BIGINT | UK(merchant_id, location_id, blackout_date) |
| blackout_date | DATE | |
| reason | VARCHAR(128) | |

**store_pickup_slot_booking** 时段占用计数（防超约）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id | BIGINT | UK(merchant_id, location_id, slot_date, slot_start) |
| slot_date / slot_start | DATE / TIME | |
| capacity | INT | 生成时从规则快照 |
| booked | INT | `UPDATE ... SET booked=booked+1 WHERE booked<capacity` |

---

## M3 商品（`prd_`）

**prd_category**：merchant_id、parent_id（0 = 一级）、name、sort。IDX(merchant_id, parent_id)。

**prd_product** 商品
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status, category_id) |
| category_id | BIGINT | |
| title / subtitle | VARCHAR(128) / VARCHAR(255) | |
| main_image_key | VARCHAR(255) | |
| image_keys | JSON | 轮播图 |
| detail_html | MEDIUMTEXT | |
| fulfillment_type | VARCHAR(32) | EXPRESS_ONLY / PICKUP_ONLY / BOTH（R7） |
| presale_lead_minutes | INT | 提前预订时长，0 = 现货 |
| seven_day_return | TINYINT(1) | 七天无理由 |
| freight_template_id | BIGINT | 快递商品必填 |
| status | VARCHAR(32) | ON_SALE / OFF_SHELF |
| sort | INT | |

**prd_sku**
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, product_id | BIGINT | IDX(merchant_id, product_id) |
| spec_json | JSON | `{"尺寸":"6寸","口味":"海盐橘子"}` |
| spec_text | VARCHAR(255) | 展示用 |
| sku_code | VARCHAR(64) | |
| original_price / price | BIGINT | 分 |
| weight_grams | INT | 按重量计运费用 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**prd_option** 加购选项（蜡烛、生日牌文字）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, product_id | BIGINT | |
| name | VARCHAR(64) | |
| type | VARCHAR(32) | SELECT / TEXT |
| required | TINYINT(1) | |
| choices | JSON | `[{"label":"数字蜡烛","price":0}]`；TEXT 型含 `maxLength` |

**prd_location_product** 门店上下架（连锁 + 独立库存）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id, product_id | BIGINT | UK(merchant_id, location_id, product_id) |
| on_sale | TINYINT(1) | 无记录 = 跟随商品库 |

**prd_location_sku_price** 门店覆盖价（R3）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id, sku_id | BIGINT | UK(merchant_id, location_id, sku_id) |
| price | BIGINT | 无记录 = 用 prd_sku.price |

> 共享库存模式下不使用门店覆盖价与门店上下架（所有门店同价同货）。

---

## M4 库存（`inv_`）

**inv_sku_stock**
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id, sku_id | BIGINT | UK(merchant_id, location_id, sku_id) |
| available | INT | 可售；扣减：`UPDATE ... SET available=available-? WHERE available>=?` |
| warn_threshold | INT | 预警值 |
| version | INT | |

**inv_stock_ledger** 库存流水（不可删改）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id, sku_id | BIGINT | IDX(merchant_id, location_id, sku_id, created_at) |
| change_qty | INT | 正入负出 |
| balance_after | INT | |
| biz_type | VARCHAR(32) | ORDER_DEDUCT / ORDER_CANCEL_RETURN / REFUND_RETURN / MANUAL_IN / MANUAL_OUT |
| biz_no | VARCHAR(64) | 订单号 / 售后单号 / 手工单号；UK(merchant_id, biz_type, biz_no, sku_id) 保证幂等 |
| reason | VARCHAR(255) | |
| operator_id | BIGINT | |

---

## M5 订单（`ord_`）

**ord_cart_item** 购物车（每顾客每商户一份，门店共用）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, customer_id | BIGINT | IDX(merchant_id, customer_id) |
| product_id, sku_id | BIGINT | |
| options_json | JSON | 所选加购项 |
| options_hash | CHAR(32) | UK(merchant_id, customer_id, sku_id, options_hash) |
| qty | INT | |
| selected | TINYINT(1) | |

**ord_order** 订单
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status, created_at)、IDX(merchant_id, location_id, status) |
| order_no | CHAR(18) | UK |
| customer_id / member_id | BIGINT | IDX(merchant_id, customer_id, created_at) |
| location_id | BIGINT | 订单绑定的库存点（R4） |
| fulfillment_type | VARCHAR(32) | EXPRESS / PICKUP |
| status | VARCHAR(32) | PENDING_PAYMENT / PENDING_SHIPMENT / SHIPPED / PENDING_PICKUP / COMPLETED / CLOSED |
| goods_amount | BIGINT | 商品总价 |
| full_reduction_amount | BIGINT | 满减 |
| coupon_amount | BIGINT | 券 |
| points_used / points_amount | INT / BIGINT | 积分数 / 抵扣金额 |
| freight_amount | BIGINT | 运费 |
| pay_amount | BIGINT | 实付 = goods − 满减 − 券 − 积分 + 运费 |
| member_coupon_id / promotion_id | BIGINT | |
| receiver_name / receiver_phone / receiver_region / receiver_address | | 快递收货快照；receiver_region 为 JSON（省市区码 + 名称） |
| pickup_date / pickup_slot_start / pickup_slot_end | DATE / TIME / TIME | 自提时段 |
| expected_ship_date | DATE | 快递 + 预订商品 |
| buyer_remark | VARCHAR(255) | |
| auto_cancel_at / auto_confirm_at | DATETIME(3) | 延时消息兜底扫描用，IDX |
| paid_at / shipped_at / completed_at / closed_at | DATETIME(3) | |
| close_reason | VARCHAR(32) | TIMEOUT / BUYER_CANCEL / REFUNDED |
| version | INT | |

**ord_order_item**
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, order_id | BIGINT | IDX(merchant_id, order_id) |
| product_id, sku_id | BIGINT | |
| title / spec_text / image_key | | 下单快照 |
| options_json | JSON | 加购项快照（含生日牌文字） |
| unit_price | BIGINT | 下单时生效价（门店覆盖价或商品库价） |
| qty | INT | |
| total_amount | BIGINT | unit_price × qty |
| discount_share_amount | BIGINT | 分摊的满减 + 券 + 积分（退款按此计算） |
| refunded_qty | INT | |
| seven_day_return | TINYINT(1) | 快照 |

**ord_order_status_log**：merchant_id、order_id、from_status、to_status、operator_type（CUSTOMER / STAFF / SYSTEM）、operator_id、remark。

**ord_after_sale** 售后单
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status, created_at) |
| after_sale_no | CHAR(18) | UK |
| order_id / location_id | BIGINT | |
| type | VARCHAR(32) | REFUND_ONLY（未发货 / 未核销，免审）/ RETURN_REFUND（已发货，需审核） |
| status | VARCHAR(32) | PENDING_REVIEW / PENDING_RETURN / PENDING_RECEIVE / REFUNDING / REFUNDED / REJECTED / CANCELLED |
| reason / description | VARCHAR(64) / VARCHAR(500) | |
| refund_amount / refund_points | BIGINT / INT | |
| return_company_code / return_waybill_no | VARCHAR(32) / VARCHAR(64) | 顾客寄回 |
| reviewed_by / reviewed_at / reject_reason | | |
| refunded_at | DATETIME(3) | |

**ord_after_sale_item**：merchant_id、after_sale_id、order_item_id、qty、refund_amount。

---

## M6 履约（`ful_`）

**ful_pickup_code** 核销码（R5）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | UK(merchant_id, code) |
| order_id | BIGINT | UK |
| location_id | BIGINT | 只有该门店店员可核销 |
| code | CHAR(12) | 随机数字，C 端同时展示二维码 |
| status | VARCHAR(32) | UNUSED / USED / VOID（退款后作废） |
| verified_by / verified_at | BIGINT / DATETIME(3) | |

**ful_shipment** 包裹（支持分包）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, order_id | BIGINT | IDX(merchant_id, order_id) |
| package_seq | INT | 包裹 1、2… |
| company_code | VARCHAR(32) | 关联 ful_logistics_company |
| waybill_no | VARCHAR(64) | |
| shipped_by / shipped_at | BIGINT / DATETIME(3) | |

**ful_shipment_item**：merchant_id、shipment_id、order_item_id、qty。订单所有商品发完 → 订单 SHIPPED。

**ful_freight_template** 运费模板
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| name | VARCHAR(64) | |
| charge_type | VARCHAR(32) | BY_PIECE / BY_WEIGHT |
| free_threshold_amount | BIGINT | 满额包邮，0 = 不包邮 |

**ful_freight_rule**
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, template_id | BIGINT | |
| region_codes | JSON | 省级编码列表；`is_default=1` 的规则适用其余地区 |
| is_default | TINYINT(1) | |
| first_unit / first_fee | INT / BIGINT | 首件（件）或首重（克） |
| additional_unit / additional_fee | INT / BIGINT | 续件 / 续重 |
| deliverable | TINYINT(1) | 0 = 该地区不配送 |

**ful_logistics_company**（平台级字典）：code（UK）、name、sort、enabled。

---

## M7 支付（`pay_`）

**pay_payment** 支付单
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| pay_no | CHAR(20) | UK，发给渠道的商户订单号 |
| order_id | BIGINT | IDX(merchant_id, order_id) |
| channel | VARCHAR(32) | WECHAT_MOCK（以后 WECHAT_PARTNER） |
| sub_mchid | VARCHAR(32) | 收款子商户 |
| amount | BIGINT | |
| status | VARCHAR(32) | CREATED / SUCCESS / FAILED / CLOSED |
| prepay_id / channel_trade_no | VARCHAR(64) | |
| expire_at / paid_at | DATETIME(3) | |

**pay_refund** 退款单
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| refund_no | CHAR(20) | UK |
| payment_id / after_sale_id | BIGINT | |
| amount | BIGINT | |
| status | VARCHAR(32) | PROCESSING / SUCCESS / FAILED |
| channel_refund_no | VARCHAR(64) | |
| refunded_at | DATETIME(3) | |

**pay_notify_log** 回调日志（平台级）：channel、notify_type（PAYMENT / REFUND）、biz_no、raw_body（TEXT）、signature_valid、process_result、created_at。IDX(biz_no)。

---

## M7b 短信（`sys_`，平台级）

**sys_sms_log**：phone、scene（LOGIN / …）、content_masked、provider（MOCK）、status、created_at。IDX(phone, created_at)。频控计数放 Redis。

---

## M8 会员（`mbr_`）

**mbr_member**（R6）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, customer_id | BIGINT | UK(merchant_id, customer_id) |
| points_balance | INT | |
| total_paid_amount | BIGINT | 累计实付 |
| order_count | INT | |
| joined_at / last_order_at | DATETIME(3) | |
| version | INT | |

**mbr_points_ledger** 积分流水（不可删改）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, member_id | BIGINT | IDX(merchant_id, member_id, created_at) |
| change_points / balance_after | INT | |
| biz_type | VARCHAR(32) | EARN / USE / USE_RETURN / EARN_REVOKE / ADJUST |
| biz_no | VARCHAR(64) | UK(merchant_id, biz_type, biz_no) 保证幂等 |
| remark / operator_id | | ADJUST 必填 remark |

---

## M9 营销（`mkt_`）

**mkt_coupon_template** 券模板
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status) |
| name | VARCHAR(64) | |
| type | VARCHAR(32) | AMOUNT_OFF（满减券）/ DISCOUNT（折扣券） |
| threshold_amount | BIGINT | 使用门槛，0 = 无门槛 |
| discount_amount | BIGINT | 满减券面额 |
| discount_rate | INT | 折扣券：85 = 8.5 折 |
| max_discount_amount | BIGINT | 折扣券封顶 |
| store_scope / product_scope | VARCHAR(32) | ALL / SPECIFIED |
| valid_type | VARCHAR(32) | FIXED（起止时间）/ RELATIVE（领取后 N 天） |
| valid_start / valid_end / valid_days | | |
| total_qty / issued_qty | INT | `issued_qty < total_qty` 条件更新防超发 |
| per_customer_limit | INT | |
| status | VARCHAR(32) | ACTIVE / STOPPED |

**mkt_coupon_scope**：merchant_id、template_id、scope_type（STORE / PRODUCT）、target_id。UK(merchant_id, template_id, scope_type, target_id)。

**mkt_member_coupon** 用户券
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, customer_id, status) |
| template_id / customer_id / member_id | BIGINT | |
| status | VARCHAR(32) | UNUSED / LOCKED（下单未支付）/ USED / EXPIRED |
| valid_start / valid_end | DATETIME(3) | |
| order_id / used_at | BIGINT / DATETIME(3) | |

**mkt_full_reduction** 满减活动
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| name | VARCHAR(64) | |
| tiers | JSON | `[{"threshold":20000,"reduce":2000}]`，取满足的最高档 |
| store_scope / product_scope | VARCHAR(32) | ALL / SPECIFIED |
| start_at / end_at | DATETIME(3) | |
| status | VARCHAR(32) | ACTIVE / STOPPED |

**mkt_full_reduction_scope**：同 mkt_coupon_scope 结构。

> 规则：同一商品同一时间只参与一个满减活动；一单最多一张券（PRD 4.1）。

---

## 通用（`sys_`）

**sys_region**（平台级）：code（PK）、parent_code、name、level（1 省 / 2 市 / 3 区）。初始化数据用国家统计局行政区划。

**sys_audit_log**：merchant_id（平台操作为 NULL）、actor_type（PLATFORM / STAFF / CUSTOMER / SYSTEM）、actor_id、action、target_type、target_id、detail（JSON）、ip、created_at。IDX(merchant_id, target_type, target_id)。PRD 第 6 节列出的操作必须记录。

**sys_mq_outbox** 本地消息表（与业务同事务写入，投递 RocketMQ 后标记）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | 可空 |
| topic / tag / msg_key | VARCHAR(64) | msg_key UK |
| payload | JSON | |
| deliver_at | DATETIME(3) | 延时消息的期望投递时间 |
| status | VARCHAR(32) | PENDING / SENT / FAILED |
| retry_count | INT | |

---

## 关键流程与表的关系

**下单（一个事务）**：校验商品与门店上下架 → 计价（满减 → 券 → 积分 → 运费）→ `inv_sku_stock` 条件扣减 + 写 `inv_stock_ledger` → 自提占用 `store_pickup_slot_booking` → 券置 LOCKED → 积分扣减写 `mbr_points_ledger(USE)` → 写 `ord_order` / `ord_order_item` → 写 `sys_mq_outbox`（超时取消延时消息）。

**支付成功回调（幂等，按 pay_no）**：`pay_payment` → SUCCESS → 订单 → PENDING_SHIPMENT / PENDING_PICKUP → 券 USED → 自提生成 `ful_pickup_code` → outbox：积分发放、自动确认收货（发货后再写）。

**超时取消**：订单 CLOSED(TIMEOUT) → 库存回补（ORDER_CANCEL_RETURN）→ 时段 booked−1 → 券回 UNUSED → 积分退回（USE_RETURN）。

**退款成功**：库存回补（REFUND_RETURN）→ 撤回已发放积分（EARN_REVOKE）、退回抵扣积分（USE_RETURN）→ 核销码 VOID → 订单按是否全部退完 → CLOSED(REFUNDED)。
