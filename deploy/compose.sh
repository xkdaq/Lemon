#!/usr/bin/env bash
# 对某个品牌执行 docker compose 命令：自动带上 brands/<品牌>.env、项目名和 ip 模式的端口文件。
# 用法（在 deploy/ 目录下）：
#   ./compose.sh kaogong ps
#   ./compose.sh kaogong logs -f --tail=100 server
#   ./compose.sh kaogong exec mysql sh
# 构建并启动用 ./release.sh <品牌>；备份用 ./backup.sh <品牌>
set -euo pipefail
cd "$(dirname "$0")"

BRAND_CODE="${1:-}"
if [[ -z "$BRAND_CODE" ]]; then
  echo "用法：./compose.sh <品牌> <docker compose 子命令…>" >&2
  echo "已配置的品牌：$(ls brands/*.env 2>/dev/null | xargs -n1 basename 2>/dev/null | sed 's/\.env$//' | tr '\n' ' ')" >&2
  exit 2
fi
shift

ENV_FILE="brands/${BRAND_CODE}.env"
if [[ ! -f "$ENV_FILE" ]]; then
  echo "找不到 deploy/${ENV_FILE}：先 cp .env.example ${ENV_FILE} 再填写" >&2
  exit 2
fi

# 读 env 文件里的单个值（KEY=VALUE，去掉首尾引号）
env_get() {
  sed -n "s/^[[:space:]]*$1[[:space:]]*=[[:space:]]*//p" "$ENV_FILE" | tail -n1 | sed -e 's/^["'\'']//' -e 's/["'\'']$//' -e 's/[[:space:]]*$//'
}

FILE_BRAND="$(env_get BRAND)"
if [[ "$FILE_BRAND" != "$BRAND_CODE" ]]; then
  echo "${ENV_FILE} 里的 BRAND（${FILE_BRAND:-未填写}）要和文件名一致（${BRAND_CODE}）" >&2
  exit 2
fi
if [[ ! -f "../brands/${BRAND_CODE}/brand.json" ]]; then
  echo "找不到品牌配置包 brands/${BRAND_CODE}/brand.json" >&2
  exit 2
fi

PROJECT="$(env_get PROJECT_NAME)"
PROJECT="${PROJECT:-lemon-${BRAND_CODE}}"

FILES=(-f docker-compose.yml)
# ip 模式：容器 80 = 用户端，81 = 管理后台，按 HTTP_PORT / ADMIN_HTTP_PORT 映射到宿主机
[[ "$(env_get NGINX_MODE)" == "ip" ]] && FILES+=(-f docker-compose.ip.yml)

exec docker compose -p "$PROJECT" --env-file "$ENV_FILE" "${FILES[@]}" "$@"
