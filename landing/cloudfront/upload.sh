#!/usr/bin/env bash
# 사용법: upload.sh <client 폴더> <버킷>. 파이프라인 buildspec도 같은 순서로 올린다.
set -Eeuo pipefail
src="$1"; bucket="$2"
s3="s3://$bucket"
# 화면이 새 파일을 가리키기 전에 자산부터 올린다.
aws s3 cp "$src/assets" "$s3/assets" --recursive --only-show-errors --cache-control 'public,max-age=86400' --exclude '*.webp' --exclude '*.woff2'
aws s3 cp "$src/assets" "$s3/assets" --recursive --only-show-errors --cache-control 'public,max-age=86400' --exclude '*' --include '*.webp' --content-type image/webp
aws s3 cp "$src/assets" "$s3/assets" --recursive --only-show-errors --cache-control 'public,max-age=86400' --exclude '*' --include '*.woff2' --content-type font/woff2
aws s3 cp "$src/.well-known" "$s3/.well-known" --recursive --only-show-errors --cache-control 'max-age=3600' --content-type application/json
aws s3 cp "$src/invite/index.html" "$s3/invite/index.html" --only-show-errors --cache-control no-cache --content-type 'text/html; charset=utf-8'
aws s3 cp "$src/index.html" "$s3/index.html" --only-show-errors --cache-control no-cache --content-type 'text/html; charset=utf-8'
aws s3 cp "$src/release.txt" "$s3/release.txt" --only-show-errors --cache-control no-cache --content-type text/plain
