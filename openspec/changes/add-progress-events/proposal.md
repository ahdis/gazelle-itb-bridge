# Proposal: add-progress-events

## Why

While a simulation runs, an ITB user sees nothing until the simulator's report arrives: a person who runs a client
against ch-iua's Authorization Server simulator (B) waits for up to five minutes without knowing whether (B) saw a
request. A simulator knows what it observes as it happens. This change lets a simulator that supports it report
progress, and the bridge shows it live in ITB's test session log ("View log"), without a change to the Gazelle
Simulation Service API: no new endpoint on the simulator, no new field in setup, report or callback.

The interface between simulator and bridge is fixed by the driver (the progress-event interface of 2026-12-01,
shared with ch-iua-simulator, where (B) is extended in parallel by another worker). This proposal covers the
bridge's side of it only.

## What Changes

- **Opt-in at setup.** Before a setup, the bridge reads the simulator's sequences
  (`GET {simulator}/simulation/v1/sequences`). Only when the sequence of the setup declares a parameter
  `progress_url` does the bridge add that parameter to the setup, with the value
  `<bridge.public-url>/simulation/v1/progress?session=<bridge session id>`. For every other sequence the setup is
  the request of today, byte for byte. A lookup that fails (simulator down, slow, no such sequence, an answer that
  is not a list) switches progress off for that setup and nothing else: the setup goes on as today.
- **A new endpoint, `POST /simulation/v1/progress?session=<id>`**, for the simulator's events
  (`{"level", "message"}` and the optional `step`, `requirement`, `result`). It answers `204` for a session the
  bridge knows, `404` for one it does not know or that has ended, `400` for a body that is not an event, `413`
  above 8 KiB. It answers at once; forwarding happens afterwards. At most 500 events per session are forwarded
  (configurable); one notice says that the rest is not shown.
- **Forwarding to ITB's log.** Each accepted event becomes one `POST {Gitb-Reply-To}/log` (`rest/gitb_client.json`,
  `LogRequest`) with the bridge's session id, the event's level and one line of text:
  `[<simulator's role>] <step> - <requirement> <result> - <message>`. Events of one session reach ITB in the order
  the bridge accepted them. A forward that fails is logged and dropped, never retried, and holds up neither the
  simulator nor the next event.
- **No effect on the verdict.** Events never touch the session's reports, its waiting `receive` calls or a TAR. The
  SimulationReport stays the only result.
- **The endpoint is open like the report callback**, and for the same reason; the bearer tokens of
  `api-authentication` do not apply to it. `bridge.loopback-host` applies to the two new outgoing calls (the
  sequence lookup and `/log`), not to the URL handed to the simulator.
- **Settings**: `bridge.progress.enabled` (default `true`; `false` means no lookup, no parameter, and `404` on the
  endpoint), `bridge.progress.max-events` (500), `bridge.progress.lookup-timeout` (3 s),
  `bridge.progress.forward-timeout` (5 s).
- **Tests**: the stub simulator learns to list sequences that declare `progress_url` and to post events; the stub
  ITB records `/log` calls and can be made to fail or to be slow.
- **Acceptance net**: `run-iua-person.sh` can require progress lines in the session log (`EXPECT_PROGRESS=1`), and
  the walkthrough `itb/ui/iua-person.mjs` can keep "View log" open while the client runs and check that (B)'s
  lines arrive while it is open, in the order of the client's steps (`ITB_UI_PROGRESS=1`).

## Assumptions

Where the brief left a detail open, the simplest option was taken:

- **The lookup is made at every setup and not cached.** One extra `GET` per setup (38 KB and 8 ms for (B) on
  loopback) is cheaper than a cache that can be wrong: (B) is redeployed with the new parameter while the bridge
  keeps running. A cache keyed by the simulator's sequence checksum is the later optimisation (design D2).
- **ITB gets the bridge's own session id** (the one from `initiate`) as `LogRequest.sessionId`. The probe showed
  that ITB 1.30.0 accepts it as well as its test session id; the bridge always knows its own (design D5).
- **The simulator's name in a log line is the name of the sequence's first simulated role**
  (`ch-iua-authorization-server` for (B)), read in the same lookup. The Simulation Service API has no simulator
  name, and a new module input would change the module definition for both adapters (design D6).
- **A message longer than 500 characters is cut, not refused**; a line break in it becomes a space.
- **Progress state is in memory only.** After a restart of the bridge a session that survived on disk still takes
  events; its lines then carry the label `simulator` and the cap counts from zero.

## Out of scope

- ch-iua-simulator: (B)'s parameter and its events are built there by another worker. This change does not edit
  that repository.
- The Python reference adapter: not changed. It never sends `progress_url`, so a simulator behaves towards it as
  today.
- The Gazelle Simulation Service API, Maestro, the simulation gateway: unchanged.
- A new test case, a new module input or output, a change to a TAR or to the session files on disk.
- Progress for delegated interactions, and events from anything other than a simulator.
- Retrying or storing events; showing progress anywhere but ITB's session log.

## Acceptance net

Baseline: `itb/out/net-bridge.txt` and `itb/out/net-python.txt` of 2026-11-28, 98 lines each, identical.

| Script | Baseline | With this change |
|---|---|---|
| `run-net.sh <label> <url of the bridge under test>` | 98 lines, every script exits 0 | identical to `net-bridge.txt` and to `net-python.txt`: neither Hello Gazelle nor mCSD declares the parameter, and until ch-iua's change is applied (B) does not either |
| `run-net.sh python` | 98 lines | unchanged, the adapter is not touched |
| after ch-iua's change (the driver says when): `run-net.sh` through the bridge and through Python | — | still identical: the summary keeps test results, steps and report items and drops session log lines, and events change none of the former |
| `EXPECT_PROGRESS=1 run-iua-person.sh` against the real (B) | SUCCESS, no progress line | SUCCESS, and at least one `[ch-iua-authorization-server]` line in the session log |
| `ITB_UI_PROGRESS=1 node itb/ui/iua-person.mjs` | SUCCESS | SUCCESS, lines arrive while "View log" is open, in the order of the client's steps (may be run by the driver: it needs `ITB_VENDOR_PASSWORD`) |

How the comparison with the Python adapter stays meaningful: the two adapters now differ in one deliberate way (the
bridge offers `progress_url`, Python does not), and that difference is visible only in session log lines, which the
summary never contained. Everything the summary does contain must still be identical; a simulator whose *report*
changed because it was given `progress_url` would show up as a diverged line, which is exactly the failure the
interface forbids.

## Capabilities

### New Capabilities

- `progress-events`: the opt-in at setup, the progress endpoint with its answers and limits, and the forwarding of
  events to ITB's session log.

### Modified Capabilities

- `api-authentication`: "What stays open" also names the progress endpoint.
- `container-deployment`: "The loopback host for outgoing calls" also names the sequence lookup and `/log`.
- `acceptance-net`: the person's run can require progress lines, the walkthrough can check them live, and the
  comparison of two adapters names the one deliberate difference.

## Impact

- Code: a new package for progress (endpoint, opt-in lookup, forwarder); `Http` gains a `GET`; `SendHandler` asks
  for the opt-in before a setup; `MessagingResource.finalize` ends a session's progress. `SessionStore`, the
  session files, `ReportMapper`, `Notifier` and the module definition are not changed.
- Simulators: every setup is preceded by one `GET /simulation/v1/sequences`. A simulator that does not declare the
  parameter sees nothing else.
- ITB: one more callback operation is used, `/log`, on the address ITB already gives in `Gitb-Reply-To`.
- Docs in this repository: `README.md`, `itb/README.md`, `application.properties`, `acceptance.md`.
- Docs outside this repository, for the driver (this change does not touch them):
  - `AGENTS.md` of the workspace: the row of `gazelle-itb-bridge` (progress events, the endpoint, the settings),
    and one entry under "Things that will surprise you" (ITB's `/log` answers `204` for an unknown session and
    `403` for an ended one; the session dashboard's log does not refresh, the execution page's does).
  - `gazelle-itb-bridge-plan.md`: a phase 5 row for this change.
  - `DEVELOPING.md`: the progress-event interface as a convention for new simulators, and a durable home for the
    interface text, which is in a session scratchpad today.
  - The private tutorial repository: `itb-gui-tutorial.md` (the ch-iua part: "View log" shows (B)'s progress, with
    a screenshot), `ch-iua-simulators.md` (the parameter `progress_url`, and that Maestro does not set it), the
    README section "Gazelle simulators from ITB" of the Python adapter (it does not forward progress: a named
    difference), `TODO.md`.
  - `WORKSPACE.md`, if it lists the bridge's settings.
