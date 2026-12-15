# mock-services/map —— 地图模拟服务

仿照**高德开放平台 Web 服务 API v3** 的地理编码、逆地理编码、IP 定位、输入提示 4 个接口（路径、参数、返回结构、`status / info / infocode` 错误码、数字签名与官方文档一致），让门店地址转坐标、C 端定位、地址输入提示在不接真实高德的情况下跑通。以后换成真实高德，后端只改 base URL 和 Key。

官方文档（实现时核对的版本：2026-12-15 抓取）：
[地理 / 逆地理编码](https://lbs.amap.com/api/webservice/guide/api/georegeo) ·
[IP 定位](https://lbs.amap.com/api/webservice/guide/api/ipconfig) ·
[输入提示](https://lbs.amap.com/api/webservice/guide/api-advanced/inputtips) ·
[info 状态表](https://lbs.amap.com/api/webservice/guide/tools/info) ·
[数字签名](https://lbs.amap.com/faq/quota-key/key/41181)

> 商户后台门店编辑用的**高德 JS 地图**没法本地模拟，开发时用真实的高德个人开发者 Key（F3 接入），不在本服务范围内。

- 端口：`8094`（环境变量 `PORT` 可改）
- 健康检查：`GET /actuator/health`
- 数据库：独立库 `mock_map`（与主库同一个 MySQL 实例），表 `region_center`（省市区中心点）、`test_poi`（测试 POI）、`call_log`（调用记录），Flyway 自动建表和导入数据
- 本地运行：`cd mock-services && AMAP_KEY=... MYSQL_PASSWORD=... mvn -pl map spring-boot:run`（JDK 25）

## 配置

| 环境变量 | 说明 | 默认 |
|---|---|---|
| `AMAP_KEY` | 调用方的 Web 服务 Key | 无，缺失时启动失败 |
| `AMAP_PRIVATE_KEY` | 数字签名私钥；配置后每个请求都必须带正确的 `sig`（等同于在高德控制台开启数字签名） | 空 = 不校验 `sig` |
| `AMAP_MOCK_DEFAULT_IP_ADCODE` | 没命中映射的公网 IP 定位到的区划 | `310000`（上海） |
| `AMAP_MOCK_IP_MAPPINGS` | IP 定位映射，逗号分隔的 `IP 或 CIDR=adcode`，例如 `114.247.50.0/24=110000,1.2.3.4=330100`；格式不对时启动失败 | 空 |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_DATABASE` / `MYSQL_USER` / `MYSQL_PASSWORD` | 数据库 | `localhost` / `3306` / `mock_map` / `chain_store` / 无 |

后端的 `AMAP_KEY` / `AMAP_PRIVATE_KEY` 必须与这里一致。

## 数据

### 省市区中心点（`region_center`）

- 编码、名称、层级与后端 `sys_region`（国家统计局 2023 年区划代码，不含港澳台）**完全一致**，`RegionCenterDataTest` 会校验两边的迁移脚本；后端更新区划数据后要重新生成这里的脚本。
- 坐标来源：[xiangyuecn/AreaCity-JsSpider-StatsGov](https://github.com/xiangyuecn/AreaCity-JsSpider-StatsGov) `2023.240319.250114` 版发布包里的 `ok_geo.csv`（省市区中心点，高德 GCJ-02 坐标系）和 `ok_data_level3.csv`（拼音），**MIT License**（Copyright (c) 2019 xiangyuecn）。该数据集的坐标采集自高德地图行政区域查询。
- 3348 个区划里 3212 个有数据集坐标；其余 136 个（主要是经济技术开发区、高新区等统计用区划，以及"省直辖县级行政区划"这类虚拟的市级）用上级的中心点代替，标 `approximate=1`，逆地理编码不会落到这些区划上。
- 生成方法：下载上面两个文件解压后运行
  `python3 -I scripts/gen_region_center.py ok_geo.csv ok_data_level3.csv ../../backend/app/src/main/resources/db/migration/V202612151831__common_init_region_data.sql > src/main/resources/db/migration/V<新时间戳>__…sql`
  （已合并的迁移脚本不能改，数据有变化时新增一个脚本先清表再导入）。

### 测试 POI（`test_poi`）

初始化了 14 个：上海静安寺、新天地附近的写字楼、商场、地铁站，4 家虚构的"链店示例·…"门店，以及北京的方恒国际中心（高德文档里的示例地址）。坐标是 GCJ-02 的近似值，只用于开发测试。网页上可以增删改，改完马上生效。

## 接口（高德协议）

都是 `GET`，参数放查询串，返回 JSON。和高德一样：**出错也是 HTTP 200**，看 `status`（`1` 成功 / `0` 失败）、`info`、`infocode`；**有值的字段是字符串，没有值的字段是空数组 `[]`**；数字也以字符串返回（如 `"count":"1"`）。

校验顺序：`key`（缺失或不对 → `INVALID_USER_KEY` 10001）→ 数字签名（开启时 `sig` 缺失或不对 → `INVALID_USER_SIGNATURE` 10007）→ 参数（必填参数缺失 → `MISSING_REQUIRED_PARAMS` 20001；格式不对 → `INVALID_PARAMS` 20000）。其他 `/v3/**` 路径返回 `SERVICE_NOT_AVAILABLE` 10002。

**数字签名**：`sig = MD5(按参数名升序排列的 "参数名=参数值" 用 & 连接（包括 key，不包括 sig） + 私钥)`，参数值用 UTF-8 原文、不做 URL 编码；请求时参数值再做 URL 编码。`sig` 大小写都接受。

### `GET /v3/geocode/geo` 地理编码

参数：`key`、`address`（必填）、`city`（可选：中文名 / 简称、全拼、adcode）、`sig`。

识别规则（结果只取决于输入和数据，**同一地址每次返回同一个坐标**）：

1. 先找测试 POI：地址里含某个 POI 的门牌地址（如"南京西路1618号"）→ 返回 POI 坐标，`level=门牌号`；含 POI 名称 → `level=兴趣点`。地址开头识别出的省市区、`city` 参数与 POI 不一致时不用这个 POI。
2. 再按地址开头识别省 / 市 / 区县，**识别到哪一级就返回那一级的中心点**，`level` 如实标为 `省` / `市` / `区县`（后面的街道门牌认不出也是区县级）。省、市可以写简称（"上海静安区"、"广东东莞市"），区县要写全称；简称只在后面紧跟下级区划或地址到此结束时才算（"南京西路"不会被认成南京市）。同名区县（如两个朝阳区）优先取 `city` 里的，否则取编码小的。
3. 都认不出：`count=0`、`geocodes=[]`。

```json
{"status":"1","info":"OK","infocode":"10000","count":"1","geocodes":[{
  "formatted_address":"上海市静安区南京西路1618号","country":"中国","province":"上海市","citycode":[],"city":"上海市",
  "district":"静安区","township":[],"neighborhood":{"name":[],"type":[]},"building":{"name":[],"type":[]},
  "adcode":"310106","street":"南京西路","number":"1618号","location":"121.444726,31.224391","level":"门牌号"}]}
```

直辖市的 `city` 是直辖市名；省直辖县级市（如济源）的 `city` 是县级市自己的名字；不设区的市（东莞、中山、儋州）`district` 为 `[]`。

### `GET /v3/geocode/regeo` 逆地理编码

参数：`key`、`location`（必填，"经度,纬度"）、`extensions`（`base` 默认 / `all`）、`radius`（附近 POI 半径，0~3000，默认 1000）、`poitype`（POI 分类码，`|` 分隔）、`sig`。

- 附近 200 米内有测试 POI：按这个 POI 所在区县，`formatted_address` = 省市区 + POI 名称，`building` 填这个 POI；
- 否则落到**中心点离坐标最近的区县**（不设区的市算作区县）。
- `streetNumber` 取半径内最近的、地址是"XX路XX号"格式的测试 POI。
- `extensions=all` 时另返回 `pois`（半径内的测试 POI，按距离升序，最多 20 个，可按 `poitype` 过滤）和空的 `roads`、`roadinters`、`aois`。
- 直辖市、省直辖县级市的 `addressComponent.city` 为 `[]`（与高德文档一致）。
- 坐标不在中国范围内（粗略矩形）：`INSUFFICIENT_ABROAD_PRIVILEGES` 20011。

### `GET /v3/ip` IP 定位

参数：`key`、`ip`（可选，不传取请求来源 IP；在反向代理后时识别 `X-Forwarded-For`）、`sig`。

- 局域网 IP（10/8、172.16/12、192.168/16、127/8、169.254/16、100.64/10）：`province="局域网"`，其他字段 `[]`；
- 非法 IP、IPv6：各字段 `[]`；
- 其他 IP 按 `AMAP_MOCK_IP_MAPPINGS` 定位，没命中的定位到 `AMAP_MOCK_DEFAULT_IP_ADCODE`。`rectangle` 是城市中心点经度 ±0.25°、纬度 ±0.2° 的近似矩形。

```json
{"status":"1","info":"OK","infocode":"10000","province":"上海市","city":"上海市","adcode":"310000","rectangle":"121.223473,31.031709;121.723473,31.431709"}
```

### `GET /v3/assistant/inputtips` 输入提示

参数：`key`、`keywords`（必填）、`city`、`citylimit`（`true` 时只返回 `city` 里的）、`location`（按距离排序）、`type`（POI 分类码）、`datatype`（只有 `all` / `poi` 有数据）、`sig`。

返回顺序：名称以关键词开头的市 / 区县 → 名称或地址含关键词的测试 POI（`city` 里的优先，给了 `location` 按距离）→ 名称含关键词的其他市 / 区县，最多 10 条。区划类提示的 `id`、`location`、`address` 为 `[]`。

```json
{"status":"1","info":"OK","infocode":"10000","count":"2","tips":[
  {"id":[],"name":"静安区","district":"上海市静安区","adcode":"310106","location":[],"address":[],"typecode":"190105","city":[]},
  {"id":"MOCK000001","name":"静安寺","district":"上海市静安区","adcode":"310106","location":"121.445341,31.22345","address":"南京西路1686号","typecode":"110205","city":[]}]}
```

## 网页 `GET /`

- **调用记录**：最近 50 次调用（接口、参数、来源 IP、成功 / 失败与 infocode、耗时），可按接口筛选、展开看响应原文，每 5 秒自动刷新。`key`、`sig` 只显示前 4 位。默认保留最近 2000 条。
- **测试 POI**：列表、新增、编辑、删除（名称、类型、分类码、区县编码、地址、坐标、电话）。

给自动化测试用的接口（不是高德的接口，不校验 key）：`GET /api/calls?api=&limit=`、`GET /api/pois`、`POST /api/pois`、`PUT /api/pois/{id}`、`DELETE /api/pois/{id}`。

## 与真实高德的差别

- 只返回 JSON（忽略 `output=XML` 和 `callback`）；只支持 `GET`。
- 没有街道、乡镇、道路、商圈、AOI 数据：地理编码最细到区县（测试 POI 除外），`township`、`citycode`、`businessAreas`、`roads` 等为空数组。没有城市电话区号（`citycode`）数据，所以 `city` 参数不支持区号。
- 逆地理编码按"最近的区县中心点"定区县，靠近区县边界时可能落到相邻区县；不支持 `roadlevel`、`homeorcorp`。
- 输入提示只有测试 POI 和区划，没有公交站点 / 线路。
- `city` 参数认不出时按全国范围处理。
- 没有模拟配额、QPS 限流、IP 白名单等错误。

> 网页和 `/api` 接口不需要 Key：模拟服务只用于开发和测试环境，不要暴露到公网。
