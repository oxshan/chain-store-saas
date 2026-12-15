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
            "API_BASE_URL", "SMS_MOCK_URL", "MYSQL_HOST", "REDIS_HOST", "ROCKETMQ_ENDPOINTS"):
    require(not os.environ.get(key), f"请移除外部目标设置 {key}")

root = Path.cwd()
work = root / "target/seed-demo"
state_file = work / "state.json"
config_file = work / "compose.json"
clean_env = {key: os.environ[key] for key in ("PATH", "HOME")}


def run(*args, env=clean_env):
    return subprocess.check_output(args, env=env, text=True, timeout=300).strip()


endpoint = run("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
require(endpoint.startswith("unix:///") and Path(endpoint[7:]).is_socket(), "Docker 必须使用本机 Unix socket")


def docker(*args, **kwargs):
    return run("docker", "--host", endpoint, *args, **kwargs)


def save():
    temporary = work / "state.tmp"
    temporary.write_text(json.dumps(state))
    temporary.replace(state_file)


def prepare():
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
    require(not work.exists(), f"{work} 已存在，请无参数复跑")
    work.mkdir(parents=True, mode=0o700)
    config_file.write_text(json.dumps(config))
    docker("compose", "--env-file", "/dev/null", "-p", project, "-f", str(config_file),
           "up", "-d", "--no-build", "--pull", "never")
    ids = docker("ps", "--no-trunc", "--filter", f"label=com.docker.compose.project={project}",
                 "--format", "{{.ID}}").splitlines()
    state.update(project=project, ids=ids, password=env["PLATFORM_ADMIN_PASSWORD"])
    save()


def check_instance():
    project = state["project"]
    require(re.fullmatch("f21-[0-9a-f]{20}", project), "无效的项目标记")
    network = json.loads(docker("network", "inspect", project + "_default"))[0]
    ids = state["ids"]
    require(network["Internal"] and set(network["Containers"]) == set(ids), "隔离网络成员变化")
    services = {}
    for item in json.loads(docker("inspect", *ids)):
        labels = item["Config"]["Labels"]
        require(labels["com.docker.compose.project"] == project and item["State"]["Running"],
                "实例已更换或停止")
        services[labels["com.docker.compose.service"]] = item
    for name, mount in (("mysql", "mysql-data"), ("redis", "redis-data"), ("rocketmq-broker", "rocketmq-store")):
        volumes = [entry["Name"] for entry in services[name]["Mounts"] if entry["Type"] == "volume"]
        require(project + "_" + mount in volumes, f"{name} 不是独立卷")
    backend = services["backend"]["Config"]
    for setting in ("SPRING_PROFILES_ACTIVE=dev", "MYSQL_HOST=mysql", "REDIS_HOST=redis",
                    "ROCKETMQ_ENDPOINTS=rocketmq-broker:8081", "SMS_MOCK_URL=http://mock-sms:8092",
                    "PLATFORM_ADMIN_USERNAME=f21admin"):
        require(setting in backend["Env"], "后端 dev 配置与隔离实例不符")

    def port(name, target):
        bindings = services[name]["NetworkSettings"]["Ports"][target + "/tcp"]
        require(len(bindings) == 1 and bindings[0]["HostIp"] == "127.0.0.1", "只允许本机回环端口")
        return int(bindings[0]["HostPort"])

    return port("mall-h5", "80"), port("mock-sms", "8092")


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
web_port, sms_port = check_instance()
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

    def call(self, path, body=None, method=None):
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = "Bearer " + self.token
        if body is not None:
            if "bizNo" in body:
                headers["Idempotency-Key"] = body["bizNo"]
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


for attempt in range(90):
    try:
        mall.call("/logistics-companies")
    except (OSError, RuntimeError):
        time.sleep(2)
        continue
    break
else:
    sys.exit("后端未就绪，请检查专属实例后无参数复跑")

shop_code = onboard()
branches = stores()
print(f"http://127.0.0.1:{web_port}/s/{shop_code}")
PYTHON
