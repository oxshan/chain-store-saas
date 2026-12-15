# mock-services/logistics —— 物流模拟服务

仿照**快递 100** 的实时查询与订阅推送协议（路径、表单字段、签名方式、返回结构、错误码与官方文档一致），让发货后的物流轨迹在不接真实快递 100 的情况下跑通。以后换成真实快递 100，后端只改 base URL 和凭证。

官方文档（实现时核对的版本：2026-12-05 更新）：
[实时查询](https://api.kuaidi100.com/document/5f0ffb5ebc8da837cbd8aefc.html) ·
[订阅推送](https://api.kuaidi100.com/document/5f0ffa8f2977d50a94e1023c.html) ·
[调用规则（重试）](https://api.kuaidi100.com/document/5f0ffa7f2977d50a94e1023b)

- 端口：`8093`（环境变量 `PORT` 可改）
- 健康检查：`GET /actuator/health`
- 数据库：独立库 `mock_logistics`（与主库同一个 MySQL 实例），表 `waybill`、`waybill_trace`、`push_task`、`push_log`，Flyway 自动建表
- 本地运行：`cd mock-services && KUAIDI100_CUSTOMER=... KUAIDI100_KEY=... MYSQL_PASSWORD=... ./mvnw -pl logistics spring-boot:run`（JDK 25）

## 配置

| 环境变量 | 说明 | 默认 |
|---|---|---|
| `KUAIDI100_CUSTOMER` | 调用方的 customer（实时查询的授权信息，参与签名） | 无，缺失时启动失败 |
| `KUAIDI100_KEY` | 调用方的授权 key（实时查询参与签名；订阅时放在 `param.key` 里） | 无，缺失时启动失败 |
| `LOGISTICS_MOCK_AUTO_ADVANCE` | 新运单是否自动推进 | `true` |
| `LOGISTICS_MOCK_ADVANCE_INTERVAL` | 自动推进每一步的间隔 | `1m` |
| `LOGISTICS_MOCK_PUSH_RETRY_DELAYS` | 推送失败后的重试间隔，逗号分隔；用完仍失败就放弃这次推送 | `30m,30m` |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据库 | `localhost` / `3306` / `mock_logistics` / `chain_store` / 无 |

后端的 `KUAIDI100_CUSTOMER` / `KUAIDI100_KEY` 必须与这里一致。

## 运单与状态

- 运单由**订阅**或**实时查询**创建（查询一个不存在的运单时自动创建），从一条「揽收」轨迹开始。
- **自动推进**：每隔 `LOGISTICS_MOCK_ADVANCE_INTERVAL` 走一步：揽收 → 在途 → 到达派件城市 → 派件 → 签收。
- **手动推进**（网页或 `/api`）：可以推进到任意状态。推进到自动序列里的状态，自动推进从那里接着走；推进到疑难、退回、转投，自动推进关闭；签收、退签、拒签后运单结束（监控状态 `shutdown`），不能再推进。
- 每次推进追加一条轨迹；运单已订阅时**推送全量轨迹**。

状态取自快递 100 的 state 取值表。`statusCode` 是高级物流状态值，`state`（物流状态值）是它所属的大类：

| 状态 | 高级物流状态值 | 物流状态值 | 说明 |
|---|---|---|---|
| 揽收 | `1` | `1` 揽收 | 起点 |
| 在途 | `0` | `0` 在途 | |
| 到达派件城市 | `1001` | `0` 在途 | |
| 派件 | `5` | `5` 派件 | |
| 本人签收 | `301` | `3` 签收 | 结束，`ischeck=1` |
| 疑难 | `2` | `2` 疑难 | 只能手动推进到 |
| 退回 | `6` | `6` 退回 | 只能手动推进到 |
| 退签 | `4` | `4` 退签 | 只能手动推进到；结束 |
| 拒签 | `14` | `4` 退签 | 只能手动推进到；结束 |
| 转投 | `7` | `7` 转投 | 只能手动推进到 |

## 接口（快递 100 协议）

两个接口都是 `POST`、`Content-Type: application/x-www-form-urlencoded`。和快递 100 一样，出错时也返回 HTTP 200，靠响应体的 `returnCode` 区分。

### `POST /poll/query.do` 实时查询

| 表单字段 | 说明 |
|---|---|
| `customer` | 授权信息 |
| `sign` | `MD5(param + key + customer)`，32 位大写 |
| `param` | JSON：`com`（公司编码，小写）、`num`（单号，6–40 位）、`phone`、`resultv2`、`order`（`desc` 默认 / `asc`） |

成功返回（`resultv2=4`）：

```json
{
  "message": "ok", "nu": "SF0000000001", "ischeck": "0", "com": "shunfeng", "status": "200",
  "data": [
    { "time": "2026-12-15 21:31:00", "context": "【东莞市】快件已到达【虎门转运中心】，即将发往【上海转运中心】", "ftime": "2026-12-15 21:31:00",
      "areaCode": "CN441900121000", "areaName": "广东,东莞市,虎门镇", "status": "在途",
      "location": "东莞市,虎门镇", "areaCenter": "113.672552,22.814835", "areaPinYin": "hu men zhen", "statusCode": "0" },
    { "time": "2026-12-15 21:30:00", "context": "【深圳市】您的快件已由【南山科技园营业部】揽收", "ftime": "2026-12-15 21:30:00",
      "areaCode": "CN440305000000", "areaName": "广东,深圳市,南山区", "status": "揽收",
      "location": "深圳市,南山区", "areaCenter": "113.930413,22.533191", "areaPinYin": "nan shan qu", "statusCode": "1" }
  ],
  "state": "0", "condition": "00",
  "routeInfo": { "from": { "number": "CN440305000000", "name": "广东,深圳市,南山区" }, "cur": { "…": "…" }, "to": { "…": "…" } },
  "isLoop": false
}
```

`resultv2` 决定返回哪些字段：

| `resultv2` | 每条轨迹 | 顶层 `state` |
|---|---|---|
| 空 | `time`、`ftime`、`context` | 物流状态值（如 `3`） |
| `1` | 再加 `status`（物流状态名称）、`areaCode`、`areaName` | 物流状态值 |
| `4` / `8` | `status` 变为高级物流状态名称，再加 `statusCode`、`location`、`areaCenter`、`areaPinYin`，顶层加 `routeInfo`、`isLoop` | 高级物流状态值（如 `301`） |

失败返回 `{"result":false,"returnCode":"…","message":"…"}`：`400` 数据不完整 / 找不到对应公司（customer 不对）、`401` 不支持此快递公司、`500` 查询无结果（单号长度不对）、`501` 请求数据格式错误、`503` 验证签名失败。

### `POST /poll` 订阅

| 表单字段 | 说明 |
|---|---|
| `schema` | `json` |
| `param` | JSON：`company`、`number`、`key`、`parameters{ callbackurl, salt, resultv2, phone }` |

返回 `{"result":true,"returnCode":"200","message":"提交成功"}`。失败：`501` 重复订阅（同一运单还在监控中）、`600` 授权 key 不对、`700` 不支持的快递公司、`701` 订阅数据有误（单号长度、回调地址不是 http/https 等）。

订阅成功后马上推送一次当前的全量轨迹，之后每次状态推进都推送。已结束（`shutdown`）的运单可以重新订阅。

### 推送（模拟服务 → `callbackurl`）

`POST`、`application/x-www-form-urlencoded`，两个字段：

- `param`：JSON，`status`（监控状态：`polling` 监控中 / `shutdown` 已结束 / `updateall` 手动重发）、`billstatus`、`message`、`autoCheck`、`comOld`、`comNew`、`lastResult`（结构同实时查询的返回，全量轨迹、最新在前，字段随订阅时的 `resultv2`）。
- `sign`：`MD5(param + salt)`，32 位大写。订阅时没给 `salt` 就不带这个字段。

接收方返回 HTTP 2xx 且响应体为 `{"result":true,"returnCode":"200","message":"成功"}` 视为成功。否则按 `LOGISTICS_MOCK_PUSH_RETRY_DELAYS` 重试（默认与快递 100 一致：30 分钟后重试，连续 3 次失败放弃这次推送，等下一次轨迹更新再推）；重试时 `param` 和 `sign` 原样重发。重试之前轨迹又更新了，旧推送作废，只推新的。

## 网页 `GET /`

左边是运单列表（公司、单号、当前状态、订阅回调地址、自动推进），可按单号筛选；点单号后右边显示：轨迹明细、手动推进（选状态、可自定义轨迹内容）、开关自动推进、重发推送、推送记录（每次请求的结果和回调响应）。每 5 秒自动刷新。

## 给自动化测试用的接口（不是快递 100 的接口）

| 接口 | 说明 |
|---|---|
| `GET /api/waybills?num=&limit=` | 运单列表 |
| `GET /api/waybills/{com}/{num}` | 运单、轨迹、推送任务（含 `param`、`sign`）、推送记录 |
| `POST /api/waybills/{com}/{num}/advance?state=&context=` | 手动推进并马上推送；`state` 是高级物流状态值（如 `301`、`6`、`14`） |
| `POST /api/waybills/{com}/{num}/resend` | 重发推送 |

## 与真实快递 100 的差别

- 只支持默认的 MD5 签名（`signType` 为其他值时返回 503）和 JSON 格式。
- 公司编码只校验格式（小写字母和数字），不校验是否真实存在；不校验 `phone`。
- 没有模拟：预计到达时间和预估路线（`resultv2=8`）、`autoCom`、国际件（`interCom`）、每月订阅次数限制、查询频率限制（锁单）、`abort` 监控状态。
- 真实服务在订阅后约 15 分钟首次查询、之后平均 2 小时查询一次；模拟服务订阅后马上推送，之后按配置的间隔推进。

> 网页和 `/api` 接口不需要签名：模拟服务只用于开发和测试环境，不要暴露到公网。
