#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/deployment-common.sh"
require_root
require_deployment_id

previous_port=$(state_value previous-port)
previous_slot=$(slot_for_port "$previous_port")
target_slot=$( [[ $previous_slot == blue ]] && echo green || echo blue )
target_port=$(port_for_slot "$target_slot")
target_service=$(service_for_slot "$target_slot")
release_id=${DEPLOYMENT_ID//[^A-Za-z0-9-]/}
release="$MAPMORY_RELEASES/$release_id"
staged_jar="$MAPMORY_ROOT/deploy-staging/mapmory-backend.jar"

[[ -s $staged_jar ]] || { echo "스테이징 JAR가 없거나 비어 있습니다." >&2; exit 1; }
[[ $(read_active_port) == "$previous_port" ]] || {
  echo "배포 중 활성 Nginx 포트가 바뀌어 안전을 위해 중단합니다." >&2
  exit 1
}

systemctl daemon-reload
# 부팅 시 Nginx가 가리키는 슬롯만 실행하도록 고정 서비스 자동 시작을 교체한다.
# enable을 먼저 해 두면 중간 실패에도 다음 부팅 때 서비스가 전부 빠지는 상황을 막는다.
systemctl enable mapmory-active-slot.service
systemctl disable mapmory mapmory-green
systemctl stop "$target_service" || true
rm -rf -- "$release"
install -d -o root -g root -m 755 "$release"
install -o mapmory -g mapmory -m 644 "$staged_jar" "$release/mapmory-backend.jar"
sha256sum "$release/mapmory-backend.jar" > "$release/sha256"
printf '%s\n' "$DEPLOYMENT_ID" > "$release/deployment-id"
printf 'pending\n' > "$release/.mapmory-release"

# 지표와 로그의 version에 이 릴리스의 커밋을 남긴다. 슬롯 서비스가 current/app-version.env를
# /etc/mapmory.env보다 뒤에 읽어 APP_VERSION을 덮어쓴다. 버전을 못 읽으면 파일을 쓰지 않아 기존 값을 쓴다.
app_version=$({ tr -d '[:space:]' < "$(dirname "$0")/../VERSION"; } 2>/dev/null || true)
if [[ $app_version =~ ^[0-9a-f]{7}$ ]]; then
  printf 'APP_VERSION=%s\n' "$app_version" > "$release/app-version.env"
else
  echo "WARN: 배포 버전을 읽지 못해 APP_VERSION을 기록하지 않습니다: '${app_version}'" >&2
fi

temporary="$MAPMORY_SLOTS/$target_slot/.current-$DEPLOYMENT_ID"
ln -s "$release" "$temporary"
mv -Tf "$temporary" "$MAPMORY_SLOTS/$target_slot/current"

printf '%s\n' "$target_slot" > "$MAPMORY_DEPLOYMENT_DIR/target-slot"
printf '%s\n' "$target_port" > "$MAPMORY_DEPLOYMENT_DIR/target-port"
printf '%s\n' "$release" > "$MAPMORY_DEPLOYMENT_DIR/release-path"

if ! systemctl start "$target_service"; then
  printf 'failed\n' > "$release/.mapmory-release"
  restore_previous_route "$previous_port" "$target_port" || true
  exit 1
fi
if ! wait_for_health "$target_port" 180; then
  systemctl stop "$target_service" || true
  printf 'failed\n' > "$release/.mapmory-release"
  restore_previous_route "$previous_port" "$target_port" || true
  exit 1
fi

echo "비활성 슬롯 준비 완료: $target_slot ($target_port), release=$release"
