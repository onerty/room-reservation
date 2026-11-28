#!/usr/bin/env bash
# 기존 서비스 전체 API 기준선 시나리오. 사용자 흐름 순서대로 실행하고 HTTP·DB·Redis 상태를 확인합니다.
# 전제: reset.sh → start-apps.sh → seed.sql 적용(이 스크립트가 적용). 결과: build/baseline/results.tsv
# 각 항목의 "기대"는 기능이 올바를 때의 동작입니다. 현재 동작이 다르면 FAIL로 기록합니다.
. "$(dirname "$0")/env.sh"
set +e
RES="$OUT/results.tsv"
AD1_FAIL=""
# 이전 결과는 results.prev.tsv로 남깁니다(compare.sh 기본 비교 대상).
[ -s "$RES" ] && mv "$RES" "$OUT/results.prev.tsv"
# 실행마다 다른 테스트 전화번호(0109 + 7자리)와 이메일 접두사. Redis DB 0을 함께 쓰는 다른 실행과 키가 겹치지 않게 합니다.
RUN_NO=$(printf '%07d' $(( (RANDOM * 32768 + RANDOM + $$) % 10000000 )))
RUN_TAG="bl${RUN_NO}"
echo "$RUN_TAG" >"$OUT/run-tag"
printf 'id\tmodule\tfeature\tendpoint\tverdict\texpected\tactual\n' >"$RES"

d() { if date -v+1d +%F >/dev/null 2>&1; then date -v+"$1"d +%F; else date -d "+$1 day" +%F; fi; }
call() {  # call METHOD URL [BODY] [TOKEN]  → HTTP, RESP
  local args=(-s -o "$OUT/resp.json" -w "%{http_code}" -X "$1" "$2" -H 'Content-Type: application/json')
  [ -n "${4:-}" ] && args+=(-H "Authorization: Bearer $4")
  [ -n "${3:-}" ] && args+=(-d "$3")
  HTTP=$(curl "${args[@]}"); RESP=$(cat "$OUT/resp.json" 2>/dev/null)
}
rec() {  # rec ID MODULE FEATURE ENDPOINT PASS|FAIL|BLOCKED EXPECTED ACTUAL
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$4" "$5" "$6" "$7" >>"$RES"
  printf '[%-7s] %-6s %s — %s\n' "$5" "$1" "$3" "$7"
}
v() { if eval "$1"; then echo PASS; else echo FAIL; fi; }
j() { printf '%s' "$RESP" | jq -r "$1" 2>/dev/null; }

docker exec -i -e MYSQL_PWD="$DB_ROOT_PASSWORD" "$MYSQL_CONTAINER" mysql --default-character-set=utf8mb4 -uroot "$BASELINE_DB" <"$(dirname "$0")/seed.sql" 2>&1 | grep -v "Using a password"

# ───────── admin: 약관 ─────────
for t in "TERMS_OF_SERVICE true" "PRIVACY_POLICY true" "MARKETING_CONSENT false"; do
  set -- $t; call POST "$ADMIN/admin/api/terms" "{\"title\":\"$1\",\"isRequired\":$2,\"content\":\"$1 v1\"}"
  [ "$HTTP" = 200 ] || AD1_FAIL="$AD1_FAIL $1:$HTTP"
done
n=$(sql "SELECT COUNT(*) FROM terms WHERE version=1")
rec AD1 admin "약관 등록" "POST /admin/api/terms" "$(v '[ -z "$AD1_FAIL" ] && [ "$n" = 3 ]')" "200, terms 3행(version 1)" "실패:${AD1_FAIL:-없음}, version1 행 $n"
call POST "$ADMIN/admin/api/terms" '{"title":"TERMS_OF_SERVICE","isRequired":true,"content":"dup"}'
rec AD2 admin "약관 중복 등록 거부" "POST /admin/api/terms" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"
call POST "$ADMIN/admin/api/terms" '{"title":"NOT_A_TERM","isRequired":true,"content":"x"}'
rec AD3 admin "잘못된 약관 제목 거부" "POST /admin/api/terms" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"
call PATCH "$ADMIN/admin/api/terms" '{"title":"TERMS_OF_SERVICE","content":"TERMS_OF_SERVICE v2"}'
n=$(sql "SELECT GROUP_CONCAT(version ORDER BY version) FROM terms WHERE title='TERMS_OF_SERVICE'")
rec AD4 admin "약관 개정(새 버전 생성)" "PATCH /admin/api/terms" "$(v '[ "$HTTP" = 200 ] && [ "$n" = "1,2" ]')" "200, 버전 1·2 모두 보존" "HTTP $HTTP, 버전 $n"
call PATCH "$ADMIN/admin/api/terms" '{"title":"LOCATION_SERVICE_CONSENT","content":"x"}'
rec AD5 admin "미등록 약관 개정 거부" "PATCH /admin/api/terms" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"

# ───────── customer: 회원 ─────────
call GET "$CUSTOMER/api/users/v1/terms/agree"
TOS=$(j '.data.terms[]? // .data[]? | select(.title=="이용약관") | .id' | head -1)
PRI=$(j '.data.terms[]? // .data[]? | select(.title=="개인정보 수집 이용 동의") | .id' | head -1)
MKT=$(j '.data.terms[]? // .data[]? | select(.title=="마케팅 수집 동의") | .id' | head -1)
TOS2=$(sql "SELECT term_id FROM terms WHERE title='TERMS_OF_SERVICE' AND version=2")
rec CU1 customer "최신 약관 조회" "GET /api/users/v1/terms/agree" "$(v '[ "$HTTP" = 200 ] && [ -n "$PRI" ] && [ -n "$MKT" ] && [ "$TOS" = "$TOS2" ]')" "200, 약관 3건, 이용약관은 최신 버전(id $TOS2)" "HTTP $HTTP, 이용약관 id=${TOS:-없음} 개인정보 id=${PRI:-없음} 마케팅 id=${MKT:-없음}"

call GET "$CUSTOMER/api/users/v1/nicknames-recommendation"
cnt=$(j '.data.nicknames | length'); [ -z "$cnt" ] || [ "$cnt" = null ] && cnt=$(j '.data | length')
NICK=$(j '.data.nicknames[0] // .data[0]')
rec CU2 customer "닉네임 추천" "GET /api/users/v1/nicknames-recommendation" "$(v '[ "$HTTP" = 200 ] && [ "$cnt" = 8 ]')" "200, 사전 조합 8개(2×2×2)" "HTTP $HTTP, ${cnt}개 (예: $NICK)"

PHONE=0109${RUN_NO}; track_key "$PHONE"
call GET "$CUSTOMER/api/users/v1/phone/certification?phoneNumber=$PHONE"
code=$(redis GET "$PHONE"); ttl=$(redis TTL "$PHONE")
leak=$(printf '%s' "$RESP" | grep -c "$code")
rec CU3 customer "휴대폰 인증번호 발송(Redis 저장)" "GET /api/users/v1/phone/certification" "$(v '[ "$HTTP" = 200 ] && [ -n "$code" ] && [ "$ttl" -gt 0 ] && [ "$ttl" -le 300 ]')" "200, Redis에 4자리 코드, TTL ≤ 300초 (실제 SMS 발송 없음)" "HTTP $HTTP, 코드 저장=$( [ -n "$code" ] && echo 예 || echo 아니오), TTL ${ttl}s"
# 앱이 .env로 지정한 Redis(호스트·포트·DB)에 쓰는지: 지정 위치에 키가 있고, 예전 고정 주소(localhost:6379 DB 0)에는 없어야 함
legacy=$(redis-cli -h 127.0.0.1 -p 6379 -n 0 EXISTS "$PHONE" 2>/dev/null)
case "$APP_REDIS_HOST" in localhost|127.0.0.1) same_host=1 ;; *) same_host=0 ;; esac
if [ "$same_host" = 1 ] && [ "$APP_REDIS_PORT" = 6379 ] && [ "$BASELINE_REDIS_DB" = 0 ]; then
  rec RD1 customer "앱이 지정한 Redis 사용" "(설정) spring.data.redis.*" BLOCKED "지정 Redis(.env·BASELINE_REDIS_DB)에 키 저장, localhost:6379 DB 0에는 없음" "지정 위치가 localhost:6379 DB 0과 같아 구분할 수 없음"
else
  rec RD1 customer "앱이 지정한 Redis 사용" "(설정) spring.data.redis.*" "$(v '[ -n "$code" ] && [ "$legacy" != 1 ]')" "지정 Redis(.env·BASELINE_REDIS_DB)에 키 저장, localhost:6379 DB 0에는 없음" "지정 위치 DB ${BASELINE_REDIS_DB}에 키=$( [ -n "$code" ] && echo 있음 || echo 없음), localhost:6379 DB 0에 키=$( [ "$legacy" = 1 ] && echo 있음 || echo 없음)"
fi
[ "$legacy" = 1 ] && redis-cli -h 127.0.0.1 -p 6379 -n 0 DEL "$PHONE" >/dev/null 2>&1
rec CU3b customer "인증번호를 응답에 노출하지 않음" "GET /api/users/v1/phone/certification" "$(v '[ "$leak" = 0 ]')" "응답 본문에 인증번호 없음" "응답에 인증번호 포함=$( [ "$leak" != 0 ] && echo 예 || echo 아니오)"
call POST "$CUSTOMER/api/users/v1/phone/certification" "{\"phoneNumber\":\"$PHONE\",\"certificationNumber\":\"0000\"}"
wrong=$HTTP
call POST "$CUSTOMER/api/users/v1/phone/certification" "{\"phoneNumber\":\"$PHONE\",\"certificationNumber\":\"$code\"}"
left=$(redis EXISTS "$PHONE")
rec CU4 customer "휴대폰 인증번호 확인" "POST /api/users/v1/phone/certification" "$(v '[ "${wrong:0:1}" = 4 ] && [ "$HTTP" = 200 ] && [ "$left" = 0 ]')" "틀린 코드 4xx, 맞는 코드 200, Redis 키 삭제" "틀린 코드 HTTP $wrong, 맞는 코드 HTTP $HTTP, 키 남음=$left"

EMAIL=${RUN_TAG}-1@baseline.test; PW='Passw0rd!'
SIGNUP="{\"signupType\":0,\"nick\":\"$NICK\",\"phoneNumber\":\"$PHONE\",\"gender\":\"M\",\"birth\":\"19900101\",\"uid\":\"$EMAIL\",\"upw\":\"$PW\",\"agreements\":[{\"termId\":${TOS:-0},\"isAgreed\":true},{\"termId\":${PRI:-0},\"isAgreed\":true},{\"termId\":${MKT:-0},\"isAgreed\":false}]}"
call POST "$CUSTOMER/api/users/signup" "$SIGNUP"
UID_=$(sql "SELECT user_id FROM users WHERE user_identifier='$EMAIL'")
agr=$(sql "SELECT GROUP_CONCAT(CONCAT(title,'=',is_agreed+0) ORDER BY title) FROM agreement WHERE user_id='${UID_:-0}'")
rec CU5 customer "회원가입(약관 동의 저장)" "POST /api/users/signup" "$(v '[ "$HTTP" = 200 ] && [ -n "$UID_" ] && echo "$agr" | grep -q "MARKETING_CONSENT=0"')" "200, users 1행, 약관 동의 3행(마케팅 0)" "HTTP $HTTP $(j .meta.message), user_id=${UID_:-없음}, 동의=${agr:-없음}"
pw=$(sql "SELECT user_password FROM users WHERE user_identifier='$EMAIL'")
rec CU5b customer "비밀번호를 평문으로 저장하지 않음" "POST /api/users/signup" "$(v '[ -n "$pw" ] && [ "$pw" != "$PW" ]')" "저장값이 입력 비밀번호와 다름(해시)" "평문 저장=$( [ "$pw" = "$PW" ] && echo 예 || echo 아니오)"
call POST "$CUSTOMER/api/users/signup" "$SIGNUP"
rec CU6 customer "중복 가입 거부" "POST /api/users/signup" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"
call POST "$CUSTOMER/api/users/signup" "${SIGNUP//${RUN_TAG}-1@/${RUN_TAG}-2@}"
bad=$(printf '%s' "${SIGNUP//${RUN_TAG}-1@/${RUN_TAG}-3@}" | sed "s/\"termId\":${PRI:-0},\"isAgreed\":true/\"termId\":${PRI:-0},\"isAgreed\":false/; s/\"nick\":\"[^\"]*\"/\"nick\":\"no-privacy\"/")
call POST "$CUSTOMER/api/users/signup" "$bad"
rec CU7 customer "필수 약관 미동의 가입 거부" "POST /api/users/signup" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"

# ───────── customer: 인증 ─────────
call POST "$CUSTOMER/api/users/v1/auth/token" "{\"email\":\"$EMAIL\",\"password\":\"wrong-pw\"}"; wrong=$HTTP
call POST "$CUSTOMER/api/users/v1/auth/token" "{\"email\":\"$EMAIL\",\"password\":\"$PW\"}"
AT=$(j '.data.accessToken'); RT=$(j '.data.refreshToken'); LOGIN_RESP=$RESP
rec CA1 customer "로그인(토큰 발급)" "POST /api/users/v1/auth/token" "$(v '[ "${wrong:0:1}" = 4 ] && [ "$HTTP" = 200 ] && [ -n "$AT" ] && [ "$AT" != null ]')" "틀린 비밀번호 4xx, 맞으면 200과 access·refresh 토큰" "틀린 비밀번호 HTTP $wrong, 로그인 HTTP $HTTP, 토큰=$( [ -n "$AT" ] && [ "$AT" != null ] && echo 있음 || echo 없음)"
pwleak=$(printf '%s' "$RESP" | grep -c "$PW")
rec CA1b customer "로그인 응답에 비밀번호를 노출하지 않음" "POST /api/users/v1/auth/token" "$(v '[ "$pwleak" = 0 ]')" "응답 본문에 비밀번호 없음" "응답에 비밀번호 포함=$( [ "$pwleak" != 0 ] && echo 예 || echo 아니오)"
call GET "$CUSTOMER/api/users/v1/auth/me" "" "$AT"; me=$HTTP; meb=$RESP
call GET "$CUSTOMER/api/users/v1/auth/me"
rec CA2 customer "내 정보(토큰 필요)" "GET /api/users/v1/auth/me" "$(v '[ "$me" = 200 ] && [ "$HTTP" = 401 -o "$HTTP" = 403 ]')" "토큰 있으면 200, 없으면 401/403" "토큰 있음 HTTP $me (${meb:0:40}), 토큰 없음 HTTP $HTTP"
call PATCH "$CUSTOMER/api/users/v1/auth/token" "{\"refreshToken\":\"$RT\"}"
NEWAT=$(j .data.refreshToken)
rec CA3 customer "토큰 갱신" "PATCH /api/users/v1/auth/token" "$(v '[ "$HTTP" = 200 ] && [ -n "$NEWAT" ] && [ "$NEWAT" != null ]')" "200, 새 access 토큰" "HTTP $HTTP, 새 토큰=$( [ -n "$NEWAT" ] && [ "$NEWAT" != null ] && echo 있음 || echo 없음) (응답 필드 이름은 refreshToken)"
call DELETE "$CUSTOMER/api/users/v1/auth/token" "" "$AT"; out=$HTTP
track_key "$AT"; bl=$(redis GET "$AT")
CUID=$(printf '%s' "$LOGIN_RESP" | jq -r '.data.user.userId' 2>/dev/null); [ -n "$CUID" ] && [ "$CUID" != null ] && track_key "logout:refresh:$CUID"  # #18 회원별 로그아웃 시각
call GET "$CUSTOMER/api/users/v1/auth/me" "" "$AT"; after=$HTTP
call PATCH "$CUSTOMER/api/users/v1/auth/token" "{\"refreshToken\":\"$RT\"}"; rafter=$HTTP
rec CA4 customer "로그아웃(토큰 무효화)" "DELETE /api/users/v1/auth/token" "$(v '[ "$out" = 200 ] && [ "$bl" = BLACKLISTED ] && [ "${after:0:1}" = 4 ] && [ "${rafter:0:1}" = 4 ]')" "200, Redis 블랙리스트 등록, 이후 그 토큰과 refresh 토큰 거부" "HTTP $out, 블랙리스트=$bl, 로그아웃 토큰으로 /me HTTP $after, refresh 갱신 HTTP $rafter"

# ───────── host: 숙소 등록 ─────────
call POST "$HOST_API/api/rooms/accommodation" '{"name":"baseline","location":"seoul","hostId":1,"roomTypes":[{"name":"std","capacity":2,"pricePerNight":50000,"description":"t","rooms":[{"roomNumber":"101","floor":1},{"roomNumber":"102","floor":1}]}]}'
ACC=$(j '.data.AccommodationId // .data.accommodationId')
rooms=$(sql "SELECT CONCAT(COUNT(*),' ',MIN(date),'~',MAX(date)) FROM room"); stk=$(sql "SELECT CONCAT(COUNT(*),'일, 재고 ',MIN(stock),'~',MAX(stock)) FROM room_type_stock")
rec HO1 host "숙소·객실 유형·객실 등록(날짜별 객실·재고 생성)" "POST /api/rooms/accommodation" "$(v '[ "$HTTP" = 200 ] && [ -n "$ACC" ]')" "200, 오늘~다음 달 말 날짜별 객실과 재고 2" "HTTP $HTTP, 객실 $rooms, 재고 $stk"
call POST "$HOST_API/api/rooms/accommodation" '{"name":"x","location":"seoul","hostId":999,"roomTypes":[]}'
rec HO2 host "없는 호스트 등록 거부" "POST /api/rooms/accommodation" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"

# ───────── customer: 숙소 검색 ─────────
S1=$(d 20); S2=$(d 22)
call GET "$CUSTOMER/api/rooms/page?location=seoul&checkIn=$S1&checkOut=$S2&guestCount=2"
rec RO1 customer "숙소 검색(페이지)" "GET /api/rooms/page" "$(v '[ "$HTTP" = 200 ] && [ "$(j ".content[0].lowestPrice")" = 50000 ]')" "200, 숙소 1건, 최저가 50000" "HTTP $HTTP, 건수 $(j .totalElements), 최저가 $(j '.content[0].lowestPrice')"
call GET "$CUSTOMER/api/rooms/scroll?location=seoul&checkIn=$S1&checkOut=$S2&guestCount=2&size=10"
rec RO2 customer "숙소 검색(무한 스크롤)" "GET /api/rooms/scroll" "$(v '[ "$HTTP" = 200 ] && [ "$(j "length")" = 1 ]')" "200, 숙소 1건" "HTTP $HTTP, 건수 $(j length)"
call GET "$CUSTOMER/api/rooms/$ACC/rooms?checkIn=$S1&checkOut=$S2&guestCount=2"
rec RO3 customer "숙소의 예약 가능 객실 유형 조회" "GET /api/rooms/{accommodationId}/rooms" "$(v '[ "$HTTP" = 200 ] && [ "$(j "length")" = 1 ] && [ "$(j ".[0].price")" = 100000 ]')" "200, 객실 유형 1건, 2박 100000" "HTTP $HTTP, 건수 $(j length), 응답 ${RESP:0:80}"

# ───────── customer: 예약·결제·취소 ─────────
U=${UID_:-900}
# 예약은 인증이 필요하고 예약자는 토큰의 회원입니다(#63). 가입 고객(CA4에서 로그아웃함)과 보조 고객(900)으로 새로 로그인합니다.
login_at() { call POST "$CUSTOMER/api/users/v1/auth/token" "{\"email\":\"$1\",\"password\":\"$2\"}"; j '.data.accessToken'; }
UAT=$(login_at "$EMAIL" "$PW"); SAT=$(login_at seed-user@baseline.test 'Seed1234!')
tok() { if [ "$1" = 900 ]; then echo "$SAT"; else echo "$UAT"; fi; }
res() { call POST "$CUSTOMER/api/reservation" "{\"userId\":$1,\"roomTypeId\":1,\"checkIn\":\"$2\",\"checkOut\":\"$3\",\"guestCount\":2}" "$(tok "$1")"; }
st() { sql "SELECT CONCAT(r.status,'|',IFNULL((SELECT GROUP_CONCAT(p.status) FROM payment p WHERE p.reservation_id=r.id),'-'),'|rooms=',(SELECT COUNT(*) FROM room m WHERE m.reservation_id=r.id AND m.status='RESERVED'),'|stock=',(SELECT GROUP_CONCAT(stock ORDER BY date) FROM room_type_stock WHERE date>=r.check_in AND date<r.check_out),'|cancel=',(SELECT COUNT(*) FROM payment_cancel)) FROM reservation r WHERE r.id=$1"; }

A=$(d 3); B=$(d 5)
res "$U" "$A" "$B"; R1=$(j .data.reservationId)
rec RS1 customer "예약 생성(가입 고객, 2박)" "POST /api/reservation" "$(v '[ "$HTTP" = 200 ] && [ "$(st "$R1")" = "PENDING|-|rooms=2|stock=1,1|cancel=0" ]')" "200, PENDING, 객실 2개 연결, 재고 2→1" "HTTP $HTTP, $(st "$R1")"
call POST "$CUSTOMER/api/payment" "{\"reservationId\":$R1,\"amount\":100000}" "$UAT"  # U5: 결제·취소는 예약한 고객의 토큰이 필요(C6)
rec PY1 customer "결제(정확한 금액)" "POST /api/payment" "$(v '[ "$HTTP" = 200 ] && [ "$(st "$R1")" = "RESERVED|COMPLETED|rooms=2|stock=1,1|cancel=0" ]')" "200, 예약 RESERVED, 결제 COMPLETED" "HTTP $HTTP, $(st "$R1")"
call DELETE "$CUSTOMER/api/payment" "{\"reservationId\":$R1}" "$UAT"; c1=$HTTP
call DELETE "$CUSTOMER/api/payment" "{\"reservationId\":$R1}" "$UAT"; c2=$HTTP
rec PY2 customer "결제 취소(환불·재고 반환)" "DELETE /api/payment" "$(v '[ "$c1" = 200 ] && [ "$(st "$R1")" = "CANCELED|CANCELED|rooms=0|stock=2,2|cancel=1" ] && [ "${c2:0:1}" = 4 ]')" "200, 예약·결제 CANCELED, 객실 해제, 재고 1→2, 환불 기록 1건, 재취소 4xx" "HTTP $c1, $(st "$R1"), 재취소 HTTP $c2"

A=$(d 7); B=$(d 8)
res "$U" "$A" "$B"; R2=$(j .data.reservationId)
call POST "$CUSTOMER/api/payment" "{\"reservationId\":$R2,\"amount\":1}" "$UAT"; m1=$HTTP
call POST "$CUSTOMER/api/payment" "{\"reservationId\":$R2,\"amount\":50000}" "$UAT"; m2=$HTTP
paid=$(sql "SELECT IFNULL(GROUP_CONCAT(CONCAT(status,':',IF(paid_at IS NULL,'시각없음','시각있음'))),'-') FROM payment WHERE reservation_id=$R2")
rec PY3 customer "금액 불일치 결제 후 재결제" "POST /api/payment" "$(v '[ "${m1:0:1}" = 4 ] && [ "$m2" = 200 ] && [ "$(st "$R2" | cut -d"|" -f1)" = RESERVED ] && echo "$paid" | grep -q "COMPLETED"')" "1차 4xx, 2차 200, 예약 RESERVED와 COMPLETED 결제 1건" "1차 HTTP $m1, 2차 HTTP $m2, $(st "$R2" | cut -d'|' -f1-2), 결제 $paid"

A=$(d 9); B=$(d 10)
res 900 "$A" "$B"; R3=$(j .data.reservationId)
call POST "$CUSTOMER/api/payment" "{\"reservationId\":$R3,\"amount\":50000}"; o1=$HTTP
call DELETE "$CUSTOMER/api/payment" "{\"reservationId\":$R3}"; o2=$HTTP
# U5: R3은 시드 고객(900)의 예약입니다. 가입 고객 토큰으로 보내면 403 p0002여야 합니다.
call POST "$CUSTOMER/api/payment" "{\"reservationId\":$R3,\"amount\":50000}" "$UAT"; o3=$HTTP; o3c=$(j .meta.code)
call DELETE "$CUSTOMER/api/payment" "{\"reservationId\":$R3}" "$UAT"; o4=$HTTP; o4c=$(j .meta.code)
o5=$(st "$R3" | cut -d"|" -f1-2)
rec PY4 customer "남의 예약 결제·취소 거부(토큰 없음 401, 다른 고객 403)" "POST·DELETE /api/payment" "$(v '[ "$o1" = 401 ] && [ "$o2" = 401 ] && [ "$o3" = 403 ] && [ "$o3c" = p0002 ] && [ "$o4" = 403 ] && [ "$o4c" = p0002 ] && [ "$o5" = "PENDING|-" ]')" "토큰 없는 결제·취소 401, 다른 고객 토큰의 결제·취소 403 p0002, 예약·결제 그대로" "토큰 없음: 결제 HTTP $o1, 취소 HTTP $o2 / 다른 고객: 결제 HTTP $o3 $o3c, 취소 HTTP $o4 $o4c / $o5"

A=$(d 11); B=$(d 12)
for u in "$U" 900 "$U"; do curl -s -o /dev/null -X POST "$CUSTOMER/api/reservation" -H 'Content-Type: application/json' -H "Authorization: Bearer $(tok "$u")" -d "{\"userId\":$u,\"roomTypeId\":1,\"checkIn\":\"$A\",\"checkOut\":\"$B\",\"guestCount\":2}" & done; wait
cc=$(sql "SELECT CONCAT('예약 ',COUNT(*),'건, 객실 연결 ',(SELECT COUNT(*) FROM room WHERE date='$A' AND reservation_id IS NOT NULL),'개, 재고 ',(SELECT stock FROM room_type_stock WHERE date='$A')) FROM reservation WHERE check_in='$A'")
rec RS2 customer "동시 예약(객실 2개에 3건)" "POST /api/reservation" "$(v '[ "$cc" = "예약 2건, 객실 연결 2개, 재고 0" ]')" "2건만 성공, 객실 2개 연결, 재고 0" "$cc"
res 900 "$A" "$B"; x=$HTTP
cc=$(sql "SELECT CONCAT('예약 ',COUNT(*),'건, 재고 ',(SELECT stock FROM room_type_stock WHERE date='$A')) FROM reservation WHERE check_in='$A'")
rec RS3 customer "매진 날짜 예약 거부" "POST /api/reservation" "$(v '[ "${x:0:1}" = 4 ]')" "4xx(재고 없음)" "HTTP $x, $cc"
call POST "$CUSTOMER/api/reservation" "{\"userId\":$U,\"roomTypeId\":999,\"checkIn\":\"$A\",\"checkOut\":\"$B\",\"guestCount\":2}" "$UAT"
rec RS4 customer "없는 객실 유형 예약 거부" "POST /api/reservation" "$(v '[ "${HTTP:0:1}" = 4 ]')" "4xx" "HTTP $HTTP $(j .message)"

A=$(d 17); B=$(d 18)
call POST "$CUSTOMER/api/reservation" "{\"userId\":$U,\"roomTypeId\":1,\"checkIn\":\"$A\",\"checkOut\":\"$B\",\"guestCount\":2}"; n1=$HTTP
call POST "$CUSTOMER/api/reservation" "{\"userId\":900,\"roomTypeId\":1,\"checkIn\":\"$A\",\"checkOut\":\"$B\",\"guestCount\":2}" "$UAT"; n2=$HTTP; n2c=$(j .meta.code)
cc=$(sql "SELECT CONCAT('예약 ',COUNT(*),'건, 재고 ',(SELECT stock FROM room_type_stock WHERE date='$A')) FROM reservation WHERE check_in='$A'")
rec RS5 customer "예약 본인 확인(토큰 필요, 남의 회원 id 거부)" "POST /api/reservation" "$(v '[ "$n1" = 401 ] && [ "$n2" = 403 ] && [ "$n2c" = r0007 ] && [ "$cc" = "예약 0건, 재고 2" ]')" "토큰 없음 401, 다른 회원 id 403(r0007), 예약·재고 변화 없음" "토큰 없음 HTTP $n1, 다른 회원 id HTTP $n2 $n2c, $cc"

# FL1: 객실 2개를 모두 예약해 매진시킨 뒤, 결제한 예약을 취소하면 돌아온 재고로 같은 날짜를 다시 예약할 수 있어야 합니다(#83).
# 매진 상태에서 시작하므로 재예약이 성공하려면 취소가 객실과 재고를 실제로 돌려줘야 하고, 재예약은 취소로 풀린 그 객실에 연결됩니다.
A=$(d 19); B=$(d 20)
fl() { sql "SELECT CONCAT(r.status,'|',IFNULL((SELECT GROUP_CONCAT(p.status) FROM payment p WHERE p.reservation_id=r.id),'-'),'|room=',IFNULL((SELECT GROUP_CONCAT(m.id) FROM room m WHERE m.reservation_id=r.id AND m.status='RESERVED'),'-'),'|stock=',(SELECT stock FROM room_type_stock WHERE date='$A')) FROM reservation r WHERE r.id=${1:-0}"; }
res "$U" "$A" "$B"; F1=$(j .data.reservationId); f1=$HTTP
call POST "$CUSTOMER/api/payment" "{\"reservationId\":${F1:-0},\"amount\":50000}" "$UAT"; f2=$HTTP
FROOM=$(sql "SELECT id FROM room WHERE reservation_id=${F1:-0}")
res 900 "$A" "$B"; f3=$HTTP
res 900 "$A" "$B"; f4=$HTTP  # 매진: 거부되어야 함
s1=$(fl "$F1" | cut -d'|' -f1-2)'|stock='$(sql "SELECT stock FROM room_type_stock WHERE date='$A'")
call DELETE "$CUSTOMER/api/payment" "{\"reservationId\":${F1:-0}}" "$UAT"; f5=$HTTP
s2=$(fl "$F1")
res "$U" "$A" "$B"; F2=$(j .data.reservationId); f6=$HTTP
s3=$(fl "$F2")
rec FL1 customer "취소 뒤 재고 반환과 같은 날짜 재예약" "POST /api/reservation → POST·DELETE /api/payment → POST /api/reservation" "$(v '[ "$f1" = 200 ] && [ "$f2" = 200 ] && [ "$f3" = 200 ] && [ "${f4:0:1}" = 4 ] && [ "$s1" = "RESERVED|COMPLETED|stock=0" ] && [ "$f5" = 200 ] && [ "$s2" = "CANCELED|CANCELED|room=-|stock=1" ] && [ "$f6" = 200 ] && [ -n "$FROOM" ] && [ "$s3" = "PENDING|-|room=$FROOM|stock=0" ]')" "예약·결제 200, 두 번째 예약으로 매진(재고 0, 추가 예약 4xx), 취소 200 뒤 객실 해제·재고 0→1, 같은 날짜 재예약 200·PENDING·풀린 객실 연결·재고 1→0" "예약 HTTP $f1, 결제 HTTP $f2, 둘째 예약 HTTP $f3, 매진 뒤 예약 HTTP $f4, 취소 전 $s1 / 취소 HTTP $f5, $s2 / 재예약 HTTP $f6, ${s3} (풀린 객실 ${FROOM:-없음})"

# 만료 배치 대상 준비 (run-batch.sh 가 검증)
A=$(d 14); B=$(d 15)
res 900 "$A" "$B"; RX=$(j .data.reservationId)
sql "UPDATE reservation SET created_at = created_at - INTERVAL 20 MINUTE, updated_at = updated_at - INTERVAL 20 MINUTE WHERE id=${RX:-0}"
echo "$RX" >"$OUT/expire-target"
echo
echo "결과: $RES"
cut -f5 "$RES" | tail -n +2 | sort | uniq -c
