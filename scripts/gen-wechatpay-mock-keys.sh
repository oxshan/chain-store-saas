#!/usr/bin/env bash
# 生成一套本地测试用的微信支付模拟密钥，输出可以直接贴进 deploy/.env 的几行。
#
#   scripts/gen-wechatpay-mock-keys.sh >> deploy/.env
#
# 生成的内容：
#   - APIv3 密钥（32 字节）：加密 / 解密回调报文，后端和模拟服务共用
#   - 商户 API 证书 + 私钥：后端用私钥给请求签名，模拟服务用证书验签
#   - 平台证书 + 私钥：模拟服务用私钥给应答和回调签名，后端用证书验签
# PEM 以 Base64（单行）形式输出，方便写进 .env。只用于本地和测试环境，不要用在真实微信支付上，也不要提交到仓库。
set -euo pipefail

command -v openssl >/dev/null || { echo "需要 openssl" >&2; exit 1; }

dir=$(mktemp -d)
trap 'rm -rf "$dir"' EXIT

gen() { # gen <名字> <CN>
  openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj "/CN=$2" \
    -keyout "$dir/$1.key" -out "$dir/$1.crt" >/dev/null 2>&1
  # 统一成 PKCS#8（-----BEGIN PRIVATE KEY-----）
  openssl pkcs8 -topk8 -nocrypt -in "$dir/$1.key" -out "$dir/$1.pk8"
}
b64() { openssl base64 -A -in "$1"; }

gen mch "chain-store mock merchant"
gen platform "chain-store mock wechatpay platform"

cat <<ENV
WECHATPAY_API_V3_KEY=$(openssl rand -hex 16)
WECHATPAY_MCH_PRIVATE_KEY=$(b64 "$dir/mch.pk8")
WECHATPAY_MCH_CERT=$(b64 "$dir/mch.crt")
WECHATPAY_PLATFORM_PRIVATE_KEY=$(b64 "$dir/platform.pk8")
WECHATPAY_PLATFORM_CERT=$(b64 "$dir/platform.crt")
ENV
