#!/bin/bash
# Run the test case mcsdDirectory over ITB's REST API, once per Directory sequence of the Gazelle mCSD
# simulator, against a Directory under test; then once against a Directory that drops the traceparent response
# header, which must fail.
#
#   seven sequences against MCSD_DIRECTORY                   SUCCESS each
#   the first sequence against MCSD_DIRECTORY_NO_TRACEPARENT FAILURE
#
# Exit 0 only if every result is the expected one; a sequence that differs is marked with !! and the rest
# still run. Needs ITB set up, the adapter, the mCSD simulator (simulators/start-mcsd-simulator.sh, 8648) and
# two Directories, by default the stub of this repository:
#
#   itb/simulators/mcsd-directory-sut.py &                        # 8649
#   itb/simulators/mcsd-directory-sut.py 8659 --no-traceparent &  # 8659
#
#   MCSD_DIRECTORY, MCSD_DIRECTORY_NO_TRACEPARENT   their FHIR base URLs, as the simulator reaches them
#   SEQUENCES="Transaction Bundle"                  a subset, one name per line; NEGATIVE=0 leaves out the last run
#   ITB_URL, GAZELLE_SIM_ADAPTER, ITB_ORG_KEY, ITB_SYSTEM, ITB_ACTOR: env.sh
set -euo pipefail
. "$(dirname "$0")/env.sh"

GOOD=${MCSD_DIRECTORY:-http://127.0.0.1:8649/fhir}
BAD=${MCSD_DIRECTORY_NO_TRACEPARENT:-http://127.0.0.1:8659/fhir}
PREFIX="EPR mCSD ITI-130 Directory - "
SEQUENCES=${SEQUENCES:-"Add Update and Delete a PractitionerRole
Add Update and Delete a Practitioner
Add Update and Delete an Organization
Transaction Bundle
Create PractitionerRole - Error Case
Update PractitionerRole - Error Case
Transaction - Error Case"}

require_directory() {  # base-url what
  local code
  code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$1/metadata" || true)
  [ -n "$code" ] && [ "$code" != 000 ] && return 0
  echo "No Directory at $1 ($2). Nothing was started. See the header of $0." >&2
  exit 2
}

require_adapter
require_simulator "Gazelle mCSD simulator" "$MCSD_SIMULATOR_URL" "See README.md, mCSD."
require_directory "$GOOD" "MCSD_DIRECTORY"
[ "${NEGATIVE:-1}" = 0 ] || require_directory "$BAD" "MCSD_DIRECTORY_NO_TRACEPARENT, the stub started with --no-traceparent"

failed=""
run() {  # sequence  directory  expected  label
  local session
  session=$(python3 -c 'import json, sys; print(json.dumps({"system": sys.argv[3], "actor": sys.argv[4],
    "testCase": ["mcsdDirectory"], "waitForCompletion": True, "maximumWaitTime": 180000,
    "inputMapping": [{"input": {"name": "sequenceId", "value": sys.argv[1], "embeddingMethod": "STRING"}},
                     {"input": {"name": "directoryBaseUrl", "value": sys.argv[2], "embeddingMethod": "STRING"}}]}))' \
    "$PREFIX$1" "$2" "$ITB_SYSTEM" "$ITB_ACTOR" | itb_start)
  print_session "mcsdDirectory [$4]" "$session" "$3" || failed="$failed [$4]"
  echo
}

while IFS= read -r seq; do
  [ -n "$seq" ] || continue
  run "$seq" "$GOOD" "$(expected_result mcsdDirectory SUCCESS)" "$seq"
done <<< "$SEQUENCES"

if [ "${NEGATIVE:-1}" != 0 ]; then
  echo "-- against a Directory that drops the traceparent response header ($BAD)"
  run "Add Update and Delete a PractitionerRole" "$BAD" FAILURE "Add Update and Delete a PractitionerRole, Directory without traceparent"
fi

[ -z "$failed" ] || { echo "NOT as expected: mcsdDirectory$failed" >&2; exit 1; }
