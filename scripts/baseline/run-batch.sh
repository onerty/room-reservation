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
SERVER_PORT=$BATCH_PORT nohup java -jar yeogi-batch/build/libs/yeogi-batch-0.0.1-SNAPSHOT.jar >"$OUT/batch.log" 2>&1 &
BPID=$!
echo $BPID >"$OUT/batch.pid"
# 두 runner(ApplicationRunner·CommandLineRunner)는 실행 순서가 정해져 있지 않습니다(#25).
# 두 Job의 completed 로그를 모두 확인한 뒤에 종료합니다. 기동 실패, 앱 자체 종료, 시간 초과면 그때 종료합니다.
wait_note=""
for i in $(seq 1 120); do
  if grep -q "ReservationExpireJob\]\] completed" "$OUT/batch.log" && grep -q "RoomGenerationJob2\]\] completed" "$OUT/batch.log"; then break; fi
  if grep -qE "APPLICATION FAILED|Application run failed" "$OUT/batch.log"; then wait_note=" (기동 실패)"; break; fi
  if ! kill -0 "$BPID" 2>/dev/null; then wait_note=" (앱이 Job 완료 전에 종료됨)"; break; fi
  [ "$i" = 120 ] && wait_note=" (120초 내 Job 미완료)"
  sleep 1
done
kill "$BPID" 2>/dev/null
for _ in $(seq 1 30); do kill -0 "$BPID" 2>/dev/null || break; sleep 1; done
rm -f "$OUT/batch.pid"

jobs=$(sql "SELECT GROUP_CONCAT(CONCAT(i.JOB_NAME,'=',e.STATUS) ORDER BY e.JOB_EXECUTION_ID) FROM BATCH_JOB_EXECUTION e JOIN BATCH_JOB_INSTANCE i USING (JOB_INSTANCE_ID)")
st=$(sql "SELECT CONCAT(r.status,'|rooms=',(SELECT COUNT(*) FROM room m WHERE m.reservation_id=r.id),'|stock=',(SELECT stock FROM room_type_stock WHERE date=r.check_in)) FROM reservation r WHERE r.id=${RX:-0}")
ok=FAIL; echo "$jobs" | grep -q "ReservationExpireJob=COMPLETED" && [ "$st" = "CANCELED|rooms=0|stock=2" ] && ok=PASS
rec BA1 batch "미결제 예약 만료(기동 시 1회)" "ReservationExpireJob" "$ok" "COMPLETED, 대상 예약 CANCELED, 객실 해제, 재고 1→2" "$(echo "$jobs" | grep -o 'ReservationExpireJob=[A-Z]*'), 대상 #$RX: $st$wait_note"
err=$(grep -m1 -oE "IllegalStateException: [^\"]{0,60}" "$OUT/batch.log")
after_max=$(sql "SELECT MAX(date) FROM room")
ok=FAIL; echo "$jobs" | grep -q "RoomGenerationJob2=COMPLETED" && ok=PASS
rec BA2 batch "날짜별 객실 생성" "RoomGenerationJob2" "$ok" "COMPLETED, 이후 날짜 객실 생성" "$(echo "$jobs" | grep -o 'RoomGenerationJob2=[A-Z]*') ${err}, 객실 마지막 날짜 $before_max → $after_max$wait_note"
echo
cut -f5 "$RES" | tail -n +2 | sort | uniq -c
