#!/usr/bin/env bash
# boot jar를 빌드하고 admin(8082)·customer(8083)·host(8084)를 격리 환경으로 띄웁니다.
# 로그와 PID는 build/baseline/ 에 남습니다. 끝나면 stop-apps.sh 로 내립니다.
. "$(dirname "$0")/env.sh"
cd "$ROOT"
./gradlew -q :yeogi-migration:bootJar :yeogi-admin:bootJar :yeogi-customer:bootJar :yeogi-host:bootJar :yeogi-batch:bootJar
java -jar yeogi-migration/build/libs/yeogi-migration-0.0.1-SNAPSHOT.jar >"$OUT/migration.log" 2>&1 || {
  echo "마이그레이션 실패. build/baseline/migration.log를 확인하세요." >&2
  exit 1
}

for m in admin customer host; do
  nohup java -jar "yeogi-$m/build/libs/yeogi-$m-0.0.1-SNAPSHOT.jar" >"$OUT/$m.log" 2>&1 &
  echo $! >"$OUT/$m.pid"
done

for m in admin customer host; do
  for _ in $(seq 1 120); do
    if grep -q "Started Yeogi" "$OUT/$m.log"; then echo "started: $m"; break; fi
    if grep -qE "APPLICATION FAILED|Application run failed" "$OUT/$m.log"; then echo "failed: $m (build/baseline/$m.log)" >&2; exit 1; fi
    sleep 1
  done
done
