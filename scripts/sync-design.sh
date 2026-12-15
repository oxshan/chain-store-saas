#!/usr/bin/env bash
# 把 Cape 里的原型单向同步到仓库的 design/cape/。
# 用法：scripts/sync-design.sh            （默认源：~/Documents/Cape/chain-store-saas）
#       CAPE_DIR=/path/to/cape/project scripts/sync-design.sh
# 同步后：git checkout -b design/<说明> && git add design && git commit && 开 PR。
set -euo pipefail
src="${CAPE_DIR:-$HOME/Documents/Cape/chain-store-saas}"
dst="$(cd "$(dirname "$0")/.." && pwd)/design/cape"
[ -f "$src/project.json" ] || { echo "找不到 Cape 项目：$src（可用 CAPE_DIR 指定）" >&2; exit 1; }
mkdir -p "$dst"
# --delete：Cape 里删掉的页面，仓库里也删掉，保持一致
rsync -a --delete --exclude '.DS_Store' "$src/" "$dst/"
echo "已同步：$src -> $dst"
git -C "$dst" status --short -- . | head -40
