#!/usr/bin/env bash
# 그룹 행을 DB 세션 하나로 잡아 둔다 (우테코 내부 서버, SSM에서. 별도 창).
#
#   bash hold-group-lock.sh [초=720]    # 잠그고 그 시간 동안 쥔다. 끝나면 저절로 ROLLBACK
#   bash hold-group-lock.sh --release   # 일찍 풀기 (잡고 있는 세션을 KILL)
#
# 12/6 함정: DB 콘솔은 자동 커밋이라 SELECT ... FOR UPDATE가 바로 풀렸다. 여기서는 한 세션 안에서
# START TRANSACTION → FOR UPDATE → SLEEP으로 쥐고, 끝나면 ROLLBACK한다. 아무것도 바꾸지 않는다.
set -Eeuo pipefail
# shellcheck disable=SC1090
. ~/group-lock.env
set -a
# shellcheck disable=SC1090
. <(sudo grep -E '^(DB_HOST|DB_USER|DB_PASSWORD)=' /etc/mapmory.env)
set +a
export MYSQL_PWD="$DB_PASSWORD"
TAG="group-lock-inject-$GROUP_ID"

if [ "${1:-}" = "--release" ]; then
  ids=$(mysql -h "$DB_HOST" -u "$DB_USER" -N -B -e \
    "SELECT id FROM information_schema.processlist WHERE info LIKE '%$TAG%' AND info NOT LIKE '%processlist%'")
  for id in $ids; do mysql -h "$DB_HOST" -u "$DB_USER" -e "KILL $id"; echo "세션 $id 끊음 (ROLLBACK)"; done
  [ -n "$ids" ] || echo "잡고 있는 세션 없음"
  exit 0
fi

SECONDS_TO_HOLD=${1:-720}
echo "그룹 $GROUP_ID 행을 ${SECONDS_TO_HOLD}초 잡는다. 일찍 풀려면 다른 창에서: bash $0 --release"
mysql -h "$DB_HOST" -u "$DB_USER" mapmory -e "
  START TRANSACTION;
  SELECT id AS locked_group FROM travel_group WHERE id = $GROUP_ID FOR UPDATE;
  SELECT SLEEP($SECONDS_TO_HOLD) AS '$TAG';
  ROLLBACK;" || true
echo "풀림 $(date '+%H:%M:%S')"
