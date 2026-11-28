#!/usr/bin/env bash
# boot jar를 빌드하고 admin·customer·host를 격리 환경으로 띄웁니다.
# 포트는 8082·8083·8084에 BASELINE_PORT_OFFSET을 더한 값입니다(SERVER_PORT로 전달).
# 로그와 PID는 build/baseline/ 에 남습니다. 끝나면 stop-apps.sh 로 내립니다.
. "$(dirname "$0")/env.sh"
cd "$ROOT"
for m in admin customer host batch; do
  p=$(app_port "$m")
  if port_busy "$p"; then
    echo "포트 $p($m)를 이미 다른 프로세스가 쓰고 있습니다. BASELINE_PORT_OFFSET을 바꾸거나 그 프로세스를 내리세요." >&2
    exit 1
  fi
done
echo "baseline: 브랜치 $BRANCH, 스키마 $BASELINE_DB, 포트 $ADMIN_PORT~$BATCH_PORT, Redis DB $BASELINE_REDIS_DB"
./gradlew -q :yeogi-migration:bootJar :yeogi-admin:bootJar :yeogi-customer:bootJar :yeogi-host:bootJar :yeogi-batch:bootJar
java -jar yeogi-migration/build/libs/yeogi-migration-0.0.1-SNAPSHOT.jar >"$OUT/migration.log" 2>&1 || {
  echo "마이그레이션 실패. build/baseline/migration.log를 확인하세요." >&2
  exit 1
}

for m in admin customer host; do
  SERVER_PORT=$(app_port "$m") nohup java -jar "yeogi-$m/build/libs/yeogi-$m-0.0.1-SNAPSHOT.jar" >"$OUT/$m.log" 2>&1 &
  echo $! >"$OUT/$m.pid"
done

for m in admin customer host; do
  for _ in $(seq 1 120); do
    if grep -q "Started Yeogi" "$OUT/$m.log"; then echo "started: $m (port $(app_port "$m"))"; break; fi
    if grep -qE "APPLICATION FAILED|Application run failed" "$OUT/$m.log"; then echo "failed: $m (build/baseline/$m.log)" >&2; exit 1; fi
    sleep 1
  done
done
