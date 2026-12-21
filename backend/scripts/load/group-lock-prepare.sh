#!/usr/bin/env bash
# 그룹 행 장애 주입 준비 (우테코 내부 서버, SSM에서). 외부 서비스(S3·카카오·Google)를 쓰지 않는다.
#
#   bash group-lock-prepare.sh            # 처음 한 번: 회원·기록·그룹·앨범을 만들고 ~/group-lock.env에 저장
#   bash group-lock-prepare.sh --token    # k6 직전: 그룹 회원 access 토큰을 새로 받는다(30분 유효)
#
# 만드는 것(추가만, 지우지 않음)
#   - 게스트 로그인 1명 → DB에서 provider를 KAKAO로 바꿈(그룹 API는 소셜 회원만, 12/6 시드 817과 같은 방법)
#   - 그 회원의 기록 2개(사진 없음, SQL로 직접. S3를 안 쓰려고)
#   - 그룹 1개, 앨범 1개(기록 A로 열고 기록 B를 한 번 담음)
# 기다리는 요청은 기록 B를 다시 담는다. 이미 담긴 기록이라 데이터는 늘지 않지만 매번 그룹 행을 FOR UPDATE로 잠근다.
set -Eeuo pipefail

STATE=~/group-lock.env
umask 077

app_port() {
  for p in 8080 8090; do
    curl -sf --max-time 2 "http://127.0.0.1:$p/health" > /dev/null && { echo "$p"; return; }
  done
  echo "켜진 앱 포트(8080/8090)를 못 찾음" >&2; exit 1
}
API="http://127.0.0.1:$(app_port)/api/v1"
command -v jq > /dev/null || sudo dnf install -y jq

refresh_token() {
  # shellcheck disable=SC1090
  . "$STATE"
  local r
  r=$(curl -sf -X POST "$API/auth/token/refresh" -H 'Content-Type: application/json' \
    -d "$(jq -n --arg t "$REFRESH_TOKEN" '{refreshToken: $t}')") \
    || { echo "토큰 갱신 실패. 처음부터 다시: rm $STATE && bash $0" >&2; exit 1; }
  ACCESS_TOKEN=$(jq -r '.data.accessToken' <<< "$r")
  REFRESH_TOKEN=$(jq -r '.data.refreshToken' <<< "$r")
  write_state
  echo "새 access 토큰을 저장했다(30분). 노트북으로 옮길 값: cat ~/group-lock-k6.env"
}

write_state() {
  cat > "$STATE" <<VARS
MEMBER_ID=$MEMBER_ID
GROUP_ID=$GROUP_ID
ALBUM_ID=$ALBUM_ID
RECORD_ID=$RECORD_ID
ACCESS_TOKEN=$ACCESS_TOKEN
REFRESH_TOKEN=$REFRESH_TOKEN
VARS
  # k6에 넘길 것만 따로. 채팅에 붙이지 않는다.
  printf -- "-e GROUP_ID=%s -e ALBUM_ID=%s -e RECORD_ID=%s -e GROUP_TOKEN=%s\n" \
    "$GROUP_ID" "$ALBUM_ID" "$RECORD_ID" "$ACCESS_TOKEN" > ~/group-lock-k6.env
}

if [ "${1:-}" = "--token" ]; then
  refresh_token
  exit 0
fi
[ -f "$STATE" ] && { echo "$STATE 이 이미 있다. 토큰만 새로: bash $0 --token" >&2; exit 1; }

# DB 접속 정보는 이 셸 안에서만 쓴다. 출력하지 않는다.
command -v mysql > /dev/null || sudo dnf install -y mariadb105
set -a
# shellcheck disable=SC1090
. <(sudo grep -E '^(DB_HOST|DB_USER|DB_PASSWORD)=' /etc/mapmory.env)
set +a
export MYSQL_PWD="$DB_PASSWORD"
sql() { mysql -h "$DB_HOST" -u "$DB_USER" mapmory -N -B -e "$1"; }

echo "이 서버의 DB: $DB_HOST"
echo "새 개발 서버와 다른 DB여야 한다. 같으면 장애 주입이 새 개발 서버까지 막는다."
read -r -p "다른 DB가 맞으면 y: " ok
[ "$ok" = y ] || { echo "멈춤"; exit 1; }

login=$(curl -sf -X POST "$API/auth/login/guest")
ACCESS_TOKEN=$(jq -r '.data.accessToken' <<< "$login")
REFRESH_TOKEN=$(jq -r '.data.refreshToken' <<< "$login")
# /members/me 응답에는 id가 없다. access 토큰(JWT)의 sub가 회원 id다.
MEMBER_ID=$(python3 -c 'import sys,json,base64;p=sys.argv[1].split(".")[1];print(json.loads(base64.urlsafe_b64decode(p+"="*(-len(p)%4)))["sub"])' "$ACCESS_TOKEN")
[[ $MEMBER_ID =~ ^[0-9]+$ ]] || { echo "회원 id를 못 읽음: $MEMBER_ID" >&2; exit 1; }
echo "회원 $MEMBER_ID (게스트로 만듦)"

sql "UPDATE member SET provider = 'KAKAO' WHERE id = $MEMBER_ID AND provider = 'GUEST'"
REGION=$(sql "SELECT id FROM region WHERE region_type = 'PROVINCE' ORDER BY id LIMIT 1")
for t in A B; do
  sql "INSERT INTO travel_record (member_id, region_id, title, content, start_date, created_at, updated_at)
       VALUES ($MEMBER_ID, $REGION, 'lock-inject $t', '', '2026-12-01', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))"
done
read -r RECORD_A RECORD_B <<< "$(sql "SELECT id FROM travel_record WHERE member_id = $MEMBER_ID ORDER BY id" | tr '\n' ' ')"
echo "기록 $RECORD_A, $RECORD_B"

H=(-H "Authorization: Bearer $ACCESS_TOKEN" -H 'Content-Type: application/json')
GROUP_ID=$(curl -sf -X POST "$API/groups" "${H[@]}" -d "{\"name\": \"lock-inject-$(date +%m%d%H%M)\"}" | jq -r '.data.id')
ALBUM_ID=$(curl -sf -X POST "$API/groups/$GROUP_ID/albums" "${H[@]}" \
  -d "{\"travelRecordId\": $RECORD_A, \"name\": \"lock-inject\"}" | jq -r '.data.id')
status=$(curl -s -o /dev/null -w '%{http_code}' -X POST "$API/groups/$GROUP_ID/albums/$ALBUM_ID/entries" "${H[@]}" \
  -d "{\"travelRecordId\": $RECORD_B}")
[ "$status" = 201 ] || { echo "기록 B 담기 실패: $status" >&2; exit 1; }
RECORD_ID=$RECORD_B
write_state
echo "준비 끝: 그룹 $GROUP_ID, 앨범 $ALBUM_ID, 기다리는 요청은 기록 $RECORD_ID를 다시 담는다"
echo "확인(다시 담기 = 200): $(curl -s -o /dev/null -w '%{http_code}' -X POST "$API/groups/$GROUP_ID/albums/$ALBUM_ID/entries" "${H[@]}" -d "{\"travelRecordId\": $RECORD_ID}")"
