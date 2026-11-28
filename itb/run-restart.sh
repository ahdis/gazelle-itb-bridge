#!/bin/bash
# The restart run: a pending interaction survives a restart of the bridge's container.
#
#   BRIDGE_CONTAINER=<container name> itb/run-restart.sh
#
# It runs iuaHcpTokenPerson with the acknowledgement delegated to the adapter, as run-iua-person.sh does, and
# between the moment the acknowledgement is pending and the moment the person acknowledges it
#
#   1. restarts the container named in BRIDGE_CONTAINER (docker restart <name>),
#   2. waits until the bridge is ready again (GET /q/health/ready),
#   3. requires that GET /interactions lists the interaction with the id it had before.
#
# Then the person acknowledges and runs the client. Expected: SUCCESS. Exit 0 only then. Against a bridge whose
# sessions are in memory the interaction is gone after the restart: the script says so, stops the ITB session and
# exits 1.
#
# It restarts that one container, by that name, and nothing else: no other container, no process, no compose
# project. Without BRIDGE_CONTAINER it exits 2 before it calls ITB. The name is never guessed: for the compose
# file of this directory it is <project>-bridge-1, gazelle-itb-bridge-adapter-bridge-1 by default
# (docker compose -f itb/docker-compose.bridge.yml ps).
#
# It is not part of run-net.sh: the Python reference adapter keeps nothing over a restart and cannot pass it,
# and the jar has no container to restart.
#
#   SKIP_IUA=1            do nothing and say so: the ch-iua simulator is private
#   GAZELLE_SIM_ADAPTER   the adapter as this machine reaches it: the address the container is published on
#   everything else: run-iua-person.sh and env.sh
#
# ITB's parameter GazelleSimAdapter must point at the same adapter (itb/use-adapter.sh).
set -euo pipefail
. "$(dirname "$0")/env.sh"

LABEL="iuaHcpTokenPerson [the bridge restarted before the acknowledgement]"
if [ -n "${SKIP_IUA:-}" ]; then echo "skipped $LABEL (SKIP_IUA=1: it needs the ch-iua simulator)"; exit 0; fi

if [ -z "${BRIDGE_CONTAINER:-}" ]; then
  echo "usage: BRIDGE_CONTAINER=<the bridge's container> $0" >&2
  echo "Nothing was started and nothing restarted. The container's name: docker compose -f itb/docker-compose.bridge.yml ps" >&2
  exit 2
fi
running=$(docker inspect -f '{{.State.Running}}' "$BRIDGE_CONTAINER" 2> /dev/null || true)
if [ "$running" != true ]; then
  echo "No running container '$BRIDGE_CONTAINER'. Nothing was started and nothing restarted." >&2
  exit 2
fi

echo "$LABEL; the container: $BRIDGE_CONTAINER"
unset SKIP
RESTART_BEFORE_ACK="$BRIDGE_CONTAINER" exec "$ITB_DIR/run-iua-person.sh"
