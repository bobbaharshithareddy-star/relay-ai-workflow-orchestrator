#!/usr/bin/env bash
# Kill-and-resume drill for Relay (macOS / Linux / Git Bash).
# Prereqs: mock world on :9210, backend running as a JAR (see README) so we can kill -9 it.
#   RELAY_JAR=backend/target/relay-orchestrator-1.0.0.jar ./scripts/kill_and_resume_drill.sh
set -euo pipefail
BASE=${RELAY_URL:-http://localhost:8080}
WORLD=${WORLD_URL:-http://localhost:9210}
TOKEN=${RELAY_TOKEN:-relay-demo-token}
JAR=${RELAY_JAR:-backend/target/relay-orchestrator-1.0.0.jar}

echo "== 1. reset mock world"
curl -s -X POST "$WORLD/admin/reset" -d '{}' ; echo

echo "== 2. trigger wf_slow_fulfillment (pay_201)"
RUN=$(curl -s -X POST "$BASE/workflows/wf_slow_fulfillment/trigger" -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"input":{"order_id":"ord_2003","customer_email":"lena@example.com"}}' \
  | python3 -c 'import sys,json;print(json.load(sys.stdin)["run_id"])')
echo "run: $RUN"

echo "== 3. wait for the confirmation e-mail in the ledger"
until curl -s "$WORLD/admin/ledger" | grep -q '"email.send"'; do sleep 0.5; done
sleep 2
echo "== 4. kill -9 the Relay process during the 20 s pack_delay"
PID=$(pgrep -f "relay-orchestrator" | head -1)
kill -9 "$PID"; echo "killed pid $PID at $(date +%T)"
curl -s "$BASE/health" >/dev/null 2>&1 && echo "still up?!" || echo "engine is down"

echo "== 5. restart Relay"
nohup java -jar "$JAR" > relay-restart.log 2>&1 &
until curl -s "$BASE/health" >/dev/null 2>&1; do sleep 1; done
echo "restarted at $(date +%T)"

echo "== 6. wait for the run to finish"
for i in $(seq 1 60); do
  ST=$(curl -s "$BASE/runs/$RUN" -H "Authorization: Bearer $TOKEN" | python3 -c 'import sys,json;print(json.load(sys.stdin)["status"])')
  echo "  status: $ST"; [[ "$ST" == "succeeded" || "$ST" == "failed" ]] && break; sleep 2
done

echo "== 7. duplication check"
python3 scripts/duplication_check.py --url "$WORLD"
