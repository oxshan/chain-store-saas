#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
exec python3 -I -u - "$@" <<'PYTHON'
import datetime as dt
import fcntl
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time


def require(condition, message):
    if not condition:
        sys.exit("拒绝执行：" + message)


require(sys.argv[1:] in ([], ["--init"]), "只支持 --init 或无参数复跑，不接受目标地址")
require(os.environ.get("SPRING_PROFILES_ACTIVE") == "dev", "必须显式设置 SPRING_PROFILES_ACTIVE=dev")
for key in ("DOCKER_HOST", "DOCKER_CONTEXT", "COMPOSE_FILE", "COMPOSE_PROJECT_NAME", "BASE_URL",
            "API_BASE_URL", "DEMO_BASE_URL", "SEED_BASE_URL", "BACKEND_URL", "SMS_MOCK_URL", "MYSQL_HOST",
            "REDIS_HOST", "ROCKETMQ_ENDPOINTS", "SPRING_DATASOURCE_URL", "SPRING_APPLICATION_JSON",
            "WECHATPAY_BASE_URL", "WECHATPAY_NOTIFY_URL", "WECHATPAY_MOCK_PUBLIC_URL", "KUAIDI100_URL",
            "LOGISTICS_CALLBACK_URL"):
    require(not os.environ.get(key), f"请移除外部目标设置 {key}")

root = Path.cwd()
work = root / "target/seed-demo"
state_file = work / "state.json"
config_file = work / "compose.json"
clean_env = {key: os.environ[key] for key in ("PATH", "HOME")}
cashier = "http://mock-wechatpay:8091"
notify = "http://backend:8080/api/callback/v1/payments/wechat"


def run(*args, env=clean_env, input=None):
    return subprocess.check_output(args, env=env, input=input, text=True, timeout=300).strip()


endpoint = run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
require(endpoint.startswith("unix:///") and Path(endpoint[7:]).is_socket(), "Docker 必须使用本机 Unix socket")


def docker(*args, **kwargs):
    return run("docker", "--host", endpoint, *args, **kwargs)


def save():
    temporary = work / "state.tmp"
    temporary.write_text(json.dumps(state))
    temporary.replace(state_file)


def prepare():
    require(not work.exists(), f"{work} 已存在，请无参数复跑")
    project = "f21-" + secrets.token_hex(10)
    print("准备独立 dev 项目", project)
    env = dict(clean_env, SPRING_PROFILES_ACTIVE="dev", PLATFORM_ADMIN_USERNAME="f21admin")
    for key in ("MYSQL_ROOT_PASSWORD MYSQL_PASSWORD REDIS_PASSWORD JWT_PLATFORM_SECRET JWT_MERCHANT_SECRET "
                "JWT_CUSTOMER_SECRET PLATFORM_ADMIN_PASSWORD SMS_MOCK_APP_SECRET KUAIDI100_CUSTOMER "
                "KUAIDI100_KEY LOGISTICS_CALLBACK_SALT AMAP_KEY").split():
        env[key] = secrets.token_hex(24)
    env.update(line.split("=", 1) for line in run("scripts/gen-wechatpay-mock-keys.sh").splitlines())
    config = json.loads(docker("compose", "--env-file", "/dev/null", "-p", project, "-f",
                               "deploy/docker-compose.yml", "config", "--format", "json", env=env))
    services = config["services"]
    del services["admin-web"]
    services["backend"]["environment"]["WECHATPAY_NOTIFY_URL"] = notify
    services["mock-wechatpay"]["environment"]["WECHATPAY_MOCK_PUBLIC_URL"] = cashier
    services["backend"]["environment"]["BITIFUL_ENDPOINT"] = "http://127.0.0.1:1"
    config["networks"]["default"]["internal"] = True
    config["networks"]["web"] = {}
    for name, service in services.items():
        service.pop("ports", None)
        service["restart"] = "no"
        if name in ("mall-h5", "mock-sms"):
            service["networks"]["web"] = None
            service["ports"] = ["127.0.0.1::" + ("80" if name == "mall-h5" else "8092")]
        if "build" not in service:
            continue
        del service["build"]
        if name == "mall-h5":
            require((root / "mall-h5/dist/index.html").is_file(), "请先构建 mall-h5")
            service.update(image="nginx:1.29-alpine", volumes=[
                f"{root}/mall-h5/dist:/usr/share/nginx/html:ro",
                f"{root}/mall-h5/nginx.conf:/etc/nginx/templates/default.conf.template:ro"])
        else:
            jar = (root / "backend/app/target/chain-store-app.jar" if name == "backend"
                   else root / f"mock-services/{name.removeprefix('mock-')}/target/{name}.jar")
            require(jar.is_file(), f"请先构建 {jar.name}")
            service.update(image="eclipse-temurin:25-jre", volumes=[f"{jar}:/app.jar:ro"],
                           command=["java", "-jar", "/app.jar"])
    work.mkdir(parents=True, mode=0o700)
    config_file.write_text(json.dumps(config))
    docker("compose", "--env-file", "/dev/null", "-p", project, "-f", str(config_file),
           "up", "-d", "--no-build", "--pull", "never", "--wait", "--wait-timeout", "240")
    ids = docker("ps", "--no-trunc", "--filter", f"label=com.docker.compose.project={project}",
                 "--format", "{{.ID}}").splitlines()
    state.update(project=project, ids=ids, password=env["PLATFORM_ADMIN_PASSWORD"])
    save()


def check_instance():
    project = state["project"]
    require(re.fullmatch("f21-[0-9a-f]{20}", project), "无效的项目标记")
    network = json.loads(docker("network", "inspect", project + "_default"))[0]
    ids = state["ids"]
    require(network["Internal"] and set(network["Containers"]) == set(ids)
            and all(re.fullmatch("[a-f0-9]{64}", item) for item in ids), "隔离网络成员变化")
    services = {}
    for item in json.loads(docker("inspect", *ids)):
        labels = item["Config"]["Labels"]
        require(labels["com.docker.compose.project"] == project and item["State"]["Running"],
                "实例已更换或停止")
        name = labels["com.docker.compose.service"]
        expected = {project + "_default"}
        if name in ("mall-h5", "mock-sms"):
            expected.add(project + "_web")
        require(set(item["NetworkSettings"]["Networks"]) == expected, f"{name} 网络不匹配")
        services[name] = item
    for name, mount in (("mysql", "mysql-data"), ("redis", "redis-data"), ("rocketmq-broker", "rocketmq-store")):
        volumes = [entry["Name"] for entry in services[name]["Mounts"] if entry["Type"] == "volume"]
        require(project + "_" + mount in volumes, f"{name} 不是独立卷")
    web = json.loads(docker("network", "inspect", project + "_web"))[0]
    require(set(web["Containers"]) == {services[name]["Id"] for name in ("mock-sms", "mall-h5")},
            "本地端口网络成员变化")
    backend = services["backend"]["Config"]
    require(backend["Cmd"] == ["java", "-jar", "/app.jar"]
            and "BACKEND_URL=http://backend:8080" in services["mall-h5"]["Config"]["Env"]
            and "MYSQL_HOST=mysql" in services["mock-sms"]["Config"]["Env"], "服务目标异常")
    require(f"WECHATPAY_MOCK_PUBLIC_URL={cashier}" in services["mock-wechatpay"]["Config"]["Env"],
            "模拟收银台配置异常")
    for setting in ("SPRING_PROFILES_ACTIVE=dev", "MYSQL_HOST=mysql", "REDIS_HOST=redis",
                    f"WECHATPAY_NOTIFY_URL={notify}", "LOGISTICS_CALLBACK_URL=http://backend:8080/api/callback/v1/logistics/kuaidi100",
                    "ROCKETMQ_ENDPOINTS=rocketmq-broker:8081", "SMS_MOCK_URL=http://mock-sms:8092",
                    "AMAP_URL=http://mock-map:8094", "WECHATPAY_BASE_URL=http://mock-wechatpay:8091",
                    "KUAIDI100_URL=http://mock-logistics:8093", "PLATFORM_ADMIN_USERNAME=f21admin"):
        require(setting in backend["Env"], "后端 dev 配置与隔离实例不符")

    def port(name, target):
        bindings = services[name]["NetworkSettings"]["Ports"][target + "/tcp"]
        require(len(bindings) == 1 and bindings[0]["HostIp"] == "127.0.0.1", "只允许本机回环端口")
        return int(bindings[0]["HostPort"])

    return port("mall-h5", "80"), port("mock-sms", "8092"), services["mall-h5"]["Id"]


state = {}
require(not work.is_symlink() and work.resolve() == work, "状态目录不能使用符号链接")
lock = os.open(root, os.O_RDONLY)
try:
    fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
except BlockingIOError:
    sys.exit("已有演示脚本在运行")
if sys.argv[1:]:
    prepare()
else:
    require(state_file.is_file() and not state_file.is_symlink(), "没有本工作区创建的隔离实例，请先使用 --init")
    state = json.loads(state_file.read_text())
web_port, sms_port, web_id = check_instance()
print("隔离检查通过", state["project"], web_port, sms_port)


def request(port, method, path, body=None, headers=None):
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=15)
    try:
        connection.request(method, path, None if body is None else json.dumps(body), headers or {})
        response = connection.getresponse()
        if response.status != 200:
            raise RuntimeError(f"{method} {path.split('?')[0]} HTTP {response.status}")
        return json.load(response)
    finally:
        connection.close()


class Api:
    def __init__(self, realm):
        self.base = f"/api/{realm}/v1"
        self.token = ""
        self.writes = 0

    def call(self, path, body=None, method=None, *, key=None):
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        if body is not None:
            if key or "bizNo" in body:
                headers["Idempotency-Key"] = key or body["bizNo"]
            if not path.startswith("/auth/"):
                self.writes += 1
        result = request(web_port, method or ("GET" if body is None else "POST"),
                         self.base + path, body, headers)
        require(result["code"] == 0, f"{path} {result['code']} {result['msg']}")
        return result["data"]

    def page(self, path):
        data = self.call(path + ("&" if "?" in path else "?") + "pageSize=100")
        require(len(data["list"]) == int(data["total"]), f"{path} 超出演示数据范围")
        return data["list"]

    def ensure(self, path, body, *, key="name", rows=None):
        existing = rows if rows is not None else self.page(path)
        matches = [row for row in existing if row[key] == body[key]]
        require(len(matches) <= 1, f"{path} 演示记录不唯一")
        return matches[0] if matches else self.call(path, body)

    def sms_login(self, phone):
        session = state.get(phone)
        if not session or time.time() >= session["until"]:
            self.call("/auth/sms-code", {"phone": phone, **({"scene": "LOGIN"} if self is mall else {})})
            message = request(sms_port, "GET", "/api/messages/latest?phone=" + phone)
            code = re.search(r"[0-9]{6}", message["content"])
            require(message["phone"] == phone and message["templateCode"] == "LOGIN_CODE" and code,
                    "未收到本地登录验证码")
            result = self.call("/auth/login-by-sms", {"phone": phone, "code": code.group()})
            login = result if self is mall else result["session"]
            state[phone] = session = {"token": login["token"], "until": time.time() + 36000}
            save()
        self.token = session["token"]


platform = Api("platform")
merchant = Api("merchant")
mall = Api("mall")
owner = "13900002101"
customer = "13900002102"
now = dt.datetime.now(dt.timezone(dt.timedelta(hours=8))).replace(microsecond=0)
expires = (now + dt.timedelta(days=365)).isoformat()


def onboard():
    platform.token = platform.call("/auth/login", {"username": "f21admin", "password": state["password"]})["token"]
    plan = platform.ensure("/plans", dict(name="橘子连锁演示版", maxStores=10, maxProducts=100))
    path = "/merchant-applications"
    applications = platform.page(path)
    if not applications:
        mall.call(path, dict(companyName="橘子蛋糕演示有限公司", licenseNo="DEMO00000000000021",
                             contactName="橘子店长", contactPhone=owner, shopName="橘子蛋糕", businessMode="CHAIN"))
        applications = platform.page(path)
    require(len(applications) == 1, "申请数量异常")
    detail = path + "/" + applications[0]["id"]
    shop = platform.call(detail)
    require(shop["contactPhone"] == owner and shop["shopName"] == "橘子蛋糕" and shop["businessMode"] == "CHAIN",
            "申请并非预期的演示商户")
    if shop["status"] == "PENDING":
        platform.call(detail + "/approve", dict(planId=plan["id"], planExpireAt=expires))
        shop = platform.call(detail)
    require(shop["status"] == "APPROVED", "申请未通过")
    mall.base += "/" + shop["shopCode"]
    merchant.sms_login(owner)
    progress = merchant.call("/shop-setup/progress")
    require(progress["shopCode"] == shop["shopCode"] and progress["inventoryMode"] == "PER_STORE",
            "当前账号或库存模式不匹配")
    if not progress["inventoryModeLocked"]:
        merchant.call("/shop-setup/inventory-mode", dict(inventoryMode="PER_STORE"))
    if not progress["expressEnabled"] and not progress["pickupEnabled"]:
        merchant.call("/shop-setup/fulfillment", dict(expressEnabled=True, pickupEnabled=True), "PUT")
    return shop["shopCode"]


def stores():
    locations = merchant.call("/locations")
    weekdays = list(range(1, 8))
    result = []
    for index, (name, code, district, address, lat, lng) in enumerate([
        ("静安寺烘焙坊", "JA", "310106", "南京西路 21 号（演示）", 31.2231, 121.4455),
        ("新天地手作店", "XTD", "310101", "太仓路 21 号（演示）", 31.2194, 121.4754),
        ("徐家汇店", "XJH", "310104", "漕溪北路 21 号（演示）", 31.1941, 121.4365),
    ], 1):
        store = merchant.ensure("/locations", dict(
            type="STORE", name=name, code=code, provinceCode="310000", cityCode="310100",
            districtCode=district, address=address, lat=lat, lng=lng, phone=f"1390000211{index}",
            businessHours=[dict(weekday=day, open="09:00", close="21:00") for day in weekdays],
            pickupEnabled=True), key="code", rows=locations)
        require(store["name"] == name and store["pickupEnabled"], "门店编码冲突或自提已关闭")
        path = f"/locations/{store['id']}/pickup-slot-rules"
        if not merchant.call(path):
            merchant.call(path, dict(rules=[dict(weekdays=weekdays, startTime="10:00", endTime="20:00",
                                                  slotMinutes=60, capacityPerSlot=10 * index)]), "PUT")
        result.append(store)
    return result


catalog = {
    "生日蛋糕": [("橘子云朵生日蛋糕", 16700), ("莓果花园生日蛋糕", 18700), ("榛子可可生日蛋糕", 20700)],
    "慕斯": [("白桃乌龙慕斯", 5800), ("青柠酸奶慕斯", 4800)],
    "千层": [("抹茶红豆千层", 8800), ("香草栗子千层", 9800)],
    "切块": [("黑森林切块", 3300), ("海盐芝士切块", 2900)],
    "面包": [("橙皮核桃欧包", 2600), ("北海道牛奶吐司", 3100), ("黄油海盐卷", 1100)],
}


def products():
    freight = merchant.ensure("/freight-templates", dict(
        name="橘子面包配送 · 满99包邮", chargeType="BY_PIECE", freeThresholdAmount=9900,
        rules=[dict(regionCodes=[], isDefault=True, deliverable=True, firstUnit=1, firstFeeAmount=1000,
                    additionalUnit=1, additionalFeeAmount=200)]))
    categories = merchant.call("/categories")
    existing = merchant.page("/hq-products")
    entries, groups, ids = [], [], []
    for sort, (name, items) in enumerate(catalog.items()):
        category = merchant.ensure("/categories", dict(name=name, sort=sort), rows=categories)
        entries.append(dict(categoryId=category["id"], name=name))
        group = []
        for title, price in items:
            birthday = name == "生日蛋糕"
            bread = name == "面包"
            skus = [dict(price=price)]
            options = []
            if birthday:
                skus = [dict(spec={"尺寸": size, "口味": flavor}, price=price + extra + fee)
                        for size, extra in [("6寸", 0), ("8寸", 6000)]
                        for flavor, fee in [("原味奶油", 0), ("海盐奶油", 1000)]]
                options = [dict(name="蜡烛", type="SELECT", required=False, choices=["彩色蜡烛", "数字蜡烛"]),
                           dict(name="生日牌", type="TEXT", required=False)]
            product = merchant.ensure("/hq-products", dict(
                title=title, categoryId=category["id"], sort=len(ids), sevenDayReturn=False,
                detailHtml=f"<p>{title} · {'当日烘焙，常温保存' if bread else '取货后请冷藏，当日食用风味更佳'}。</p>",
                fulfillmentType="BOTH" if bread else "PICKUP_ONLY", freightTemplateId=freight["id"] if bread else None,
                presaleLeadMinutes=240 if birthday else 120 if name in ("慕斯", "千层") else 0,
                skus=skus, options=options), key="title", rows=existing)
            ids.append(product["id"])
            group.append(product["id"])
        groups.append(dict(title=name, hqProductIds=group))
    if not merchant.call("/decoration/home")["publishedAt"]:
        merchant.call("/decoration/home", dict(notice="生日蛋糕请提前 4 小时预订，门店自提 10:00–20:00",
                                                categoryEntries=entries, productGroups=groups), "PUT")
    return ids


def distribute(ids, branches):
    def wait_for_sync():
        for attempt in range(90):
            tasks = merchant.page("/sync-tasks")
            require(not any(task["failed"] for task in tasks), "存在失败的下发任务，请检查本地 RocketMQ")
            if all(task["status"] == "SUCCESS" for task in tasks):
                return
            time.sleep(2)
        sys.exit("仍在同步，请稍后复跑，未重新下发")

    wait_for_sync()
    locations = {}
    for branch in branches:
        location = branch["id"]
        copies = merchant.page("/branch-products?locationId=" + location)
        missing = tuple(product for product in ids if not any(row["hqProductId"] == product for row in copies))
        if missing:
            locations.setdefault(missing, []).append(location)
    for missing, targets in locations.items():
        merchant.call("/hq-products/distribute", dict(hqProductIds=missing, locationIds=targets))
        print(f"下发 {len(missing)} 款 × {len(targets)} 店，等待同步")
    if locations:
        wait_for_sync()


def stock_store(store, index, ids):
    location = store["id"]
    query = "?locationId=" + location
    copies = merchant.page("/branch-products" + query)
    stocked = {row["skuId"] for row in merchant.page("/inventory/ledgers" + query)}
    stocked.update(row["skuId"] for row in merchant.page("/inventory/stocks" + query) if row["available"])
    for copy in copies:
        if copy["hqProductId"] not in ids:
            continue
        path = "/branch-products/" + copy["id"]
        skus = merchant.call(path)["skus"]
        prices = [dict(hqSkuId=sku["hqSkuId"], price=sku["hqPrice"] + index * 100)
                  for sku in skus if not sku["priceOverridden"] and sku["price"] == sku["hqPrice"]
                  and sku["id"] not in stocked]
        if prices:
            merchant.call(path, dict(skus=prices), "PUT")
        for sku in skus:
            if sku["id"] not in stocked:
                merchant.call("/inventory/stocks/adjust", dict(
                    locationId=location, skuId=sku["id"], quantity=4 * (index + 1),
                    bizType="MANUAL_IN", bizNo=f"F21-{location}-{sku['id']}", reason="橘子蛋糕演示初始库存"))


def marketing():
    start = (now - dt.timedelta(days=1)).isoformat()
    merchant.ensure("/coupons", dict(
        name="橘子尝鲜券 · 满60减6", type="AMOUNT_OFF", thresholdAmount=6000, discountAmount=600,
        storeScope="ALL", productScope="ALL", validType="FIXED", validStart=start, validEnd=expires,
        totalQty=100, perCustomerLimit=1))
    merchant.ensure("/full-reductions", dict(
        name="甜蜜分享 · 满200减20", tiers=[dict(thresholdAmount=20000, reduceAmount=2000)],
        storeScope="ALL", productScope="ALL", startAt=start, endAt=expires))


def address():
    mall.sms_login(customer)
    addresses = mall.call("/addresses")
    mall.ensure("/addresses", dict(
        receiverName="演示顾客", receiverPhone=customer, provinceCode="310000", cityCode="310100",
        districtCode="310106", detail="演示路 21 号 301 室", isDefault=not addresses),
        key="detail", rows=addresses)


def place_order(kind, location, sku, key):
    orders = merchant.page("/orders?fulfillmentType=" + kind)
    require(len(orders) <= 1, "同类订单不唯一")
    if kind not in state:
        require(not orders, "发现非本次演示订单")
        body = dict(storeId=location, fulfillmentType=kind, items=[dict(hqSkuId=sku["hqSkuId"], qty=1)])
        if kind == "PICKUP":
            date = (now.date() + dt.timedelta(days=1)).isoformat()
            slot = mall.call(f"/locations/{location}/pickup-slots?date={date}")[0]
            delivery = dict(pickupDate=date, pickupSlotStart=slot["start"], pickupSlotEnd=slot["end"])
        else:
            receiver, = mall.call("/addresses")
            body["provinceCode"] = receiver["provinceCode"]
            delivery = dict(addressId=receiver["id"])
        preview = mall.call("/orders/preview", body)
        body.pop("provinceCode", None)
        state[kind] = dict(body, **delivery, buyerRemark=key, clientExpectedPayAmount=preview["totals"]["payAmount"])
        save()
    body = state[kind]
    progress = state.setdefault("orders", {}).setdefault(kind, {})
    if orders:
        order = orders[0]
    else:
        require("path" not in progress, "已记录的订单不可见，停止补单")
        order = mall.call("/orders", body, key=key)
    path = "/orders/" + order["shopOrderId"]
    detail = mall.call(path)
    require(detail["buyerRemark"] == key and detail["locationId"] == location and detail["fulfillmentType"] == kind
            and detail["quantity"] == 1 and detail["items"][0]["skuId"] == sku["skuId"]
            and detail["payAmount"] == body["clientExpectedPayAmount"] > 0
            and progress.get("path", path) == path, "演示订单与预期不符")
    if "path" not in progress:
        progress["path"] = path
        save()
    return detail, progress


def pay(order, progress, key):
    pay_id = order["payOrderId"]
    path = f"/orders/{pay_id}/payment-status"
    status = mall.call(path)
    if status["pollState"] == "PENDING":
        if "payment" not in progress:
            payment = mall.call("/payments", dict(payOrderId=pay_id, scene="H5"), key=key + "-pay")
            require(payment["payOrderId"] == pay_id and int(payment["amount"]) == order["payAmount"],
                    "模拟支付单不符")
            progress["payment"] = dict(number=payment["payNo"], url=payment["payUrl"])
            save()
        payment = progress["payment"]
        match = re.fullmatch(re.escape(cashier) + r"/cashier\?prepay_id=([A-Za-z0-9_-]+)", payment["url"] or "")
        require(match and status["latestPayNo"] in (None, payment["number"]), "模拟支付目标或支付单不符")
        form = "prepay_id=" + match[1] + "\n"
        page = docker("exec", "-i", web_id, "sh", "-ec",
                      f'read -r form; wget -T 10 -qO- "{cashier}/cashier?$form"', input=form)
        if 'formaction="/cashier/pay"' in page:
            mall.writes += 1
            page = docker("exec", "-i", web_id, "sh", "-ec",
                          f'read -r form; wget -T 10 -qO- --post-data="$form" {cashier}/cashier/pay', input=form)
        require("支付成功" in page or "订单已支付" in page, "模拟收银台未确认，停止支付")
        for attempt in range(30):
            status = mall.call(path)
            if status["pollState"] != "PENDING":
                break
            time.sleep(1)
    require(status["pollState"] == status["latestPaymentStatus"] == "SUCCESS"
            and status["latestPayNo"] == progress.get("payment", {}).get("number")
            and status["shopOrderId"] == order["shopOrderId"] and status["payAmount"] == order["payAmount"],
            "支付未成功，请检查模拟回调后复跑")


def fulfill(kind, store, product):
    location = store["id"]
    sku = mall.call(f"/catalog/products/{product}?storeId={location}")["skus"][0]
    key = "F21-" + kind + "-" + location
    order, progress = place_order(kind, location, sku, key)
    pay(order, progress, key)
    path = progress["path"]
    detail = mall.call(path)
    if detail["status"] == "PAID":
        if kind == "PICKUP":
            for attempt in range(60):
                if detail["pickupCode"]:
                    break
                time.sleep(1)
                detail = mall.call(path)
            require(detail["pickupCode"], "核销码尚未生成，请检查本地 RocketMQ 后复跑")
            merchant.call("/pickups/verify", dict(code=detail["pickupCode"]["code"]), key=key + "-verify")
        else:
            item = detail["items"][0]
            merchant.call(path + "/shipments", dict(companyCode="SF", waybillNo="SF" + location,
                          items=[dict(itemOrderId=item["itemOrderId"], quantity=1)]), key=key + "-ship")
        detail = mall.call(path)
    if kind == "PICKUP":
        created = dt.datetime.fromisoformat(detail["createdAt"]).astimezone(now.tzinfo).date()
        records = merchant.page(f"/pickups/records?from={created}")
        require(detail["status"] in ("RECEIVED", "COMPLETED") and len(records) == 1
                and records[0]["shopOrderId"] == order["shopOrderId"], "核销记录异常")
    else:
        require(detail["status"] in ("SHIPPED", "RECEIVED", "COMPLETED") and len(detail["shipments"]) == 1
                and detail["items"][0]["shippedQty"] == 1, "发货记录异常")
    print(f"{store['name']} {kind} 模拟支付 {detail['payAmount']} 分，{detail['status']}，履约 1 次")
    return order["orderNo"]


def verify(ids, branches, deductions):
    require(len(mall.call("/stores")) == len(branches), "C 端门店数量不符")
    for client, paths in ((platform, ["/plans", "/merchant-applications", "/merchants"]),
                          (merchant, ["/freight-templates", "/coupons", "/full-reductions"])):
        for path in paths:
            require(len(client.page(path)) == 1, f"{path} 数量不符")
    require(len(mall.call("/addresses")) == 1 and len(mall.call("/catalog/categories")) == 5,
            "地址或分类数量不符")
    print(f"套餐、申请、商户、运费模板、优惠券、满减、顾客地址各 1，分类 5，下发任务 {len(merchant.page('/sync-tasks'))}")
    tomorrow = (now.date() + dt.timedelta(days=1)).isoformat()
    for store in branches:
        location = store["id"]
        rules = merchant.call(f"/locations/{location}/pickup-slot-rules")
        slots = mall.call(f"/locations/{location}/pickup-slots?date={tomorrow}")
        require(len(rules) == 1 and len(slots) == len({slot["start"] for slot in slots}) == 10, "自提时段不符")
        cards = mall.call("/catalog/products?storeId=" + location)["list"]
        require(len(cards) == len(ids) and {card["hqProductId"] for card in cards} == set(ids), "C 端商品不完整")
        stocks = merchant.page("/inventory/stocks?locationId=" + location)
        ledgers = merchant.page("/inventory/ledgers?locationId=" + location)
        total = sum(row["available"] for row in stocks)
        require([(row["bizNo"], row["changeQty"]) for row in ledgers if row["bizType"] == "ORDER_DEDUCT"]
                == deductions.get(location, []), "订单扣减流水异常")
        require(len(stocks) == 21 and {row["skuId"] for row in stocks} == {row["skuId"] for row in ledgers}
                and total == sum(card["totalStock"] for card in cards), "库存记录、流水与 C 端不符")
        cake = mall.call(f"/catalog/products/{ids[0]}?storeId={location}")
        require(len(cake["skus"]) == 4 and cake["presaleLeadMinutes"] == 240
                and len(cake["skus"][0]["options"]) == 2, "生日蛋糕规格、预订时长或可选项不符")
        print(f"{store['name']}：{len(cards)} 款，{len(stocks)} SKU，流水 {len(ledgers)} 笔，库存 {total}，"
              f"自提 {len(rules)} 条规则 / 明日 {len(slots)} 段，橘子云朵 ¥{cake['minPrice']/100:g} 起，余 {cake['totalStock']}")
    print("业务写请求", sum(client.writes for client in (merchant, platform, mall)))


shop_code = onboard()
branches = stores()
ids = products()
distribute(ids, branches)
for index, store in enumerate(branches, 1):
    stock_store(store, index, ids)
marketing()
address()
deductions = {}
for kind, store, product in [("PICKUP", branches[0], ids[0]), ("EXPRESS", branches[1], ids[-1])]:
    deductions[store["id"]] = [(fulfill(kind, store, product), -1)]
verify(ids, branches, deductions)
print(f"http://127.0.0.1:{web_port}/s/{shop_code}")
print(f"本地短信 http://127.0.0.1:{sms_port}/")
PYTHON
