#!/bin/bash
# Point ITB's domain parameter GazelleSimAdapter at an adapter. The next test session uses it; ITB needs no
# restart. Nothing else is changed.
#
#   itb/use-adapter.sh bridge     http://host.docker.internal:8161   gazelle-itb-bridge (the default)
#   itb/use-adapter.sh python     http://host.docker.internal:8160   the Python reference adapter
#   itb/use-adapter.sh <url>      any other adapter, as ITB reaches it
#
# A URL on 127.0.0.1 or localhost is rewritten to host.docker.internal, which is the host as ITB in Docker
# sees it; GAZELLE_SIM_ADAPTER_URL=<url> itb/use-adapter.sh <anything> sets the value as given instead.
# The run scripts choose their adapter by GAZELLE_SIM_ADAPTER; run-net.sh keeps the two together.
set -euo pipefail

case "${1:-}" in
  bridge) url=http://127.0.0.1:8161 ;;
  python) url=http://127.0.0.1:8160 ;;
  http://*|https://*) url=${1%/} ;;
  *) echo "usage: $0 bridge | python | <url>" >&2; exit 2 ;;
esac

. "$(dirname "$0")/env.sh"
value=${GAZELLE_SIM_ADAPTER_URL:-$(adapter_for_itb "$url")}

body=$(python3 -c 'import json, sys; print(json.dumps({"key": "GazelleSimAdapter", "value": sys.argv[1]}))' "$value")
set_with() {  # method -> the HTTP status
  curl -sS -o /dev/null -w '%{http_code}' -X "$1" "$ITB_URL/api/rest/configure/domain" \
    -H "ITB-API-KEY: $ITB_COMMUNITY_KEY" -H "Content-Type: application/json" -d "$body"
}
code=$(set_with POST)                               # update
case "$code" in 2*) ;; *) code=$(set_with PUT) ;; esac   # or create, on an instance that has none yet
case "$code" in
  2*) echo "GazelleSimAdapter = $value  (HTTP $code, $ITB_URL)" ;;
  *)  echo "could not set GazelleSimAdapter at $ITB_URL: HTTP $code" >&2; exit 1 ;;
esac
