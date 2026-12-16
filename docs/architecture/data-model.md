# 数据模型（v1）

> 状态：v1.3（2026-12-15，加入物流轨迹）：主人审核通过实体命名；商品改为复制模式，加入总分关系，订单改为三级单表；架构师自审补漏（见文末「自审记录」） · 依据：[PRD-v1](../requirements/PRD-v1.md)、[技术选型](tech-selection.md)、[接口规范](api-conventions.md)
> 迁移脚本以本文为准；字段增删需同步修改本文。

## 0. 通用约定

**数据库与存储**
| 名称 | 类型 | 用途 |
|---|---|---|
| `chain_store` | MySQL 8 主库 | 全部业务表 |
| `mock_wechatpay` | MySQL 8（同实例独立库） | 微信支付模拟服务 |
| `mock_sms` | MySQL 8（同实例独立库） | 短信模拟服务 |
| `mock_logistics` | MySQL 8（同实例独立库） | 物流模拟服务（运单、订阅、轨迹、推送记录） |
| `mock_map` | MySQL 8（同实例独立库） | 地图模拟服务（省市区中心点、测试 POI、调用记录） |
| Redis | 缓存 | 验证码、幂等键、token 黑名单、分布式锁、商品缓存 |
| RocketMQ | 消息 | 延时消息、领域事件、商品同步 |
| Bitiful | 对象存储 | `public` 桶（商品图）、`private` 桶（营业执照） |

**命名**：表名 `模块前缀_实体名`（snake_case 单数）；Java 实体类去前缀转 PascalCase；**纯关联关系表统一以 `_relation` 结尾**；主单明细（带数量、金额）用 `_item`；业务单号 `xxx_no`；状态 `status`。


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
| 表名前缀 = 模块归属 | `plat_` 平台 · `auth_` 账号 · `store_` 门店 · `mall_` 店铺装修 · `prd_` 商品 · `inv_` 库存 · `ord_` 订单 · `ful_` 履约 · `pay_` 支付 · `mbr_` 会员 · `mkt_` 营销 · `sys_` 通用。**模块只能读写自己前缀的表**（ArchUnit + 代码审查保证） |
| 外键 | 不建物理外键，靠应用层与索引保证 |

**多租户插件忽略清单（平台级表，无 merchant_id）**：`plat_*`、`auth_staff_account`、`auth_customer`、`auth_customer_address`、`sys_region`、`sys_sms_log`、`sys_notification_log`、`ful_logistics_company`、`ful_track_notify_log`、`pay_notify_log`。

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
| after_sale_days | INT | 7（确认收货 / 核销后可申请售后的天数；到期订单 RECEIVED → COMPLETED） |
| pickup_overdue_days | INT | 0（超过取货日期多少天后标记"超期未取"） |
| signed_auto_confirm_days | INT | 3（全部包裹签收后多少天自动确认收货） |

---

## M1 账号与权限（`auth_`）

**auth_staff_account** 员工账号（平台级，一个手机号可属于多个商户）
| 列 | 类型 | 说明 |
|---|---|---|
| phone | VARCHAR(20) | UK |
| password_hash | VARCHAR(100) | 可空：NULL = 尚未设置密码（入驻审核通过时创建的老板账号，首次由短信验证码登录后设置，见 F2） |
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

**auth_staff_location_relation** 员工可访问的库存点（all_locations=0 时生效）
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
| province_code / city_code / district_code | VARCHAR(12) | 关联 sys_region；district_code 可空（东莞、中山、儋州等不设区的市只到市一级） |
| detail | VARCHAR(255) | |
| is_default | TINYINT(1) | |

> 登录验证码、token 黑名单放 Redis，不建表。

---

## M2 门店与库存点（`store_`）

**store_location** 库存点（门店或仓库，R4）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status) |
| type | VARCHAR(32) | STORE / WAREHOUSE（第一期仓库仅用作共享库存模式的总部仓，不对顾客开放） |
| is_hq_warehouse | TINYINT(1) | 共享库存模式下的总部仓，每商户恰好 1 个；独立库存模式不使用 |
| name / code | VARCHAR(64) / VARCHAR(32) | UK(merchant_id, code) |
| province_code / city_code / district_code / address | | |
| lat / lng | DECIMAL(10,7) | 就近排序 |
| phone | VARCHAR(20) | |
| business_hours | JSON | `[{"weekday":1,"open":"09:00","close":"21:00"}]` |
| pickup_enabled | TINYINT(1) | 仓库固定 0 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**store_branch_relation** 总分关系（组织层：总部 ↔ 分店）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | 商户即总部 |
| branch_id | BIGINT | 分店（store_location，type=STORE 或 WAREHOUSE）；UK(merchant_id, branch_id) |
| parent_id | BIGINT | 上级节点，0 = 直属总部（预留区域层级） |
| path | VARCHAR(255) | 祖先路径，如 `/0/`，便于按区域查询 |
| relation_type | VARCHAR(32) | DIRECT（直营）/ FRANCHISE（加盟，第一期仅直营） |
| product_sync_mode | VARCHAR(32) | AUTO（总部更新自动同步）/ MANUAL（门店确认后同步） |
| status | VARCHAR(32) | ACTIVE / DETACHED |
| joined_at | DATETIME(3) | |

> 新建门店时同时写入总分关系；单店商户自动建一条。员工权限、商品下发、报表汇总都基于此表。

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

**store_pickup_slot_reservation** 时段预约记录（保证按订单号幂等）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | UK(merchant_id, biz_no) |
| location_id / slot_date / slot_start | BIGINT / DATE / TIME | |
| biz_no | VARCHAR(64) | 订单号 |
| status | VARCHAR(16) | RESERVED / RELEASED；reserve 时插入并 booked+1，release 时置 RELEASED 并 booked−1，重复调用无副作用 |

---

## M3 商品（`prd_`）——复制模式

**模式说明**：商户总部维护**总部商品库**；总部把商品**下发**到分店时，为每个分店复制一份**门店商品副本**（`prd_product` / `prd_sku` 同表存储，`owner_type` 区分）。总部修改商品后，按同步策略把变更**同步**到各副本。门店可修改同步策略允许的字段，修改过的字段记为"已覆盖"，后续同步不覆盖（总部选择"强制覆盖"除外）。
- **单店商户**：同样有总部商品库和唯一分店，新建商品自动下发、全字段同步，界面不展示下发 / 同步概念。
- **共享库存模式**：所有门店同价同货，C 端直接使用总部商品，**不生成副本**；库存记在总部仓。
- **独立库存模式**：C 端与订单使用门店副本，库存按副本 SKU 记账。

**prd_category**：merchant_id、parent_id（0 = 一级）、name、sort。IDX(merchant_id, parent_id)。分类属于商户，总部与门店共用。

**prd_product** 商品（总部商品 + 门店副本）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, owner_type, location_id, status, category_id) |
| owner_type | VARCHAR(32) | HQ（总部商品）/ BRANCH（门店副本） |
| location_id | BIGINT | HQ 为 0；BRANCH 为所属分店 |
| source_product_id | BIGINT | BRANCH 指向总部商品；HQ 为 0。UK(merchant_id, location_id, source_product_id)（BRANCH） |
| category_id | BIGINT | |
| title / subtitle | VARCHAR(128) / VARCHAR(255) | |
| main_image_key | VARCHAR(255) | |
| image_keys | JSON | 轮播图 |
| detail_html | MEDIUMTEXT | |
| fulfillment_type | VARCHAR(32) | EXPRESS_ONLY / PICKUP_ONLY / BOTH（R7） |
| presale_lead_minutes | INT | 提前预订时长，0 = 现货 |
| seven_day_return | TINYINT(1) | 七天无理由 |
| freight_template_id | BIGINT | 快递商品必填 |
| status | VARCHAR(32) | ON_SALE / OFF_SHELF；门店副本的上下架即本字段 |
| sort | INT | |
| content_version | INT | HQ：每次内容变更 +1，同步比对用 |

**prd_sku**（总部 SKU + 门店副本 SKU）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, product_id | BIGINT | IDX(merchant_id, product_id) |
| owner_type / location_id | | 同 prd_product |
| source_sku_id | BIGINT | BRANCH 指向总部 SKU。UK(merchant_id, location_id, source_sku_id)（BRANCH） |
| spec_json | JSON | `{"尺寸":"6寸","口味":"海盐橘子"}` |
| spec_text | VARCHAR(255) | 展示用 |
| sku_code | VARCHAR(64) | |
| original_price / price | BIGINT | 分；门店副本的门店售价即本字段 |
| weight_grams | INT | 按重量计运费用 |
| status | VARCHAR(32) | ACTIVE / DISABLED |

**prd_option** 加购选项（蜡烛、生日牌文字）：merchant_id、product_id（总部商品或副本均可）、name、type（SELECT / TEXT）、required、choices（JSON）、source_option_id（副本指向总部）。

**prd_product_relation** 总部商品 ↔ 门店副本（商品层总分关系）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| hq_product_id | BIGINT | UK(merchant_id, hq_product_id, location_id) |
| location_id | BIGINT | 分店 |
| branch_product_id | BIGINT | 副本 |
| synced_version | INT | 副本已同步到的总部 content_version |
| sync_status | VARCHAR(32) | SYNCED / PENDING / FAILED |
| overridden_fields | JSON | 门店改过的字段，如 `["price","title"]`；SKU 级覆盖记为 `"sku:<hq_sku_id>:price"` |
| last_synced_at | DATETIME(3) | |
| fail_reason | VARCHAR(255) | |

**prd_sync_policy** 同步字段策略（每商户一份，主键 merchant_id）
| 列 | 类型 | 说明 |
|---|---|---|
| branch_editable_fields | JSON | 门店可改字段，默认 `["price","status"]`（门店价、上下架）；可选加入 `title`、`main_image_key`、`detail_html` 等 |
| auto_distribute_new | TINYINT(1) | 新建总部商品是否自动下发到全部分店；单店商户固定 1 |

**prd_sync_task** 同步任务（一次下发或一次更新同步 = 一个任务）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, created_at) |
| task_type | VARCHAR(32) | DISTRIBUTE（下发）/ UPDATE（更新同步）/ FORCE_OVERWRITE（强制覆盖）/ WITHDRAW（总部删除或停止下发） |
| hq_product_ids | JSON | |
| location_ids | JSON | 目标分店 |
| status | VARCHAR(32) | PENDING / RUNNING / SUCCESS / PARTIAL_FAILED / FAILED |
| total / success / failed | INT | |
| operator_id | BIGINT | |
| finished_at | DATETIME(3) | |

**同步规则**
- 总部控制上架：总部商品下架时所有副本强制下架；总部商品上架时副本按自己的 status。门店只能在总部上架的前提下自行上下架。
- 套餐商品数上限只统计总部商品，不统计副本。
- 下发：为目标分店复制 prd_product / prd_sku / prd_option，写 prd_product_relation；分店库存初始化为 0（`inv_sku_stock`）。
- 更新：总部保存 → `content_version + 1` → 写 outbox 发 RocketMQ → 消费者逐个副本合并：不在 `overridden_fields` 的字段用总部值覆盖；总部新增 SKU 时副本补建（库存 0），总部停用 SKU 时副本同步停用。
- 门店修改副本：只能改 `branch_editable_fields` 内的字段，修改后把字段写入 `overridden_fields`；"恢复跟随总部"即移出该字段并立即同步。
- 消费者幂等：按 (hq_product_id, location_id, content_version) 去重；失败重试 3 次后记 FAILED，后台可手动重试。

---

## M4 库存（`inv_`）

**inv_sku_stock**
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, location_id, sku_id | BIGINT | UK(merchant_id, location_id, sku_id)；独立库存模式 sku_id 为门店副本 SKU，共享库存模式为总部 SKU（location 为总部仓） |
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

## M5 订单（`ord_`）——三级订单，单表

参考 `rs_trade_service_order` 的模型：**支付级 → 店铺级 → 商品级** 三级订单存于**同一张表 `ord_order`**，用 `level` 区分、`parent_order_id` 串联。
- **支付级（PAY）**：一次付款一条，`pay_payment` 关联它。
- **店铺级（SHOP）**：每个"商户 × 库存点 × 履约方式"一条，是商家处理、发货、核销、售后的主体；第一期一次下单只有一条店铺单，智能分仓上线后一张支付单可挂多张店铺单。
- **商品级（ITEM）**：每个 SKU 一行，有自己的状态，支持部分发货、部分退款。

**ord_cart_item** 购物车（每顾客每商户一份，门店共用）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, customer_id | BIGINT | IDX(merchant_id, customer_id) |
| hq_product_id, hq_sku_id | BIGINT | **存总部商品 / SKU**；结算时按当前门店解析为副本 |
| options_json | JSON | 所选加购项 |
| options_hash | CHAR(32) | UK(merchant_id, customer_id, hq_sku_id, options_hash) |
| qty | INT | |
| selected | TINYINT(1) | |

**ord_order** 订单（三级同表）
| 列 | 类型 | 适用级别 | 说明 |
|---|---|---|---|
| merchant_id | BIGINT | 全部 | IDX(merchant_id, level, status, created_at)、IDX(merchant_id, level, location_id, status) |
| order_no | CHAR(18) | 全部 | UK；三级各有单号 |
| level | VARCHAR(16) | 全部 | PAY / SHOP / ITEM |
| parent_order_id | BIGINT | SHOP、ITEM | SHOP → PAY，ITEM → SHOP；IDX(merchant_id, parent_order_id) |
| pay_order_id | BIGINT | SHOP、ITEM | 冗余支付单 ID，便于一次查全 |
| customer_id / member_id | BIGINT | 全部 | IDX(merchant_id, customer_id, level, created_at) |
| location_id | BIGINT | SHOP、ITEM | 扣库存的库存点（R4）；共享库存模式为总部仓 |
| pickup_location_id | BIGINT | SHOP | 自提门店；独立库存模式等于 location_id，共享库存模式为顾客所选门店（与扣库存的总部仓不同）；核销码、时段占用都按它 |
| fulfillment_type | VARCHAR(32) | SHOP、ITEM | EXPRESS / PICKUP |
| product_id / sku_id | BIGINT | ITEM | 实际售卖的商品 / SKU（独立库存为门店副本，共享库存为总部商品） |
| hq_product_id / hq_sku_id | BIGINT | ITEM | 对应总部商品，统计与营销范围用 |
| snapshot_id | BIGINT | ITEM | → ord_item_snapshot |
| quantity | INT | 全部 | ITEM：件数；SHOP / PAY：下级合计 |
| goods_amount | BIGINT | 全部 | ITEM：单价 × 件数；上级为合计 |
| promotion_amount | BIGINT | 全部 | 满减 + 券；ITEM 为分摊值 |
| points_used / points_amount | INT / BIGINT | 全部 | ITEM 为分摊值 |
| freight_amount | BIGINT | SHOP、PAY | 运费 |
| pay_amount | BIGINT | 全部 | 实付；ITEM 为分摊后实付（退款按此计算） |
| promotion_detail | JSON | SHOP | 满减活动 ID、券 ID 与各自金额 |
| status | VARCHAR(32) | 全部 | CREATED / PAID / SHIPPED / RECEIVED / COMPLETED / CANCELED / CLOSED |
| status_ex | VARCHAR(32) | SHOP、ITEM | 扩展状态：PARTIAL_SHIPPED（部分发货）/ PICKUP_OVERDUE（超期未取）等 |
| reverse_status | VARCHAR(32) | SHOP、ITEM | 逆向状态：NONE / IN_PROGRESS / PARTIAL_REFUNDED / REFUNDED |
| refunded_quantity / refunded_amount | INT / BIGINT | ITEM | 已退件数 / 金额 |
| expired_at | DATETIME(3) | PAY、SHOP | **当前状态的超时时刻**：CREATED 为自动取消时刻，SHIPPED 为自动确认收货时刻，RECEIVED 为售后期结束时刻；兜底扫描 IDX(level, status, expired_at) |
| pickup_date / pickup_slot_start / pickup_slot_end | DATE / TIME / TIME | SHOP | 自提时段 |
| expected_ship_date | DATE | SHOP | 快递 + 预订商品 |
| buyer_remark / seller_remark | VARCHAR(255) | SHOP | |
| pay_time / ship_time / receive_time / complete_time / cancel_time | DATETIME(3) | 按级别 | |
| receive_type | VARCHAR(32) | SHOP、ITEM | BUYER（买家确认）/ EXPRESS_SIGNED（签收后自动）/ AUTO_TIMEOUT（发货后超时自动）/ PICKUP_VERIFY（核销） |
| cancel_reason | VARCHAR(64) | 全部 | TIMEOUT / BUYER_CANCEL / REFUNDED |
| visible | TINYINT(1) | PAY、SHOP | 买家删除订单后置 0 |
| platform_type / source | VARCHAR(32) / VARCHAR(64) | PAY | H5 / MINI_PROGRAM；来源追踪 |
| extra | JSON | 全部 | 扩展信息 |
| version | INT | 全部 | 乐观锁 |

**状态约定**
- 快递：CREATED → PAID（待发货）→ SHIPPED → RECEIVED → COMPLETED（收货后售后期结束）。
- 自提：CREATED → PAID（待自提）→ RECEIVED（核销，receive_type=PICKUP_VERIFY）→ COMPLETED。
- 未支付超时 / 买家取消 → CANCELED；全部退款 → CLOSED。
- RECEIVED 的 expired_at = 收货 / 核销时间 + `after_sale_days`，到期自动 COMPLETED；COMPLETED 后不能再发起售后。
- 实付为 0（被优惠全部抵扣）时跳过支付，下单即 PAID。
- 状态在 ITEM 上变化，由 ITEM 汇总出 SHOP，再由 SHOP 汇总出 PAY（例：部分 ITEM 已发货 → SHOP 仍为 PAID，status_ex=PARTIAL_SHIPPED）。
- 级别不变量（应用层与测试保证）：SHOP 金额 = 下属 ITEM 合计 + 运费；PAY 金额 = 下属 SHOP 合计。
- **单表纪律**：所有查询必须带 `level` 条件。订单模块的 Mapper 只暴露按级别区分的方法（如 `findShopOrders`），不提供不带 level 的通用查询；测试覆盖。
- **单号**：三级各有 18 位单号，序列号用 Redis 全局自增（不按实例），保证多实例下不重复。

**ord_item_snapshot** 商品快照（参考 ItemOrderEx + Snapshot）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| md5 | CHAR(32) | 快照内容摘要；UK(merchant_id, md5) 去重，相同内容多单共用 |
| title / image_key / spec_text | | |
| spec_json / options_json | JSON | 规格、加购项（含生日牌文字） |
| original_price / price | BIGINT | 原价 / 成交单价 |
| seven_day_return / presale_lead_minutes | | |
| detail | JSON | 其余快照信息 |

**ord_order_address** 收发货地址快照（参考 OrderShip，挂在 SHOP）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, order_id | BIGINT | UK(merchant_id, order_id, address_type) |
| address_type | VARCHAR(16) | SHIP_TO（收货）/ SHIP_FROM（发货） |
| name / phone | VARCHAR(64) / VARCHAR(20) | |
| province_code / city_code / district_code | VARCHAR(12) | |
| province / city / district / street / detail | VARCHAR | 名称快照 |

> 包裹与运单（参考 OrderShipExpress）在 `ful_shipment`，支持一单多包裹。

**ord_order_operate_log** 订单操作日志（参考 OrderOperateLog）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, order_id | BIGINT | IDX(merchant_id, order_id) |
| level | VARCHAR(16) | 被操作订单的级别 |
| operate_type | VARCHAR(32) | STATUS_CHANGE / CHANGE_PRICE / CHANGE_ADDRESS / SELLER_REMARK / … |
| operator_type / operator_id | VARCHAR(32) / BIGINT | CUSTOMER / STAFF / SYSTEM |
| from_content / to_content | JSON | 改动前后 |
| remark | VARCHAR(255) | |

**ord_after_sale** 售后单（挂在 SHOP）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, status, created_at) |
| after_sale_no | CHAR(18) | UK |
| shop_order_id / location_id | BIGINT | |
| type | VARCHAR(32) | REFUND_ONLY（未发货 / 未核销，免审）/ RETURN_REFUND（已发货，需审核） |
| status | VARCHAR(32) | PENDING_REVIEW / PENDING_RETURN / PENDING_RECEIVE / REFUNDING / REFUNDED / REJECTED / CANCELLED |
| reason / description | VARCHAR(64) / VARCHAR(500) | |
| refund_amount / refund_points | BIGINT / INT | |
| return_company_code / return_waybill_no | VARCHAR(32) / VARCHAR(64) | |
| reviewed_by / reviewed_at / reject_reason | | |
| refunded_at | DATETIME(3) | |

**ord_after_sale_item**：merchant_id、after_sale_id、item_order_id（ITEM 级订单）、quantity、refund_amount、refund_points。

> 规则：同一 ITEM 同时只能有一张进行中的售后单；累计退款不超过该 ITEM 的 pay_amount（运费只在整单全部退完时退）。

---

## M6 履约（`ful_`）

**ful_pickup_code** 核销码（R5）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | UK(merchant_id, code) |
| shop_order_id | BIGINT | UK；店铺级订单 |
| location_id | BIGINT | 自提门店（= 订单的 pickup_location_id），只有该门店店员可核销 |
| code | CHAR(12) | 随机数字，C 端同时展示二维码 |
| status | VARCHAR(32) | UNUSED / USED / VOID（退款后作废） |
| verified_by / verified_at | BIGINT / DATETIME(3) | |

**ful_shipment** 包裹（支持分包、分次发货）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, shop_order_id | BIGINT | IDX(merchant_id, shop_order_id) |
| shipment_type | VARCHAR(16) | DELIVERY（发货）/ RETURN（退货寄回） |
| after_sale_id | BIGINT | RETURN 时关联售后单 |
| package_seq | INT | 包裹 1、2… |
| company_code | VARCHAR(32) | 关联 ful_logistics_company |
| waybill_no | VARCHAR(64) | IDX(company_code, waybill_no)，物流推送按它找包裹 |
| shipped_by / shipped_at | BIGINT / DATETIME(3) | |
| track_subscribed | TINYINT(1) | 是否已向物流服务订阅 |
| track_state | VARCHAR(8) | 快递 100 的状态码。客户端固定传 resultv2=4，返回**高级状态码**（如 301 本人签收、14 拒签属于退签大类）；用 `TrackStates.basicOf` 取基础大类（0 在途 / 1 揽收 / 2 疑难 / 3 签收 / 4 退签 / 5 派件 / 6 退回 / 7 转投 / 8 清关） |
| track_state_name | VARCHAR(32) | |
| last_track_at / signed_at | DATETIME(3) | 最近一条轨迹时间 / 签收时间 |

**ful_shipment_item**：merchant_id、shipment_id、item_order_id（ITEM 级订单）、quantity。某 ITEM 发完 → 该 ITEM SHIPPED；店铺单下全部 ITEM 发完 → 店铺单 SHIPPED，否则 status_ex=PARTIAL_SHIPPED。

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

**ful_shipment_trace** 物流轨迹
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id, shipment_id | BIGINT | IDX(merchant_id, shipment_id, trace_time) |
| trace_time | DATETIME(3) | 轨迹时间（快递 100 的 ftime） |
| context | VARCHAR(500) | 轨迹描述 |
| state | VARCHAR(8) | 该条轨迹的状态码 |
| area_name | VARCHAR(128) | 所在地区 |
| trace_hash | CHAR(32) | md5(trace_time + context)；UK(merchant_id, shipment_id, trace_hash) 去重（推送是全量轨迹，重复推送不重复插入） |

> 售后退货的寄回运单也用 ful_shipment 记录（`shipment_type`：DELIVERY 发货 / RETURN 退货寄回，RETURN 时关联 after_sale_id），共用订阅与轨迹。

**ful_logistics_company**（平台级字典）：code（UK，本系统编码）、name、provider_code（快递 100 公司编码，如 `shunfeng`）、sort、enabled。

**ful_track_notify_log** 物流推送日志（平台级）：provider（KUAIDI100_MOCK）、company_code、waybill_no、raw_body（TEXT）、signature_valid、process_result、created_at。IDX(company_code, waybill_no)。

---

## M7 支付（`pay_`）

**pay_payment** 支付单（交易流水表，无 `deleted` 列）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT NOT NULL | |
| pay_no | CHAR(20) NOT NULL | `UK(pay_no)`，发给渠道的商户订单号 |
| pay_order_id | BIGINT NOT NULL | 支付级订单；`IDX(merchant_id, pay_order_id)` |
| channel | VARCHAR(32) NOT NULL | WECHAT_MOCK（以后 WECHAT_PARTNER） |
| scene | VARCHAR(32) NOT NULL | 支付场景（`H5` / `JSAPI` / `NATIVE` / `POS`，按 `PayScene`） |
| sub_mchid | VARCHAR(32) NOT NULL | 收款子商户 |
| payer_id | BIGINT NULL | 付款顾客 ID |
| amount | BIGINT NOT NULL | 应付金额（分） |
| paid_amount | BIGINT NULL | 渠道实际扣款金额（分），与应付 `amount` 分离对账 |
| refunded_amount | BIGINT NOT NULL DEFAULT 0 | 累计已退金额（分），配合 `version` 乐观锁防部分退款超退 |
| status | VARCHAR(32) NOT NULL | CREATED / SUCCESS / FAILED / CLOSED；`IDX(status, created_at)` |
| prepay_id | VARCHAR(64) NULL | 渠道预支付标识 |
| pay_url | VARCHAR(512) NULL | 渠道支付跳转链接（如 H5 收银台 URL） |
| channel_trade_no | VARCHAR(64) NULL | 渠道交易单号；`UK(channel, channel_trade_no)`（允许多个 NULL，拒绝重复非空，支持按渠道交易号反查并物理防重复入账） |
| expire_at | DATETIME(3) NULL | 支付单过期时间 |
| paid_at | DATETIME(3) NULL | 支付成功时间 |
| close_reason | VARCHAR(64) NULL | 关闭原因（如 `TIMEOUT` / `DUPLICATE_PAID` / `ORDER_CANCELED`） |
| success_order_id | BIGINT GENERATED ALWAYS AS (CASE WHEN status = 'SUCCESS' THEN pay_order_id ELSE NULL END) STORED | 生成列；`UK(merchant_id, success_order_id)` 物理保证同一支付级订单最多一条 SUCCESS |
| version | INT NOT NULL DEFAULT 0 | 乐观锁版本号 |

> 索引：`PK(id)`、`uk_pay_payment_pay_no(pay_no)`、`uk_pay_payment_channel_trade(channel, channel_trade_no)`、`uk_pay_payment_single_success(merchant_id, success_order_id)`、`idx_pay_payment_order(merchant_id, pay_order_id)`、`idx_pay_payment_status_created(status, created_at)`。
> 一张支付级订单可有多次支付尝试（失败、过期后重新拉起），但只能有一条 SUCCESS；若渠道重复成功（两次都扣款），后到的一笔自动原路退款并记审计日志。

**pay_refund** 退款单（交易流水表，无 `deleted` 列）
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT NOT NULL | |
| refund_no | CHAR(20) NOT NULL | `UK(refund_no)` |
| payment_id | BIGINT NOT NULL | 关联支付单；`IDX(merchant_id, payment_id)` |
| pay_order_id | BIGINT NOT NULL | 关联支付级订单 |
| after_sale_id | BIGINT NULL | 关联售后单；`IDX(merchant_id, after_sale_id)` |
| sub_mchid | VARCHAR(32) NOT NULL | 退款子商户 |
| refund_type | VARCHAR(32) NOT NULL | 退款类型（`AFTER_SALE` / `DUPLICATE_PAYMENT` / `CANCELED_RACE`） |
| amount | BIGINT NOT NULL | 退款金额（分） |
| status | VARCHAR(32) NOT NULL | PROCESSING / SUCCESS / FAILED；`IDX(status, created_at)` |
| channel_refund_no | VARCHAR(64) NULL | 渠道退款单号 |
| reason | VARCHAR(128) NULL | 退款原因 |
| refunded_at | DATETIME(3) NULL | 退款成功时间 |
| version | INT NOT NULL DEFAULT 0 | 乐观锁版本号 |

> 索引：`PK(id)`、`uk_pay_refund_refund_no(refund_no)`、`idx_pay_refund_payment(merchant_id, payment_id)`、`idx_pay_refund_after_sale(merchant_id, after_sale_id)`、`idx_pay_refund_status_created(status, created_at)`。

**pay_notify_log** 回调日志（平台级，无 `merchant_id`、`deleted` 列）
| 列 | 类型 | 说明 |
|---|---|---|
| channel | VARCHAR(32) NOT NULL | 支付渠道 |
| notify_type | VARCHAR(16) NOT NULL | PAYMENT / REFUND |
| notification_id | VARCHAR(64) NULL | 渠道通知 ID；`IDX(notification_id)` |
| biz_no | VARCHAR(64) NULL | 关联业务单号（pay_no / refund_no）；`IDX(biz_no)` |
| raw_body | TEXT NOT NULL | 原始回调报文 |
| signature_valid | TINYINT(1) NOT NULL | 验签是否通过 |
| process_result | VARCHAR(64) NOT NULL | 处理结果 |
| error_msg | VARCHAR(255) NULL | 失败原因 |
| cost_ms | INT NULL | 回调处理耗时（毫秒） |
| created_at | DATETIME(3) NOT NULL | 接收时间；`IDX(created_at)` |

> 索引：`PK(id)`、`idx_pay_notify_log_biz_no(biz_no)`、`idx_pay_notify_log_notification_id(notification_id)`、`idx_pay_notify_log_created_at(created_at)`。

---

## M7b 短信（`sys_`，平台级）

**sys_sms_log**：phone、scene（LOGIN / …）、content_masked、provider（MOCK）、status（SENT / FAILED）、created_at。IDX(phone, created_at)。频控计数放 Redis。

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

**mkt_coupon_scope_relation**：merchant_id、template_id、scope_type（STORE / PRODUCT）、target_id（PRODUCT 填**总部商品 ID**，对所有门店副本生效）。UK(merchant_id, template_id, scope_type, target_id)。

**mkt_member_coupon** 用户券
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | IDX(merchant_id, customer_id, status) |
| template_id / customer_id / member_id | BIGINT | |
| status | VARCHAR(32) | UNUSED / LOCKED（下单未支付）/ USED / EXPIRED |
| valid_start / valid_end | DATETIME(3) | |
| shop_order_id / used_at | BIGINT / DATETIME(3) | 使用券的店铺级订单 |

**mkt_full_reduction** 满减活动
| 列 | 类型 | 说明 |
|---|---|---|
| merchant_id | BIGINT | |
| name | VARCHAR(64) | |
| tiers | JSON | `[{"threshold":20000,"reduce":2000}]`，取满足的最高档 |
| store_scope / product_scope | VARCHAR(32) | ALL / SPECIFIED |
| start_at / end_at | DATETIME(3) | |
| status | VARCHAR(32) | ACTIVE / STOPPED |

**mkt_full_reduction_scope_relation**：同 mkt_coupon_scope_relation 结构。

> 规则：同一商品同一时间只参与一个满减活动；一单最多一张券（PRD 4.1）。

---

## M10 店铺装修（`mall_`）

C 端首页的轮播、分类入口、公告（原型「01 店铺首页」）。

**mall_home_config**（每商户一份，主键 merchant_id）
| 列 | 类型 | 说明 |
|---|---|---|
| banners | JSON | `[{"imageKey":"…","link":{"type":"PRODUCT","id":"…"}}]`，link.type：PRODUCT / CATEGORY / URL / NONE |
| category_entries | JSON | 首页分类入口：`[{"categoryId":"…","iconKey":"…"}]` |
| notice | VARCHAR(255) | 店铺公告 |
| product_groups | JSON | 首页商品分组：`[{"title":"人气推荐","hqProductIds":["…"]}]`（填总部商品 ID，C 端按当前门店解析） |
| published_at | DATETIME(3) | |

---

## 通用（`sys_`）

**sys_region**（平台级）：code（PK，统一 6 位：省 `XX0000`、市 `XXXX00`、区 `XXXXXX`）、parent_code（省为 `0`）、name、level（1 省 / 2 市 / 3 区）。初始化数据用国家统计局 2023 版省市区三级，不含港澳台。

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

**sys_notification_log** 通知记录（F19，平台级表，merchant_id 可空由实体显式写入）：event_id（VARCHAR(64)，UK）、merchant_id（可空）、receiver_phone（VARCHAR(20)）、template_code（VARCHAR(64)）、params（JSON，可空）、status（VARCHAR(16)：SENT / FAILED / RETRYING）、retry_count（INT DEFAULT 0）、fail_reason（VARCHAR(255)，可空）、公共列（created_at / updated_at / created_by / updated_by）。IDX(merchant_id, created_at)。

---

## 关键流程与表的关系

**下单（一个事务）**：按当前门店把购物车总部 SKU 解析为实际售卖 SKU（独立库存取门店副本，共享库存取总部商品）→ 校验上下架 → 计价（满减 → 券 → 积分 → 运费）并按金额比例分摊到每个 ITEM → `inv_sku_stock` 条件扣减 + `inv_stock_ledger` → 自提占用 `store_pickup_slot_booking` → 券置 LOCKED → 积分扣减（USE）→ 写 `ord_item_snapshot`（md5 去重）→ 写 `ord_order` 三级（PAY / SHOP / ITEM，状态 CREATED，PAY 与 SHOP 的 expired_at = 自动取消时刻）+ `ord_order_address` → outbox 写超时取消延时消息。

**支付成功回调（幂等，按 pay_no）**：`pay_payment` → SUCCESS → PAY / SHOP / ITEM → PAID → 券 USED → 自提生成 `ful_pickup_code` → outbox：积分发放。

**发货**：建 `ful_shipment` + `ful_shipment_item` → 对应 ITEM → SHIPPED → 汇总 SHOP（全部发完 → SHIPPED 且 expired_at = 自动确认收货时刻，否则 status_ex=PARTIAL_SHIPPED）→ outbox 写自动确认延时消息。

**物流轨迹**：发货 → outbox → 调物流服务订阅（`/poll`，带回调地址和 salt）→ 推送到 `/api/callback/v1/logistics/kuaidi100`（验签 md5(param + salt)，记 `ful_track_notify_log`）→ 按 (company_code, waybill_no) 找包裹 → 轨迹去重写入 `ful_shipment_trace` → 更新 track_state；店铺单全部 DELIVERY 包裹签收 → 店铺单 expired_at = min(现值, 最晚签收时间 + signed_auto_confirm_days)，到期 RECEIVED（receive_type=EXPRESS_SIGNED）。

**核销**：`ful_pickup_code` → USED → SHOP 与 ITEM → RECEIVED（receive_type=PICKUP_VERIFY）。

**超时取消**：三级 → CANCELED(TIMEOUT) → 库存回补（ORDER_CANCEL_RETURN）→ 自提时段 booked−1（按 pickup_location_id）→ 券回 UNUSED → 积分退回（USE_RETURN）。

**退款成功**：按 ITEM 更新 refunded_quantity / refunded_amount 与 reverse_status → 库存回补（REFUND_RETURN）→ 撤回已发放积分（EARN_REVOKE）、退回抵扣积分（USE_RETURN）→ 店铺单全部退完则：核销码 VOID、未取货的自提时段 booked−1、券在有效期内回 UNUSED、运费一并退、三级 → CLOSED(REFUNDED)。

**商品同步**：总部保存商品 → content_version+1 → outbox → RocketMQ → 消费者按 `prd_product_relation` 逐个副本合并（跳过 overridden_fields）→ 更新 synced_version / sync_status → 汇总到 `prd_sync_task`。

---

## 自审记录（v1.2，2026-12-15）

| # | 发现 | 处理 |
|---|---|---|
| 1 | 共享库存模式下自提：扣库存的是总部仓，但取货在门店，原模型只有一个 location_id | 店铺单加 `pickup_location_id`；核销码、时段占用按它 |
| 2 | RECEIVED → COMPLETED 没有触发条件，售后期没有配置 | 商户设置加 `after_sale_days`；RECEIVED 的 expired_at 为售后期结束 |
| 3 | C 端首页轮播、分类入口、商品分组没有表 | 新增 `mall_home_config`（新前缀 `mall_`） |
| 4 | 同一支付单多次拉起支付可能出现两笔成功 | 规定只允许一条 SUCCESS，重复成功自动退款 |
| 5 | 复制模式下总部下架后副本是否跟随不明确 | 总部下架强制副本下架；门店只能在总部上架时自行上下架 |
| 6 | 套餐商品数上限是否统计副本不明确 | 只统计总部商品 |
| 7 | 用户券的 order_id 指哪一级订单不明确 | 改为 `shop_order_id` |
| 8 | 退款流程漏了释放自提时段、返还优惠券、退运费 | 补入"退款成功"流程与售后规则 |
| 9 | 实付为 0 的订单 | 跳过支付直接 PAID |
| 10 | 三级单表容易漏写 level 条件 | 规定 Mapper 只暴露分级别方法，测试覆盖 |
| 11 | 订单号序列在多实例下可能重复 | 序列用 Redis 全局自增 |
| 12 | 仓库在独立库存模式下的用途不明确 | 第一期仓库只作为共享库存模式的总部仓 |
| 13 | 同一商品并发多张售后单可能超退 | 同一 ITEM 同时只能有一张进行中的售后单，累计不超过实付 |
| 14 | （主人新增）物流轨迹第一期对接快递 100 风格的模拟服务 | ful_shipment 加轨迹字段与 shipment_type；新增 ful_shipment_trace、ful_track_notify_log；物流公司字典加 provider_code；签收后自动确认 |

**留到二期（第一期不影响）**：顾客的微信 openid / unionid（接入真实微信支付 JSAPI 和小程序时需要，届时新增 `auth_customer_social`）；入驻申请被驳回后的重新提交在原记录上改回 PENDING，历史通过审计日志追溯，不单独建历史表。

