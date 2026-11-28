#!/usr/bin/env bash
# 배치 앱을 한 번 띄워 기동 시 실행되는 두 Job(ReservationExpireJob, RoomGenerationJob2)을 검증합니다.
# 전제: run-scenarios.sh 가 만료 대상 예약을 준비해 둠(build/baseline/expire-target).
. "$(dirname "$0")/env.sh"
set +e
RES="$OUT/results.tsv"
rec() {
  printf '%s\t%s\t%s\t%s\t%s\t%s\t%s\n' "$1" "$2" "$3" "$4" "$5" "$6" "$7" >>"$RES"
  printf '[%-7s] %-6s %s — %s\n' "$5" "$1" "$3" "$7"
}
RX=$(cat "$OUT/expire-target" 2>/dev/null)
before_max=$(sql "SELECT MAX(date) FROM room")

cd "$ROOT"
nohup java -jar yeogi-batch/build/libs/yeogi-batch-0.0.1-SNAPSHOT.jar >"$OUT/batch.log" 2>&1 &
echo $! >"$OUT/batch.pid"
for _ in $(seq 1 120); do
  grep -qE "RoomGenerationJob2\]\] completed|APPLICATION FAILED|Application run failed" "$OUT/batch.log" && break
  sleep 1
done
kill "$(cat "$OUT/batch.pid")" 2>/dev/null; rm -f "$OUT/batch.pid"

jobs=$(sql "SELECT GROUP_CONCAT(CONCAT(i.JOB_NAME,'=',e.STATUS) ORDER BY e.JOB_EXECUTION_ID) FROM BATCH_JOB_EXECUTION e JOIN BATCH_JOB_INSTANCE i USING (JOB_INSTANCE_ID)")
st=$(sql "SELECT CONCAT(r.status,'|rooms=',(SELECT COUNT(*) FROM room m WHERE m.reservation_id=r.id),'|stock=',(SELECT stock FROM room_type_stock WHERE date=r.check_in)) FROM reservation r WHERE r.id=${RX:-0}")
ok=FAIL; echo "$jobs" | grep -q "ReservationExpireJob=COMPLETED" && [ "$st" = "CANCELED|rooms=0|stock=2" ] && ok=PASS
rec BA1 batch "미결제 예약 만료(기동 시 1회)" "ReservationExpireJob" "$ok" "COMPLETED, 대상 예약 CANCELED, 객실 해제, 재고 1→2" "$(echo "$jobs" | grep -o 'ReservationExpireJob=[A-Z]*'), 대상 #$RX: $st"
err=$(grep -m1 -oE "IllegalStateException: [^\"]{0,60}" "$OUT/batch.log")
after_max=$(sql "SELECT MAX(date) FROM room")
ok=FAIL; echo "$jobs" | grep -q "RoomGenerationJob2=COMPLETED" && ok=PASS
rec BA2 batch "날짜별 객실 생성" "RoomGenerationJob2" "$ok" "COMPLETED, 이후 날짜 객실 생성" "$(echo "$jobs" | grep -o 'RoomGenerationJob2=[A-Z]*') ${err}, 객실 마지막 날짜 $before_max → $after_max"
echo
cut -f5 "$RES" | tail -n +2 | sort | uniq -c
