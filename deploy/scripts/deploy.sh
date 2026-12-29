#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT_DIR"

if [ ! -f ".env" ]; then
  echo "[ERROR] 未找到 .env 文件，请先复制 .env.example 为 .env 并填入生产密钥。"
  exit 1
fi

mkdir -p data/music data/community logs/backend

echo "[1/3] 构建并启动 JobInsight 生产服务栈..."
docker compose --env-file .env -f deploy/docker-compose.prod.yml up -d --build

echo "[2/3] 查看容器健康状态..."
docker compose --env-file .env -f deploy/docker-compose.prod.yml ps

echo "[3/3] 部署完成！可通过 http://<服务器IP>:${HTTP_PORT:-80} 访问。"
