#!/usr/bin/env bash
set -euo pipefail
backup_dir="${1:?请传入移动硬盘备份文件夹的绝对路径}"
cd "$(dirname "$0")/.."
test -f .env || { echo '请先把 runtime-private.env 复制为项目根目录 .env'; exit 1; }
(cd "$backup_dir" && shasum -a 256 -c SHA256SUMS.txt)
docker info >/dev/null
for volume in resume-analyzer-mysql-data resume-analyzer-redis-data resume-analyzer-minio-data; do
  if docker volume inspect "$volume" >/dev/null 2>&1; then
    echo "拒绝覆盖已有数据卷：$volume"; exit 1
  fi
done
docker load -i "$backup_dir/docker-images.tar"
for volume in resume-analyzer-mysql-data resume-analyzer-redis-data resume-analyzer-minio-data; do
  docker volume create "$volume"
  docker run --rm --user 0:0 --entrypoint /bin/sh \
    -v "$volume:/restore" -v "$backup_dir:/backup:ro" \
    resume-migration/redis-stack:20261124 \
    -c "tar -xzf /backup/$volume.tgz -C /restore"
done
docker compose -f compose.yaml -f compose.restore.yaml up -d mysql redis-stack minio
docker compose -f compose.yaml -f compose.restore.yaml ps
