# mock-services/sms —— 短信模拟服务

扮演"短信通道"：接收发送请求、把短信存下来，并提供页面查看收到的短信，让验证码登录流程在不接真实短信通道的情况下跑通（PRD M7b）。
验证码规则（6 位、5 分钟有效、频控）由**商城后端**负责，这里不实现。

- 端口：`8092`（环境变量 `PORT` 可改）
- 健康检查：`GET /actuator/health`
- 数据库：独立库 `mock_sms`（与主库同一个 MySQL 实例），表 `sms_message`，Flyway 自动建表
- 本地运行：`cd mock-services && SMS_MOCK_APP_SECRET=... MYSQL_PASSWORD=... ./mvnw -pl sms spring-boot:run`（JDK 25）

## 配置

| 环境变量 | 说明 | 默认 |
|---|---|---|
| `SMS_MOCK_APP_KEY` | 调用方标识 | `chain-store` |
| `SMS_MOCK_APP_SECRET` | 签名密钥，至少 16 字节 | 无，缺失时启动失败 |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据库 | `localhost` / `3306` / `mock_sms` / `chain_store` / 无 |

后端的 `chainstore.sms.mock.app-key` / `app-secret`（环境变量同名）必须与这里一致。

## 接口

### `POST /sms/send` 发送短信（需要签名）

请求头：

| 请求头 | 说明 |
|---|---|
| `X-App-Key` | 调用方标识 |
| `X-Timestamp` | 毫秒时间戳；与服务器时间相差超过 5 分钟拒绝 |
| `X-Nonce` | 随机串（1–64 字符） |
| `X-Signature` | `hex(HMAC-SHA256(appSecret, appKey + "\n" + timestamp + "\n" + nonce + "\n" + 请求体原文))` |

请求体：

```json
{ "phone": "13800138000", "templateCode": "LOGIN_CODE", "params": { "code": "246810", "minutes": "5" } }
```

响应 `200`：`{ "messageId": "…32 位…" }`。签名不通过 `401`（`{"code":"SIGNATURE_INVALID","message":"…"}`），请求体不合法 `400`。

模板在 `application.yml` 的 `mock-sms.templates` 里登记（占位符 `${参数名}`）；未登记的模板码按「模板码 + 参数」原样存下来。

### `GET /` 查看页

按时间倒序显示最近 200 条短信（手机号、内容、模板码、时间），可按手机号筛选，每 5 秒自动刷新。开发和测试时在这里看验证码。

### `GET /api/messages?phone=&limit=`、`GET /api/messages/latest?phone=` 给自动化测试用

返回 JSON（`messageId`、`phone`、`templateCode`、`content`、`createdAt`）。`latest` 没有短信时返回 `404`。

> 查看页和查询接口不需要签名、内容是明文：模拟服务只用于开发和测试环境，不要暴露到公网。
