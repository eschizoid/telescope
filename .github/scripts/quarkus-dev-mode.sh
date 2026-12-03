#!/usr/bin/env bash
# Starts the Quarkus demo in dev mode and calls one mapped endpoint. Passes on a 200 whose body is
# the mapped one, with no Dev UI error about an extension descriptor; fails as soon as dev mode
# answers with a server error or the build stops, and gives up after about six minutes otherwise.
set -u

cd "$(dirname "$0")/../.." || exit 2
work=$(mktemp -d)
log="$work/quarkus-dev.log"

# Gradle runs in a process group of its own. The single-use daemon it forks may run in another
# session, so the dev-mode JVM, found by its jar, is stopped first: the quarkusDev task then ends,
# and Gradle and its daemon exit with it. The group is stopped after that, whatever is left of it.
perl -e 'setpgrp(0, 0); exec @ARGV' ./gradlew --no-daemon :examples:demo:quarkus:quarkusDev \
  -Dquarkus.http.port=18080 -Dquarkus.console.enabled=false > "$log" 2>&1 &
group=$!
devJar="$PWD/examples/demo/quarkus/build/quarkus-dev.jar"

stop() {
  pkill -TERM -f "$devJar" 2> /dev/null
  for _ in $(seq 1 30); do
    kill -0 "$group" 2> /dev/null || break
    sleep 1
  done
  kill -TERM -- "-$group" 2> /dev/null
  sleep 2
  kill -KILL -- "-$group" 2> /dev/null
  pkill -KILL -f "$devJar" 2> /dev/null
  return 0
}
trap stop EXIT

for _ in $(seq 1 180); do
  status=$(curl -s --max-time 5 -o "$work/orders.json" -w '%{http_code}' http://localhost:18080/orders || true)
  # GET /orders maps each Order to an OrderSummary, whose customerName the entity lacks.
  if [ "$status" = 200 ] && grep -q '"customerName"' "$work/orders.json"; then
    if grep -q "Failed to process extension descriptor" "$log"; then
      echo "Dev UI could not read an extension descriptor: a quarkus-extension.yaml without its artifact key."
      tail -n 80 "$log"
      exit 1
    fi
    echo "Dev mode served the mapped endpoint"
    exit 0
  fi
  # Dev mode answers every request with a 500 once the application fails to start.
  if [ "${status:0:1}" = 5 ]; then break; fi
  kill -0 "$group" 2> /dev/null || break
  sleep 2
done

echo "Dev mode did not serve the mapped endpoint (last status: $status). A telescope class not found at startup" \
  "means a telescope project is reached before :quarkus in the dependency list, or telescope-jackson is not taken" \
  "through the with-jackson variant."
tail -n 80 "$log"
exit 1
