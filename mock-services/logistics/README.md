# mock-services/logistics —— 物流模拟服务

仿照**快递 100** 的实时查询与订阅推送协议（字段名、签名方式、返回结构保持一致），以后换成真实快递 100 只改 base URL 和密钥。
目前是**可运行的空骨架**：只有健康检查和占位首页，业务在 F16 `feature/logistics-mock-tracking` 实现（见 issue #16）。

- 端口：`8093`（环境变量 `PORT` 可改）
- 健康检查：`GET /actuator/health`
- 数据库：独立库 `mock_logistics`（同一个 MySQL 实例；骨架阶段未使用）
- 本地运行：`mvn -f mock-services/pom.xml -pl logistics spring-boot:run`（JDK 25）

## 后续要实现的接口（以 issue #16 和快递 100 官方文档为准）

| 功能 | 接口 | 说明 |
|---|---|---|
| 实时查询 | `POST /poll/query.do` | form：`customer`、`sign`、`param`（JSON：`com`、`num`、`phone`、`resultv2`）；`sign` = MD5(param + key + customer) 大写 |
| 订阅 | `POST /poll` | form：`schema=json`、`param`（`company`、`number`、`key`、`parameters{callbackurl, salt, resultv2}`） |
| 推送 | 向 `callbackurl` POST | form：`param`（`status`、`message`、`lastResult{...}`）与 `sign` = MD5(param + salt)；失败按 1、5、30 分钟重试 |
| 状态推进 | — | 自动推进（揽收 → 在途 → 到达派件城市 → 派件 → 签收，间隔可配置）或在网页上手动推进（含疑难、退回、拒签） |
| 网页 | `GET /` | 运单列表、轨迹明细、手动推进、重发推送、推送记录 |
