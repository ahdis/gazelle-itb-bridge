# Design: add-progress-events

Each claim below is marked **[verified]** (read in code or a schema, or run, with where and when) or **[estimate]**
(an inference or a number that was not measured). "The probe" is the run of 2026-12-01 on a throwaway ITB 1.30.0
(compose project `itb-progress-probe`, ports 9100 and 8180, created from `itb/docker-compose.yml` and
`itb/setup-itb.sh`, removed with its volumes afterwards) with a throwaway messaging service on 8171 in place of the
bridge. The running ITB (project `itb`), the bridge's container on 8161 and the simulators were only read.

## Context

See proposal.md for the motivation and the interface. What shapes the approach:

- The bridge has one outgoing HTTP client, `Http` (POST only, HTTP/1.1, `bridge.loopback-host` applied), and one
  asynchronous sender to ITB, `Notifier` (a delayed `notifyForMessage`, two threads, sent before a regular stop).
  **[verified]** `Http.java`, `Notifier.java`.
- A session is `Session(id, replyTo, itbSession)`: the reply address and ITB's own test session id are kept from
  `initiate`. **[verified]** `MessagingResource.initiate`, `SessionStore.Session`; ITB 1.30.0 sends
  `Gitb-Test-Session-Identifier` on `initiate` and on every later call, next to `Gitb-Reply-To`,
  `Gitb-Test-Case-Identifier` and, on `send` and `receive`, `Gitb-Test-Step-Identifier` (the probe's request log;
  also the running bridge's log lines `initiate -> session …, ITB session …`).
- `BearerTokenFilter` protects `/interactions` and the seven messaging operations by name and lets every other
  path through. **[verified]** `BearerTokenFilter.filter`.
- A setup today is one `POST {simulator}/simulation/v1/simulations?callback=…`; the bridge makes no other call to
  a simulator before it. **[verified]** `SendHandler.send`, `SimulationClient`.
- Sequences: `GET /simulation/v1/sequences` answers a JSON array of `SimulationSequenceDTO`; a sequence has `id`,
  `simulatedRoles[].name` and `supportedParameters[]` with `name`, `type`, `required`, and `defaultValue` only when
  it is not empty (`@JsonInclude(NON_EMPTY)`). **[verified]** `SimulationAPI.java`, `SupportedParameterDTO.java` in
  `net.ihe.gazelle:simulation-jaxrs-api`; live on (B) at 8102 (nine sequences, 38 780 bytes, 8 ms on loopback,
  first simulated role `ch-iua-authorization-server`) and on mCSD at 8648 (eleven sequences, 18 836 bytes, 6 ms).
  Neither declares `progress_url` today. Hello Gazelle (8081) was not running on 2026-12-01 and was not read; that
  it does not declare the parameter is **[estimate]**, from its two parameters in the test suite, and task 5.1
  checks it.

## Goals / Non-Goals

**Goals:**

- A simulator's request to the progress endpoint is answered from memory, in constant time, whatever ITB does.
- A sequence that does not declare the parameter gets the setup of today, byte for byte, and a simulator that
  fails the lookup gets it too.
- No change to `SessionStore`, the session files, `ReportMapper`, `Notifier` or the module definition, so that
  the risk of this change to the verdict path is nil by construction, not by testing alone.

**Non-Goals:**

- Guaranteed delivery. An event is information: it may be lost at any failure, and it is never retried.
- Grouping or filtering events, or mapping them to steps of the test case.
- A cache of sequences (D2), persistence of progress state (D8).

## Decisions

### D1. Opt-in: a lookup before the setup, in `SendHandler`

Before a setup `send` (never before a resume), the bridge reads `GET {simulator}/simulation/v1/sequences` through
`Http`, finds the sequence whose `id` equals the input `sequenceId`, and offers progress when its
`supportedParameters` has an entry with `name` = `progress_url` and `type` = `TEXT`. From the same answer it keeps
the label (D6). The parameter is appended to the simulation parameters after the inputs; an input of that name is
removed first, so that the simulator gets one value and it is the bridge's.

`Http` gains `get(url, timeout)` with the same loopback redirect and the same HTTP/1.1 client; nothing else calls
out.

The lookup can only *add* the parameter. Every failure (I/O error, timeout, status not 200, not an array, sequence
not found, parameter of another type) ends in "no progress", is logged in one line, and is never reported to ITB:
the setup that follows decides what ITB sees. A simulator that is down therefore produces the TAR of today
("simulator unreachable"), after one failed connect more. **[estimate]** a refused connection on loopback costs
milliseconds; a host that drops packets costs the connect timeout of `Http` (5 s) or the lookup timeout (3 s),
whichever is shorter, before the setup itself fails the same way.

Why not send `progress_url` always: the interface forbids it, and a simulator built on
`net.ihe.gazelle:simulation` hands every parameter to its sequence handler, which may refuse one it does not know.
**[estimate]** the library itself has no check of unknown parameters (no such code under
`simulation/src/main` or `simulation-api/src/main`); what a handler does is the simulator's own.

Alternatives: a new input of the `send` step (`progress` = `true`) set by the test case — it changes the module
definition for both adapters and moves the simulator's capability into every test case; a per-simulator setting in
the bridge — configuration that goes stale when a simulator is redeployed.

### D2. No cache

The lookup is made at every setup. **[verified]** cost on loopback: 8 ms and 38 KB for (B), 6 ms and 19 KB for
mCSD. A cache keyed by simulator and `GET /sequences/checksum` would save the larger download and still cost one
request per setup; a cache without the checksum would be wrong exactly when it matters here, because (B) gets the
parameter by a redeploy while the bridge's container keeps running. Whether the checksum changes when only a
supported parameter is added is **[estimate]** (it is described as a hash of the sequences); task 5.4 records (B)'s
checksum before (`0x6F17EA37`, **[verified]** 2026-12-01) and after ch-iua's change, so that the cache can be added
later on a fact. Until then: simplest and always right.

Consequence for the tests: the stub simulator now receives a `GET` before each setup. The stub records lookups
apart from the other requests, so that the 27 existing uses of `onlyRequest()` and `requests()` keep their meaning
("what the simulator was asked to do") and no existing assertion is weakened.

### D3. The endpoint: `ProgressResource`

`POST /simulation/v1/progress?session=<id>`, `@Consumes(WILDCARD)`, body read as bytes, like the report callback.
In this order:

1. `bridge.progress.enabled` is `false`, or the session is unknown (`SessionStore.find`) → `404`.
2. body longer than 8192 bytes → `413`.
3. not a JSON object, `level` not `INFO`/`WARNING`/`ERROR`, `message` missing, not a string or blank → `400`.
4. otherwise hand the event to the forwarder (D4) and answer `204`.

The session is checked first so that an unknown session learns nothing about limits. `404` for a session that was
never offered progress is *not* made a case of its own: any session the bridge knows takes events. That is the
interface's wording ("204 for a known session"), it needs no state in the session store, and it keeps the endpoint
working after a restart (D8). The only party that has the session id is the simulator the bridge gave the callback
URL to.

The 8192 bytes are **[estimate]**: a 500-character message is at most 2000 bytes in UTF-8, the optional fields are
short, and JSON escaping can double it. Quarkus' own limit on a request body (10 MB by default, from its
documentation, not run) is the outer bound on what is read before the check.

`DEBUG`, which ITB's `LogLevel` has, is refused: the interface has three levels, and the probe showed that ITB
does not show `DEBUG` entries at its default log level, so accepting them would look like loss. **[verified]** the
probe: of events posted alternately at the four levels, the `DEBUG` ones were answered `204` and were in neither
the REST status nor the log dialog at level *Info*.

Optional fields are for formatting only, so a wrong one never costs the event: a non-string `step` or
`requirement` and a `result` outside the five values are dropped from the line.

### D4. Forwarding: one FIFO per session, drained by one task at a time

`ProgressForwarder` (application scoped) keeps per session: the label, the number of events accepted, and a queue.
`accept(session, event)` appends under the session's lock and, if no drain is running for that session, submits
one to an executor; the drain posts the queue's head with `Http.post(replyTo + "/log", …, forward-timeout)`, then
the next, and ends when the queue is empty. So:

- the simulator's request does one append and returns: it never waits for ITB;
- one session's posts are sequential, in the order of the appends, which is the order of the `204`s;
- sessions do not wait for each other: the executor is a virtual thread per drain (JDK 25), so a session whose
  ITB does not answer holds a parked thread, not a pool slot.

A post that throws or is answered outside 2xx is logged at `WARN` with session, sequence number, level and status
or cause, without the message, and the drain goes on. The message is logged at `DEBUG` only (category
`ch.ahdis.gazelle.itbbridge.progress`): simulators are told to put no secret in a message, and the bridge does not
rely on it. Each forwarded event is logged at `INFO` as `progress <session> #<n> <level> -> HTTP <status>`, which
is what the acceptance record counts.

The forward timeout is 5 s, not the 30 s of `bridge.simulator.request-timeout`: with sequential posts a dead ITB
would otherwise hold a session's queue for 30 s per event. **[verified]** ITB answered every `/log` of the probe
in under 20 ms.

On `finalize`, `MessagingResource` tells the forwarder to end the session: its queue is cleared and its state
removed. An event already being posted completes or fails on its own. **[verified]** ITB answers `403` to a `/log`
for a session that has ended (the probe, three seconds after `finalize`), so posting the rest would only produce
failures.

At a stop of the bridge queued events are dropped: unlike a scheduled `notifyForMessage` (add-container, D6) they
are not owed to anyone.

Alternative: reuse `Notifier`'s scheduled executor. Rejected: its two threads are shared by all sessions, it has no
per-session order, and a slow `/log` would then delay a `notifyForMessage`, which is the one thing this change
must not touch.

### D5. Which session id ITB's `/log` takes: the bridge's own

**[verified]** by the probe, ITB 1.30.0, `POST http://localhost:8180/itbsrv/api/gitb/log`:

| `sessionId` in the `LogRequest` | answer | in the session log |
|---|---|---|
| the messaging session id the service returned at `initiate` | `204` | yes |
| ITB's test session id (`Gitb-Test-Session-Identifier`) | `204` | yes |
| an id ITB does not know | `204` | no (dropped silently) |
| none | `204` | no |
| ITB's test session id, after the session ended | `403` | no |
| a `level` outside `LogLevel` (`NOTICE`) | `400` | no |
| a message of 5000 characters | `204` | yes, in full |
| a message with a line feed | `204` | yes, as two lines, the second without time and level |

Both ids work. The bridge sends **its own session id**: it issued it and always has it, it is the id
`NotifyForMessageRequest` carries on the same callback, and it does not depend on a header ITB might not send to a
service called another way. ITB's test session id stays what it is today, a filter for `/interactions`.

Two consequences of the table: ITB gives no error for a wrong id, so "forwarded with 204" does not prove that an
entry is visible, and the acceptance run therefore reads the session log back (tasks 5.5, 5.6); and ITB keeps a
line feed, so the bridge must flatten it (D6), or a simulator could write lines that look like ITB's own.

**Whether "View log" updates live: [verified] yes on the test execution page, no on the session dashboard.** With
40 events at two-second intervals, the log dialog opened from the execution page of the running test (the page a
vendor starts a test on; reached in the probe as the administrator, through the organisation's conformance
statement) and left untouched showed the entries one by one, 2 after 5 s up to 29 after 79 s. The dialog opened
from the administrator's *Session dashboard* for the same kind of session stayed at the 3 entries it had when it
was opened, for 60 s. ITB's REST API (`/tests/status` with `withLogs`) showed each entry within two seconds of its
post. The order in the log was the order of the posts in every view.

### D6. The line

`[<label>] ` + the parts present, joined by ` - `: `step`; `requirement` and `result` with a space between;
`message`. ` - ` is the separator the bridge already uses in a TAR item (`<transaction> - <result> - <note>`,
capability `simulation-messaging`, "Items of the report"), so a progress line and the report item that follows it
read alike.

`<label>` is the `name` of the sequence's first simulated role, from the lookup of D1: `ch-iua-authorization-server`
for all nine sequences of (B) **[verified]** live. The Simulation Service API has no name for a simulator as a
whole, the name in `services.json` (`CH_IUA_Authorization_Server_Simulator`) is the registry's and unknown to the
bridge, and the sequence id is in ITB's step description already. Without a role, and after a restart (D8), the
label is `simulator`.

Every part is flattened: a run of control characters (line breaks, tabs) becomes one space, the part is trimmed.
`message` is cut to 500 characters, `step` and `requirement` to 100. A message that is longer than the interface
allows is cut rather than refused because the sender ignores the answer: a `400` would lose the event and tell
nobody.

Alternative for the label: a module input `simulatorName` on the `send`. Rejected for now: a ninth input changes
`getModuleDefinition`, the contract test and the comparison with the Python adapter, for a cosmetic gain. If the
driver prefers the registry's name, this is the place to change.

### D7. The cap

`bridge.progress.max-events`, 500 by default, counted per session over accepted events. Event number cap+1 puts one
entry in the queue, `[<label>] further progress events are not shown (limit <n>)` at `WARNING`, and is dropped
with all later ones; all are answered `204`. The queue is therefore bounded by cap+1 entries per session.
**[estimate]** 500 is roomy: (B)'s recorded report of *HCP Token Request* has one transaction report with one
validation report, the client makes three requests, and a simulator that sends one event per graded requirement of
that sequence stays in the tens.

### D8. No persistence

Progress state lives in `ProgressForwarder` only. `SessionStore` and the session file (version 1) are not changed,
so a bridge of this change and the one before it can read each other's files, and the store's write path gains no
write per event. After a restart a loaded session has no progress state; the first event creates it with the label
`simulator` and a count of zero. That is a visible limit (the label changes mid-log) and is stated as a
requirement, not hidden.

### D9. Open like the callback

`BearerTokenFilter` is not changed: `/simulation/v1/progress` is in neither of its two lists, so it is answered
without a token, as `/simulation/v1/report` is. **[verified]** by reading the filter; a test pins it.

Why the same way: the caller is the same simulator, it has no credential and no way to get one (the Simulation
Service API carries none), and the URL holds the session id, a random UUID (`UUID.randomUUID()`, 122 random bits)
that the bridge gives to that simulator only, in the setup. Why it is no weaker than what is open already: whoever
has a session id can post a *report* to the callback today and decide the result of the test; with the same id the
progress endpoint lets them add log lines that are marked with a label, limited in length and number, and never
change a result. The messaging token, when set, still protects everything that creates a session.

### D10. Settings

| Property | Default | |
|---|---|---|
| `bridge.progress.enabled` | `true` | `false`: no lookup, no parameter, `404` on the endpoint. The way back if a simulator misbehaves on the lookup |
| `bridge.progress.max-events` | `500` | D7 |
| `bridge.progress.lookup-timeout` | `3s` | D1 |
| `bridge.progress.forward-timeout` | `5s` | D4 |

No secret among them; the container image and the compose file need no change (the environment form
`BRIDGE_PROGRESS_ENABLED` works as for every property).

### D11. Tests without ITB

- `StubSimulator`: `sequences(json)` programs the answer to `GET /simulation/v1/sequences` (default: `200` with
  `[]`, so every existing test runs with "no progress"), `lookups()` lists the `GET`s apart from `requests()`,
  and a helper posts an event to a `progress_url` it was given, as (B) will.
- `StubItb`: answers per path can be programmed (status, delay), so that `/log` can fail or be slow while
  `/notifyForMessage` works.
- New test classes, by requirement of `specs/progress-events/spec.md`: opt-in on and off including the
  byte-for-byte comparison (the same `send` with `bridge.progress.enabled` true and false, bodies compared as
  strings), the lookup failures, the endpoint's four answers, the line format, order (fifty numbered events), the
  cap, forwarding failures and a slow ITB, "events never change the result" (the TAR with and without events,
  equal but for its date), the open endpoint with both tokens set, the loopback host for the lookup and `/log`,
  and the event after a restart of a store on disk.

### D12. Acceptance

The bridge under test runs as a jar on `127.0.0.1:8162` (`-Dquarkus.http.port=8162`; the public URL follows the
port), started and stopped by its PID. The container on 8161 is ITB's adapter and is not stopped, rebuilt or
restarted by this change; ITB's parameter `GazelleSimAdapter` is moved with `itb/use-adapter.sh` (which
`run-net.sh` calls) and is back at `http://host.docker.internal:8161` at the end.

Two stages, because (B) changes in another repository:

1. Before ch-iua's change: `run-net.sh progress http://127.0.0.1:8162`, summary identical to `net-bridge.txt` and
   `net-python.txt`. This shows the lookup alone disturbs nothing.
2. After the driver says that ch-iua's change is applied and (B) restarted: the net again through the jar and
   through Python (still identical, D13), `EXPECT_PROGRESS=1 run-iua-person.sh`, and the walkthrough with
   `ITB_UI_PROGRESS=1`, which needs `ITB_VENDOR_PASSWORD` and may be the driver's to run.

The walkthrough check opens "View log" on the execution page (the view D5 found to be live), starts the client
without blocking the page, samples the dialog's text every two seconds, and passes when the count of
`[ch-iua-authorization-server]` lines grew between two samples taken before the session ended, and the first line
of each step named in `ITB_UI_PROGRESS_STEPS` (comma separated, (B)'s step names in the client's order: they are
the other worker's to define, the driver passes them on) comes in that order.

On this machine neither Hello Gazelle (8081) nor the Python adapter (8160) is running at the moment
(**[verified]** 2026-12-01: nothing listens on either port). Both are needed for the net and are started by
whoever has them (task 5.1 asks before anything else).

### D13. Differences from the Python adapter

The Python reference adapter is not changed. Deliberate differences after this change:

1. The bridge makes a sequence lookup before each setup; Python makes none.
2. The bridge adds `progress_url` for a sequence that declares it; Python never does, so such a simulator behaves
   towards Python as it did before it knew the parameter.
3. The bridge serves `/simulation/v1/progress` and calls ITB's `/log`; Python has neither.

None of them is in a summary of `run-net.sh`: the summary filter keeps section titles, result lines, step lines
and report item lines, and drops the session log (`      log:` lines) **[verified]** in `itb/run-net.sh`. So the
comparison still means what it meant: same results, same steps, same report items. It now also checks the
interface's own promise, that a simulator given `progress_url` reports the same as one that was not.

One thing in the net reads the session log: with `SKIP=1`, `run-iua-person.sh` takes the issuer from the first log
line that matches `(issuer …;`. **[verified]** in the script. That line is the instruction, logged before the
resume; progress lines come after it, and the script takes the first match.

## Risks / Trade-offs

- [A simulator answers the lookup slowly or hangs] → the lookup timeout (3 s) bounds the delay of a setup;
  `bridge.progress.enabled=false` removes the lookup.
- [A simulator sends events concurrently and expects their order kept] → the bridge keeps the order in which it
  accepted them, which for concurrent requests is not the order of sending. The interface says the simulator
  sends asynchronously; a simulator that wants order sends from one queue. To be told to the ch-iua worker.
- [ITB's `/log` answers `204` for an entry it drops] → the acceptance run reads the log back; the bridge cannot
  tell and does not claim to.
- [Events interleave with ITB's own log entries of other steps] → they are labelled, and that is the point of a
  live log.
- [The label changes to `simulator` after a restart] → stated in the spec; persistence can be added behind
  `SessionStore` later if it matters.
- [The extra `GET` shows up in simulators' access logs and in the tests of other clients of the stub] → one line
  per setup; documented in `itb/README.md`.
- [The session dashboard's log does not refresh] → ITB's behaviour, documented for the administrator: reopen the
  dialog or use the execution page.

## Migration Plan

Additive. The new bridge with `bridge.progress.enabled=true` behaves as the old one towards every simulator that
does not declare the parameter, apart from the lookup. Rollback: set `BRIDGE_PROGRESS_ENABLED=false`, or run the
previous image; session files are the same format. ITB's container on 8161 is updated by the driver after
acceptance, not by this change.

## Open Questions

- (B)'s step names for `ITB_UI_PROGRESS_STEPS`: known when ch-iua's change is applied. It changes a default value
  of the walkthrough check, not the approach.
- Whether the sequence checksum covers supported parameters (D2): recorded in task 5.4, decides only a later
  optimisation.
