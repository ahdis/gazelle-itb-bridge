# Proposal: add-interaction-relay

Phase 2 of `../gazelle-itb-bridge-plan.md`.

## Why

ITB's REST API cannot complete an `interact` step. The Python adapter solves that for a test case that delegates the
step to it: it holds the step and lets a script complete it over `/interactions`. The bridge only acknowledges such
a step today and never completes it, so `iuaHcpTokenPerson` with `delegateInteractions=true` cannot pass through the
bridge, and the Python adapter cannot be replaced (phase 3) before it does.

## What Changes

- A `receive` whose inputs carry `interaction` is recorded as a pending interaction of its session (it was
  acknowledged and forgotten in phase 1) and held until someone completes it or the session ends.
- `GET /interactions[?itbSession=<id>]` lists the pending interactions as JSON, with the Python adapter's field
  names (`id`, `since`, and the step's `handlerConfig` inputs: `interaction`, `itbSession`, `instruction`, …).
- `POST /interactions/{id}` with a JSON object completes one: ITB is notified at
  `{Gitb-Reply-To}/notifyForMessage` with the `callId` of the held `receive` and a TAR whose context has the posted
  fields and `completed` = `true`. Unknown id: `404`.
- `finalize` drops the session's pending interactions. The timeout run relies on it: ITB ends the step on its own
  timeout without telling the handler, the test case exits and finalizes.
- The test suite is not changed: `../maestro-tutorial/itb/testsuite/gazelle-sim/testCases/iuaHcpTokenPerson.xml`
  is the contract, and `../maestro-tutorial/itb/run-iua-person.sh` must work unchanged.
- No change to the module definition: phase 1's already has the inputs `interaction`, `itbSession`, `instruction`
  (all optional) and the output `completed`, with the Python adapter's names and types (compared, see design D1).

Assumptions (the plan leaves these open; the simplest option is taken):

- Pending interactions live in memory, in phase 1's session store. Persistence is phase 4.
- The bridge has no timeout of its own for an interaction. ITB's `timeout` on the step and `finalize` end it.
- `/interactions` has no authentication, as in Python; the bridge binds `127.0.0.1` by default. Authentication is
  phase 4 (hosting).

Out of scope:

- Any change to `maestro-tutorial` (test suite, scripts, the Python adapter) or to ITB or the simulators.
- Moving the test suite and scripts into this repository, and switching the default adapter (phase 3).
- Container image, health endpoints, persistence, authentication (phase 4).
- A user interface for pending interactions.

Acceptance net for this change, against ITB 1.30.0 with `GazelleSimAdapter` at `http://host.docker.internal:8161`
(set with `POST /api/rest/configure/domain`, set back to `:8160` afterwards):

| Run | Python baseline | Must give |
|---|---|---|
| `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8161 ../maestro-tutorial/itb/run-iua-person.sh` (delegated) | SUCCESS, 21 checks PASSED | the same |
| the same with `SKIP=1` | SUCCESS | the same |
| timeout run: `iuaHcpTokenPerson` started with `delegateInteractions=true`, `acknowledgeTimeout=5000`, nobody acknowledges | FAILURE about 5 s after the step started, (B) not resumed, the pending interaction dropped | the same, and `GET /interactions` empty afterwards |
| `run-gazelle-sim.sh` (regression) | SUCCESS / FAILURE as expected / SUCCESS, 21 PASSED | the phase 1 result |
| `run-mcsd.sh` (regression) | 7 × SUCCESS, FAILURE as expected | the phase 1 result |
| the ITB UI walkthrough (Playwright scripts in the driver's scratchpad) | SUCCESS, SUCCESS | run by the driver, not by the worker |

Two findings about the scripts, read in `run-iua-person.sh` at maestro-tutorial `ed0c25d`:

- The script takes the adapter address from **`GAZELLE_SIM_ADAPTER`**, not `ADAPTER` (it assigns `ADAPTER` itself).
  With `ADAPTER=…` it would poll the Python adapter on 8160 and stop after 30 s with *no pending acknowledgement*.
  No change to the script is needed.
- With `SKIP=1` the script reads the issuer from **ITB's session log** (`POST /api/rest/tests/status` with
  `withLogs`), where the test case's `log` step writes the instruction. It does not read the Python adapter's log
  and does not call the adapter at all, so it works against the bridge as it is.

The timeout run has no script: the baseline was a start call by hand. The change records the call in
`acceptance.md`. A script for it belongs to phase 3, where the scripts move here.

## Capabilities

### New Capabilities

- `interaction-relay`: a delegated ITB `interact` step is held as a pending interaction, listed and completed over
  the bridge's own HTTP API, and dropped when its session ends.

### Modified Capabilities

None. `simulation-messaging` already states the two things this change relies on, and neither changes: a `receive`
with an input `interaction` does not wait for a simulation report (requirement *Waiting for the report*), and
`finalize` ends the session (requirement *Transactions and end of session*). The module definition is unchanged.

## Impact

- Code: a new resource for `/interactions`; phase 1's session store gains the pending interactions; the `receive`
  operation records instead of only logging. The notification goes through phase 1's `Notifier` and `Tars`.
- API: two new operations on the bridge's port, `GET /interactions` and `POST /interactions/{id}`. The GITB
  operations and the simulator callback are unchanged.
- Dependencies: none new.
- In this repository: `README.md` (status, the two operations), `acceptance.md` (a section for this change).
- Documents outside this repository that will need changing (the driver does these):
  - `../gazelle-itb-bridge-plan.md`: phase 2 status and result; the acceptance table names the timeout run's call.
  - `../AGENTS.md`: the rows `gazelle-itb-bridge/` and `gazelle-itb-bridge-plan.md` (phase 2 done, next phase 3).
  - `../maestro-tutorial/itb/README.md`: the paragraph *A Quarkus port is in progress* ("without `/interactions`",
    "This adapter stays the default until the bridge also has the interaction relay"), and that
    `run-iua-person.sh` is pointed at another adapter with `GAZELLE_SIM_ADAPTER`.
  - `../maestro-tutorial/TODO.md` and `../WORKSPACE.md`, where they mention the bridge's state.
  - `openspec/config.yaml` here needs no change.
