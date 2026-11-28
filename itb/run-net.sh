#!/bin/bash
# The whole acceptance net through one adapter, and a summary of it to compare with another adapter's.
#
#   itb/run-net.sh bridge              through gazelle-itb-bridge on 8161      -> out/net-bridge.txt
#   itb/run-net.sh python              through the Python reference adapter on 8160 -> out/net-python.txt
#   itb/run-net.sh <label> [bridge|python|<url>]    any label; the adapter defaults to GAZELLE_SIM_ADAPTER
#   diff itb/out/net-bridge.txt itb/out/net-python.txt      # prints nothing: the two have not diverged
#
# It points ITB's parameter GazelleSimAdapter at the adapter first (use-adapter.sh), so that ITB and the
# scripts talk to the same one, then runs run-gazelle-sim.sh, run-mcsd.sh, run-iua-person.sh, the same with
# SKIP=1, and run-timeout.sh. Exit 0 only if every script exits 0. SKIP_IUA=1 leaves out the runs that need
# the private ch-iua simulator and lists them as skipped.
#
# out/net-<label>.log is everything the scripts printed. out/net-<label>.txt is the summary: per run the test
# case with its result, each step with its result, each report item with its level, and nothing that changes
# from run to run. The filter is at the end of this file; SUMMARY_ONLY=1 itb/run-net.sh <label> applies it
# again to an existing log, without running anything.
set -uo pipefail
label=${1:?usage: $0 <label> [bridge|python|<url>]}
case "${2:-$label}" in
  bridge) export GAZELLE_SIM_ADAPTER=http://127.0.0.1:8161 ;;
  python) export GAZELLE_SIM_ADAPTER=http://127.0.0.1:8160 ;;
  http://*|https://*) export GAZELLE_SIM_ADAPTER=${2%/} ;;
esac
. "$(dirname "$0")/env.sh"
export GAZELLE_SIM_ADAPTER
LOG="$ITB_OUT/net-$label.log"
SUMMARY="$ITB_OUT/net-$label.txt"

failed=""
run() {  # title  command...
  local title=$1; shift
  echo "== $title =="
  "$@" || failed="$failed; $title"
  echo
}
if [ -n "${SUMMARY_ONLY:-}" ]; then
  [ -f "$LOG" ] || { echo "no $LOG to summarise" >&2; exit 2; }
else
require_adapter
"$ITB_DIR/use-adapter.sh" "$GAZELLE_SIM_ADAPTER" || exit 1
{
  run "run-gazelle-sim.sh" "$ITB_DIR/run-gazelle-sim.sh"
  run "run-mcsd.sh" "$ITB_DIR/run-mcsd.sh"
  run "run-iua-person.sh" "$ITB_DIR/run-iua-person.sh"
  run "SKIP=1 run-iua-person.sh" env SKIP=1 "$ITB_DIR/run-iua-person.sh"
  run "run-timeout.sh" "$ITB_DIR/run-timeout.sh"
  [ -z "$failed" ] && echo "== every script exited 0 ==" || echo "== NOT as expected${failed} =="
} 2>&1 | tee "$LOG"
fi

# The summary filter. Kept: the section titles, the result lines (ok / !! / skipped), the step lines and the
# report item lines. Dropped: everything else the scripts print (session ids of their own, issuers, elapsed
# times, the client's exit) and the session-log lines. Replaced in what is kept: the session id of a result
# line, and every UUID, together with a counter that follows it (the Hello Gazelle simulator numbers its
# errors: "Error id <uuid>-12").
python3 - "$LOG" > "$SUMMARY" <<'PY'
import re, sys
uuid = re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(-\d+)?")
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    line = line.rstrip("\n")
    kept = line.startswith(("== ", "ok ", "!! ", "skipped ")) or (line.startswith("      ") and not line.startswith("      log:"))
    if not kept:
        continue
    line = re.sub(r" \(session [^)]*\)$", "", line)
    print(uuid.sub("<uuid>", line))
PY
echo "summary: $SUMMARY ($(wc -l < "$SUMMARY" | tr -d ' ') lines); everything: $LOG"
grep -q '^== every script exited 0 ==$' "$LOG"
