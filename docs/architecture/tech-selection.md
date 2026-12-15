# 技术选型（v1）

> 状态：已确认（2026-12-15）· 对应需求：[PRD-v1](../requirements/PRD-v1.md)
> "主人定" = 主人已拍板；"架构定" = 架构师按主人选择补齐的配套选型，可讨论。

## 1. 总览

| 层 | 选型 | 来源 |
|---|---|---|
| 语言 / 框架 | Java 25 + Spring Boot 4.2（Spring Framework 7.1） | 主人定 |
| 数据库 | MySQL 8（InnoDB，utf8mb4） | 主人定 |
| ORM | MyBatis-Plus（`mybatis-plus-spring-boot4-starter`）+ 多租户插件 `TenantLineInnerInterceptor` | 架构定 |
| 数据库迁移 | Flyway | 架构定 |
| 缓存 / 分布式锁 | Redis（Redisson） | 架构定 |
| 消息 / 异步任务 | RocketMQ（事务消息 + 延时消息） | 主人定 |
| 认证 | Spring Security + JWT；平台、商户、C 端三套 token | 架构定 |
| 对象存储 | 缤纷云 Bitiful（S3 兼容），后端用 AWS SDK v2 S3 客户端，前端直传预签名 URL | 主人定 |
| 后台前端 | Vue 3 + Vite + Element Plus（平台后台、商户后台同一工程，按入口和角色区分） | 主人定 |
| C 端 H5 | Vue 3 + Vite + Vant | 主人定 |
| UI 风格 | 参考有赞的交互与布局模式（后台：左侧主导航 + 二级菜单 + 列表/表单页；C 端：电商常见店铺首页、商品详情、下单流程）。只参考模式，不使用有赞的品牌、Logo、图片素材 | 主人定 |
| 工程 | 单仓库；GitHub Actions CI；本地 docker-compose（MySQL、Redis、RocketMQ） | 主人定 |
| 构建 | 后端 Maven 多模块；前端 pnpm | 架构定 |

## 2. 仓库结构

```
chain-store-saas/
├── backend/
│   ├── pom.xml                 # 父 POM，统一版本
│   ├── common/                 # 通用：返回体、异常、商户上下文、审计、工具
│   ├── module-platform/        # M0 平台 / 商户管理
│   ├── module-auth/            # M1 账号与权限
│   ├── module-store/           # M2 门店与库存点
│   ├── module-product/         # M3 商品
│   ├── module-inventory/       # M4 库存
│   ├── module-order/           # M5 订单
│   ├── module-fulfillment/     # M6 自提核销 + M6b 快递发货
│   ├── module-payment/         # M7 支付
│   ├── module-member/          # M8 会员
│   ├── module-marketing/       # M9 营销
│   └── app/                    # 启动模块：组装所有模块，对外 REST
├── admin-web/                  # 平台后台 + 商户后台
├── mall-h5/                    # C 端 H5
├── mock-services/
│   ├── wechatpay/              # 微信支付服务商接口模拟 + 模拟收银台
│   ├── sms/                    # 短信模拟 + 验证码查看页
│   └── logistics/              # 物流模拟（仿快递 100：实时查询、订阅推送）+ 运单状态推进页
├── deploy/docker-compose.yml   # 单机部署：MySQL、Redis、RocketMQ、后端、前端、模拟服务
└── docs/
```

**模块规则**：每个模块分 `api`（对外接口 + DTO）与 `internal`（实现）两个包；模块之间只能依赖对方的 `api` 包，禁止跨模块访问表。用 ArchUnit 测试强制。以后哪个模块需要独立部署，把 `api` 换成 RPC 即可拆出。

## 3. 关键设计

### 3.1 商户隔离（R2）
- 所有商户业务表带 `merchant_id`；MyBatis-Plus 多租户插件从请求上下文自动注入条件。
- 平台级表（商户、套餐、顾客账号、收货地址）列入插件忽略表清单。
- 每个模块必须有"A 商户读写不到 B 商户数据"的集成测试。

### 3.2 库存（R4）
- 表：`stock_location`（门店/仓库）、`sku_stock`（库存点 × SKU）、`stock_ledger`（流水）。
- 下单扣减：数据库条件更新 `available >= qty` 防超卖；热点商品再加 Redis 预扣（二期视压测决定）。
- 库存模式只影响路由：`StockRoutingPolicy` 接口，第一期实现 `SharedPolicy`、`PerStorePolicy`。

### 3.3 异步与一致性（RocketMQ）
- 订单超时取消、自动确认收货：延时消息。
- 支付成功 → 加积分、通知门店：事务消息 / 本地消息表，消费端幂等（按业务唯一键去重）。

### 3.4 文件（Bitiful）
- 商品图、商户资质用预签名 URL 前端直传；后端只存对象 key。资质类文件放私有桶，访问走临时签名。

## 4. 待验证

- RocketMQ 的 Spring 集成对 Spring Boot 4 的兼容版本，在地基 PR 里验证；若官方 starter 不兼容，直接用 RocketMQ 5 Java 客户端自行封装。
- Bitiful 的 S3 兼容细节（endpoint、预签名、跨域配置），在文件模块接入时验证。
