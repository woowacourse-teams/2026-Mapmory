#!/usr/bin/env bash
# 실제 몰림: 같은 앨범에 기록 N개를 동시에 담는다 (우테코 내부 서버, SSM에서). 장애 주입 없음.
# 문서 15 9절(lock-concurrency.sh)과 같은 방식을 내부 서버·지금 코드(#851 뒤)로 다시 한다.
#
#   bash concurrent-add.sh [동시 수=30] [반복=5]
#
# 매 반복: 기록 N+1개를 SQL로 추가 → 새 앨범을 첫 기록으로 열기 → 나머지 N개를 동시에 담기 → 응답과 DB를 비교.
# 데이터는 추가만 한다. 준비: group-lock-prepare.sh를 한 번 돌려 ~/group-lock.env가 있어야 한다.
set -Eeuo pipefail
N=${1:-30}
ROUNDS=${2:-5}
# shellcheck disable=SC1090
. ~/group-lock.env

PORT=""
for p in 8080 8090; do curl -sf --max-time 2 "http://127.0.0.1:$p/health" > /dev/null && { PORT=$p; break; }; done
[ -n "$PORT" ] || { echo "켜진 앱을 못 찾음" >&2; exit 1; }
SLOT=$([ "$PORT" = 8080 ] && echo blue || echo green)
LOG=/var/log/mapmory-$SLOT/application.log
API="http://127.0.0.1:$PORT/api/v1"

set -a
# shellcheck disable=SC1090
. <(sudo grep -E '^(DB_HOST|DB_USER|DB_PASSWORD)=' /etc/mapmory.env)
set +a
export MYSQL_PWD="$DB_PASSWORD"
sql() { mysql -h "$DB_HOST" -u "$DB_USER" mapmory -N -B -e "$1"; }

# 토큰을 새로 받는다(30분).
r=$(curl -sf -X POST "$API/auth/token/refresh" -H 'Content-Type: application/json' \
  -d "$(jq -n --arg t "$REFRESH_TOKEN" '{refreshToken: $t}')") || { echo "토큰 갱신 실패" >&2; exit 1; }
ACCESS_TOKEN=$(jq -r '.data.accessToken' <<< "$r")
NEW_REFRESH=$(jq -r '.data.refreshToken' <<< "$r")
sed -i "s|^ACCESS_TOKEN=.*|ACCESS_TOKEN=$ACCESS_TOKEN|; s|^REFRESH_TOKEN=.*|REFRESH_TOKEN=$NEW_REFRESH|" ~/group-lock.env
H=(-H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json')
REGION=$(sql "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1")
OUT=~/concurrent-add-$(date +%m%d-%H%M).txt
echo "서버 $SLOT:$PORT, 그룹 $GROUP_ID, 동시 $N × $ROUNDS번 → $OUT"

for round in $(seq 1 "$ROUNDS"); do
  before=$(sql "SELECT COALESCE(MAX(id), 0) FROM travel_record WHERE member_id = $MEMBER_ID")
  values=$(for i in $(seq 0 "$N"); do printf "(%s, %s, 'concurrent %s-%s', '', '2026-12-01', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))," \
    "$MEMBER_ID" "$REGION" "$round" "$i"; done)
  sql "INSERT INTO travel_record (member_id, region_id, title, content, start_date, created_at, updated_at) VALUES ${values%,}"
  mapfile -t ids < <(sql "SELECT id FROM travel_record WHERE member_id = $MEMBER_ID AND id > $before ORDER BY id")
  FIRST=${ids[0]}
  ALBUM=$(curl -sf -X POST "$API/groups/$GROUP_ID/albums" "${H[@]}" \
    -d "{\"travelRecordId\": $FIRST, \"name\": \"동시$N-$round\"}" | jq -r '.data.id')
  [[ $ALBUM =~ ^[0-9]+$ ]] || { echo "앨범 만들기 실패" >&2; exit 1; }

  L=$(sudo wc -l "$LOG" | awk '{print $1}')
  printf '%s\n' "${ids[@]:1}" | xargs -P "$N" -I{} curl -s -o /dev/null -w '{} %{http_code} %{time_total}\n' \
    -X POST "$API/groups/$GROUP_ID/albums/$ALBUM/entries" "${H[@]}" -d '{"travelRecordId": {}}' > /tmp/ca-resp.txt
  sleep 2

  codes=$(awk '{print $2}' /tmp/ca-resp.txt | sort | uniq -c | awk '{printf "%s×%s ", $2, $1}')
  times=$(awk '$2==201{print $3}' /tmp/ca-resp.txt | sort -n | awk '{a[NR]=$1} END{if(NR) printf "%.2f/%.2f/%.2f", a[1], a[int((NR+1)/2)], a[NR]; else printf "-"}')
  events=$(sudo tail -n +"$((L + 1))" "$LOG" | grep -o '"event":"[A-Z_]*"' | sort | uniq -c | awk '{gsub(/"event":|"/,"",$2); printf "%s×%s ", $2, $1}')
  saved=$(sql "SELECT travel_record_id FROM album_entry WHERE album_id = $ALBUM" | sort)
  ok_not_saved=0; failed_but_saved=0
  while read -r rid code _; do
    in_db=$(grep -cx "$rid" <<< "$saved" || true)
    [ "$code" = 201 ] && [ "$in_db" = 0 ] && ok_not_saved=$((ok_not_saved + 1))
    [ "$code" != 201 ] && [ "$in_db" != 0 ] && failed_but_saved=$((failed_but_saved + 1))
  done < /tmp/ca-resp.txt
  dup=$(sql "SELECT COUNT(*) FROM (SELECT travel_record_id FROM album_entry WHERE album_id = $ALBUM GROUP BY travel_record_id HAVING COUNT(*) > 1) d")
  entries=$(wc -l <<< "$saved")
  line="round $round album $ALBUM | 응답 ${codes}| 201 초 최소/중간/최대 $times | ①201인데 없음 $ok_not_saved ②실패인데 저장 $failed_but_saved ③중복 $dup | 항목 $entries | 로그 ${events:-없음}"
  echo "$line" | tee -a "$OUT"
  sleep 5
done
echo "끝. 결과: $OUT"
