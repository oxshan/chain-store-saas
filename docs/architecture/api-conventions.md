# 接口规范（v1）

> 状态：已确认（2026-12-15） · 适用于所有后端 REST 接口与前端调用层
> 目标：前后端、各模块、各 worker 写出的接口长得一样。违反规范的 PR 不合并。

## 1. 路径与分端

| 端 | 前缀 | 调用方 | 鉴权 |
|---|---|---|---|
| 平台后台 | `/api/platform/v1/...` | admin-web（平台入口） | 平台 token |
| 商户后台 | `/api/merchant/v1/...` | admin-web（商户入口） | 商户 token（含 merchantId、可访问门店） |
| C 端 | `/api/mall/v1/{shopCode}/...` | mall-h5 | 顾客 token（可选，浏览类接口免登录） |
| C 端平台级 | `/api/mall/v1/<资源>`（不带 shopCode） | mall-h5 | 与具体店铺无关的接口，**仅限白名单**：`merchant-applications`（入驻申请与进度查询）、`regions`（行政区划）、`logistics-companies`（物流公司）。新增需架构师确认并加入 `SchemaAndDocsTest` 白名单 |
| 回调 | `/api/callback/v1/...` | 支付、物流等第三方 | 签名校验 |

- 资源用复数名词、kebab-case：`/api/merchant/v1/products/{id}/skus`。
- 方法语义：`GET` 查询、`POST` 新建或动作、`PUT` 整体更新、`PATCH` 部分更新、`DELETE` 删除。
- 非 CRUD 的业务动作用 `POST /资源/{id}/动作`：`POST /orders/{id}/cancel`、`POST /pickups/verify`。
- 版本号放路径（`v1`）。不兼容的变更才升 `v2`；加字段不升版本。

## 2. 统一响应体

所有接口（包括出错）都返回：

```json
{
  "code": 0,
  "msg": "ok",
  "data": { },
  "traceId": "8f3c1a..."
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `code` | int | `0` 成功；非 0 为错误码（见第 4 节） |
| `msg` | string | 给人看的提示，前端可直接 toast；不得包含堆栈、SQL |
| `data` | object / array / null | 业务数据；出错时为 `null`，参数校验失败时见 4.3 |
| `traceId` | string | 链路追踪 ID，排查问题用 |

**HTTP 状态码**：
- 业务处理完成（含业务失败，如库存不足）→ `200`，靠 `code` 区分。
- 未登录 / token 失效 → `401`；无权限（含越权访问他商户）→ `403`；路径不存在 → `404`；服务端未捕获异常 → `500`。这几种同样带统一响应体。
- 前端拦截器：先看 HTTP 状态（401 跳登录），再看 `code`。

## 3. 分页

### 3.1 请求（查询参数）

| 参数 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `pageNo` | int | 1 | 从 1 开始 |
| `pageSize` | int | 20 | 最大 100，超过按 100 |
| `sort` | string | 接口自定 | `字段,asc\|desc`，可多个：`sort=createdAt,desc&sort=id,asc`；字段须在接口白名单内 |

后台列表用页码分页。C 端无限滚动列表（商品流、订单列表）可改用游标分页：请求 `cursor`、`pageSize`，响应见 3.3。

### 3.2 响应（页码分页）

```json
{
  "code": 0,
  "msg": "ok",
  "data": {
    "list": [ ],
    "pageNo": 1,
    "pageSize": 20,
    "total": 135
  }
}
```

### 3.3 响应（游标分页）

```json
{ "code": 0, "msg": "ok", "data": { "list": [ ], "nextCursor": "eyJpZCI6MTIzfQ", "hasMore": true } }
```

## 4. 错误码

### 4.1 编码规则

`code` 为 6 位整数：**`模块(2位) + 类别(1位) + 序号(3位)`**。

| 模块号 | 模块 | | 类别 | 含义 |
|---|---|---|---|---|
| 10 | 通用 | | 0 | 参数 / 请求错误 |
| 11 | 平台 / 商户 | | 1 | 鉴权 / 权限 |
| 12 | 账号权限 | | 2 | 业务规则 |
| 13 | 门店与库存点 | | 3 | 资源不存在 / 状态冲突 |
| 14 | 商品 | | 9 | 系统 / 第三方 |
| 15 | 库存 | | | |
| 16 | 订单 | | | |
| 17 | 履约（自提 / 快递） | | | |
| 18 | 支付 | | | |
| 19 | 会员 | | | |
| 20 | 营销 | | | |

例：`152001` 库存不足；`172003` 核销码已使用；`163001` 订单不存在；`100001` 参数校验失败；`111001` 商户已停用。

### 4.2 维护方式
- 每个模块在 `api` 包里定义自己的错误码枚举，实现公共接口 `ErrorCode { int code(); String msg(); }`。
- 业务代码只抛 `BizException(ErrorCode, args...)`，由全局异常处理器转换成统一响应体。
- 所有错误码汇总生成到 `docs/api/error-codes.md`（CI 生成），前端按需对特定 code 做特殊处理。

### 4.3 参数校验错误

```json
{
  "code": 100001,
  "msg": "参数校验失败",
  "data": { "errors": [ { "field": "skus[0].price", "message": "必须大于 0" } ] }
}
```

## 5. 数据类型约定

| 类型 | 约定 | 原因 |
|---|---|---|
| ID | 雪花 ID，**JSON 中一律序列化为字符串** | JS 的 Number 超过 2^53 会丢精度 |
| 金额 | 整数，单位**分**（`long`），字段名以 `Amount` / `Price` 结尾 | 避免浮点误差；前端展示时除以 100 |
| 时间 | ISO 8601 带时区：`2026-12-15T16:30:00+08:00` | 跨时区、前端可直接解析 |
| 日期 | `2026-12-15` | |
| 枚举 | 大写字符串：`"PENDING_PAYMENT"`，不用数字 | 可读、可扩展；每个枚举在 API 文档列出取值 |
| 布尔 | `true/false`，字段名用 `is`/`has`/`enabled` 语义 | |
| 字段命名 | JSON 用 camelCase；数据库用 snake_case | |
| 空值 | 字段无值返回 `null`，不省略字段；空列表返回 `[]` | 前端不用判 undefined |
| 图片 / 文件 | 返回完整 URL；上传时提交对象 key | Bitiful 预签名直传 |

## 6. 请求约定

- **鉴权**：`Authorization: Bearer <token>`。
- **商户上下文**：商户后台的 merchantId 从 token 解析，**不允许前端传**；门店维度接口传 `storeId`，后端校验该账号有权访问。C 端的商户由路径里的 `shopCode` 决定。
- **幂等**：创建订单、支付、退款、核销等写操作必须带请求头 `Idempotency-Key`（前端生成 UUID），后端 24 小时内同 key 返回同一结果。
- **请求体大小**：JSON 不超过 1 MB；文件不走后端。

## 7. 文档与校验

- 后端用 springdoc-openapi 生成 OpenAPI 3，`/v3/api-docs` 按端分组；CI 导出到 `docs/api/openapi-*.json`。
- 前端请求层按 OpenAPI 生成 TypeScript 类型，不手写接口类型。
- 统一响应体、分页结构、错误码、全局异常处理放在 `backend/common`，在地基 PR 里实现，并附带示例接口与测试。

## 8. 已确认事项

1. 业务失败统一返回 HTTP `200`，靠 `code` 区分；401 / 403 / 404 / 500 照常返回。
2. 错误码采用 6 位"模块 + 类别 + 序号"分段方案。
3. 分页字段名 `pageNo` / `pageSize` / `total` / `list`；游标分页 `nextCursor` / `hasMore`。
