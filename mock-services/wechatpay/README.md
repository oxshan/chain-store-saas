# mock-services/wechatpay —— 微信支付模拟服务

仿照**微信支付 APIv3 服务商模式**（平台 = 服务商 `sp_mchid`，商户 = 子商户 `sub_mchid`），让支付和退款全流程在不接真实微信的情况下跑通（PRD M7）。
路径、字段、签名、回调加密都按官方文档实现，以后切到真实微信只需要改 base URL、商户号和证书。

- 端口：`8091`（环境变量 `PORT` 可改）
- 健康检查：`GET /actuator/health`
- 数据库：独立库 `mock_wechatpay`（与主库同一个 MySQL 实例），Flyway 自动建表
- 本地运行：`cd mock-services && MYSQL_PASSWORD=... WECHATPAY_API_V3_KEY=... （其余密钥见下）./mvnw -pl wechatpay spring-boot:run`（JDK 25）

## 配置

| 环境变量 | 说明 | 默认 |
|---|---|---|
| `WECHATPAY_MOCK_PUBLIC_URL` | 浏览器访问本服务的地址，用来拼收银台地址（`h5_url`） | `http://localhost:8091` |
| `WECHATPAY_SP_MCHID` | 服务商商户号；只接受这个商户号签名的请求 | `1900000001` |
| `WECHATPAY_API_V3_KEY` | APIv3 密钥，正好 32 字节，加密回调报文 | 无，缺失时启动失败 |
| `WECHATPAY_PLATFORM_PRIVATE_KEY` / `WECHATPAY_PLATFORM_CERT` | 平台私钥（PKCS#8）和平台证书，给应答和回调签名 | 无，缺失时启动失败 |
| `WECHATPAY_MCH_CERT` | 商户 API 证书，验证调用方的请求签名 | 无，缺失时启动失败 |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据库 | `localhost` / `3306` / `mock_wechatpay` / `chain_store` / 无 |

密钥和证书可以给 PEM 原文，也可以给 PEM 文件内容的 Base64（单行，方便写进 `.env`）。
**仓库里不放任何私钥**：用 `scripts/gen-wechatpay-mock-keys.sh >> deploy/.env` 生成一套本地测试用的（APIv3 密钥、商户密钥对、平台密钥对）。
后端的 `chainstore.payment.wechat.*` 要和这里配对：同一个 APIv3 密钥、商户私钥对应这里的商户证书、平台证书对应这里的平台私钥。

## 仿微信支付的接口

所有请求都要带 `Authorization: WECHATPAY2-SHA256-RSA2048 mchid="…",nonce_str="…",signature="…",timestamp="…",serial_no="…"`
（签名串 `方法\nURL\n时间戳\n随机串\n报文主体\n`，商户私钥 SHA256-RSA 签名后 Base64；时间戳与服务器相差超过 5 分钟拒绝）。
所有应答都带平台签名：`Wechatpay-Serial`、`Wechatpay-Timestamp`、`Wechatpay-Nonce`、`Wechatpay-Signature`（签名串 `时间戳\n随机串\n报文主体\n`）。
出错时返回 HTTP 4xx / 5xx 和 `{"code":"PARAM_ERROR","message":"…"}`。

| 接口 | 说明 |
|---|---|
| `POST /v3/pay/partner/transactions/h5` | H5 下单，返回 `h5_url`（模拟收银台地址；可以在后面拼 `&redirect_url=` 指定支付后返回的页面） |
| `POST /v3/pay/partner/transactions/jsapi` | JSAPI 下单，返回 `prepay_id`（接口形态预留；`/cashier?prepay_id=…` 同样可以完成支付） |
| `GET /v3/pay/partner/transactions/out-trade-no/{out_trade_no}?sp_mchid=&sub_mchid=` | 商户订单号查询订单 |
| `POST /v3/pay/partner/transactions/out-trade-no/{out_trade_no}/close` | 关闭订单，成功返回 204 |
| `POST /v3/refund/domestic/refunds` | 申请退款：受理后是 `PROCESSING`，约 1 秒后变 `SUCCESS` 并通知 |
| `GET /v3/refund/domestic/refunds/{out_refund_no}?sub_mchid=` | 查询单笔退款 |

规则（与官方一致）：

- 同一 `out_trade_no` 未支付时用相同参数重复下单，返回同一个支付地址；参数不同报 `INVALID_REQUEST`，已支付报 `ORDERPAID`，已关闭报 `ORDER_CLOSED`。
- 订单状态：`NOTPAY` → `SUCCESS` → `REFUND`（发生过退款），或 `NOTPAY` → `CLOSED`。H5 的 `trade_type` 是 `MWEB`。
- 退款：同一 `out_refund_no` 只退一笔；`amount.total` 必须等于订单金额；累计退款不能超过订单金额；未支付的订单不能退。
- 一个子商户查不到、关不了、退不了另一个子商户的订单（按"不存在"处理）。

### 回调通知

支付成功（`TRANSACTION.SUCCESS`）和退款成功（`REFUND.SUCCESS`）后，异步 `POST` 到下单 / 申请退款时传的 `notify_url`：

- 请求头带平台签名（同应答）；报文里的 `resource` 用 APIv3 密钥做 AES-256-GCM 加密（`nonce`、`associated_data` 在报文里）。
- 对方应答 `200` 或 `204` 算成功；其他状态码、连不上、5 秒不应答算失败，按 `15s/15s/30s/3m/10m/20m/30m/30m/30m/60m/3h/3h/3h/6h/6h` 重试，用完为止。
- 每次推送（包括手动重发）都重新生成时间戳、随机串和签名；通知 `id` 和报文主体不变。
- **没有"支付失败"通知**：微信支付只在支付成功时通知。支付失败或用户取消时订单保持 `NOTPAY`，商户靠查单和关单处理。

### 与真实微信不同的地方

| 这里 | 真实微信 |
|---|---|
| `notify_url` 允许 `http` 和内网地址（仍然必须是带路径的绝对地址、不能带参数） | 必须是 `https` 的公网地址 |
| 子商户用 `POST /mock/v1/sub-merchants` 登记 | 通过进件流程获得 |
| 退款总是成功 | 可能出现 `ABNORMAL` / `CLOSED` |
| 平台证书固定，由配置给出；没有 `GET /v3/certificates` | 平台证书会轮换，需要定期下载（或改用微信支付公钥） |
| `h5_url` 一直有效，直到订单被支付、关闭或超过 `time_expire` | `h5_url` 有效期 5 分钟 |
| 不校验 `sp_appid` / `sub_appid` 与商户号的绑定、H5 支付域名、IP 白名单 | 都会校验 |

## 模拟专用接口

### `POST /mock/v1/sub-merchants` 分配子商户号（需要签名，同上）

```json
{ "name": "橙子水果店", "sub_mchid": "MOCK-orange" }
```

`sub_mchid` 可选：不传则生成一个 10 位数字的；传了就登记这个指定的值（用来给已有的占位值补登记），已登记过则原样返回。
响应 `200`：`{ "sub_mchid": "1912345678", "name": "橙子水果店", "create_time": "…" }`。
下单时 `sub_mchid` 没登记会报 `MCH_NOT_EXISTS`。

## 页面

- `GET /`：订单（商户、金额、状态）、退款、回调记录（每次推送的请求头、对方的应答、是否成功，以及报文和解密后的内容）、子商户。
  可以**重发回调**（测试商户后端的幂等）、登记子商户。每 5 秒自动刷新。
- `GET /cashier?prepay_id=…`：模拟收银台，显示商户名、金额、订单号，三个按钮：
  - 支付成功 → 订单变成 `SUCCESS`，推送支付成功通知；重复点击只生效一次；
  - 支付失败 / 取消支付 → 只提示，订单仍是 `NOTPAY`，不推送通知，可以重新支付。

> 页面上的操作不需要签名，回调内容能看到明文：模拟服务只用于开发和测试环境，不要暴露到公网。
