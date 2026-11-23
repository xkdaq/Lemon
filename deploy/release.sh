#!/usr/bin/env bash
# 构建并启动（或更新）一个品牌：./release.sh kaogong
# 会先检查各品牌 env 文件之间的项目名、端口有没有冲突，再执行 docker compose up -d --build。
# 部署或更新后用 scripts/e2e/regression.py 跑一遍回归。
set -euo pipefail
cd "$(dirname "$0")"

BRAND_CODE="${1:-}"
if [[ -z "$BRAND_CODE" ]]; then
  echo "用法：./release.sh <品牌>  （对应 deploy/brands/<品牌>.env 和 brands/<品牌>/）" >&2
  exit 2
fi
shift

# 各品牌之间不能共用项目名（会共用数据卷）或宿主机端口
python3 - "$BRAND_CODE" <<'PY'
import glob, os, re, sys
me = sys.argv[1]
def load(path):
    d = {}
    for line in open(path, encoding="utf-8"):
        m = re.match(r"\s*([A-Z_]+)\s*=\s*(.*?)\s*$", line)
        if m:
            d[m.group(1)] = m.group(2).strip("'\"")
    return d
seen = {}
errors = []
for path in sorted(glob.glob("brands/*.env")):
    code = os.path.basename(path)[:-4]
    e = load(path)
    keys = {"项目名": e.get("PROJECT_NAME") or f"lemon-{code}"}
    for k, default in (("HTTP_PORT", "80"), ("HTTPS_PORT", "443")):
        keys[k] = e.get(k) or default
    if e.get("NGINX_MODE") == "ip":
        keys["ADMIN_HTTP_PORT"] = e.get("ADMIN_HTTP_PORT") or "8091"
    for k, v in keys.items():
        # 端口统一成「IP:端口」，只写端口时等于监听所有 IP
        norm = v if k == "项目名" or ":" in v else f"0.0.0.0:{v}"
        port = norm.rsplit(":", 1)[-1]
        ident = ("项目名", v) if k == "项目名" else ("端口", port)
        if ident in seen and seen[ident][0] != code:
            if me in (code, seen[ident][0]):
                errors.append(f"{code} 的 {k}={v} 和 {seen[ident][0]} 的 {seen[ident][1]} 冲突")
        else:
            seen[ident] = (code, f"{k}={v}")
if errors:
    print("品牌之间有冲突，先改 env 文件：\n  " + "\n  ".join(errors), file=sys.stderr)
    sys.exit(1)
PY

./compose.sh "$BRAND_CODE" up -d --build "$@"
./compose.sh "$BRAND_CODE" ps
