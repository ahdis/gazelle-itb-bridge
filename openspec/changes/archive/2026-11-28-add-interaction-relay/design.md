# Design: add-interaction-relay

Claims are marked **verified** (read in code or a log, or run, with where) or **estimate** / **inference** /
**not verified**. "Phase 1 Dn" is a decision of
[the phase 1 design](../archive/2026-11-28-add-simulation-messaging/design.md). The Python adapter is
`../maestro-tutorial/itb/gazelle-sim-adapter.py` at maestro-tutorial `ed0c25d`; its log is
`../maestro-tutorial/itb/gazelle-sim-adapter.log` (the process running on 8160 since 2026-11-28 10:08:36).

## Context

See proposal.md for the motivation. What exists:

- Phase 1's `receive` already recognises a delegated step (an input `interaction` among the flattened inputs),
  answers `204`, logs it and drops it (**verified**: `MessagingResource.receive`; phase 1 D6).
- Phase 1's session store holds, per bridge session, the reply-to address, the waiting `callId`s and the buffered
  reports, under one lock per session; `finalize` removes the whole entry (**verified**: `InMemorySessionStore`).
- Phase 1's `Notifier.notify(replyTo, sessionId, callId, TAR)` and `Tars` are independent of what the TAR is about
  (**verified**: `Notifier`, `Tars`).

What ITB does, as the Python adapter's log and ITB's session log show for the baseline runs of 2026-11-28
(**verified** by reading both; ITB 1.30.0):

- A delegated `interact` inside an open transaction arrives as a `receive` in **the transaction's bridge session**
  (the one `initiate` returned at `btxn`), with a new `callId`: log lines `initiate -> session a2e65c37…` and
  `receive (interaction) sessionId=a2e65c37… callId=72690348…`.
- That `receive` carries `Gitb-Reply-To`, with the same value as the `initiate`
  (`http://localhost:8080/itbsrv/api/gitb` in both lines).
- ITB answers the completion's `notifyForMessage` with `204` (`… result=SUCCESS -> HTTP 204`), and the session goes
  on.
- On the step's `timeout` ITB calls nothing on the handler. In the timeout run the adapter logged the pending
  interaction at 10:08:46 and, as the next line, `finalize` at 10:08:51. ITB's log of that session
  (`44af51a6-cf83-4051-83a7-e9c9ee89146f`, read today over `POST /api/rest/tests/status`) ends with *The
  acknowledgement timed out after 5000 ms; (B) is not resumed.* and result FAILURE, start 09:08:46, end 09:08:52
  UTC.

**Not verified**: what ITB does with a delegated `interact` that is outside any transaction (whether it calls
`initiate` first). The contract test case has it inside one.

## Goals / Non-Goals

**Goals**

- `iuaHcpTokenPerson` and `run-iua-person.sh` work through the bridge unchanged, with the results of the Python
  adapter.
- One store, one notify path: the pending interactions live where the session lives and die with it.
- Every operation on a pending interaction is atomic, so that a double completion and a completion racing the end
  of the session have exactly one outcome.

**Non-Goals**

- A bridge-side timeout or expiry of pending interactions; persistence across a restart (phase 4).
- Authentication or authorization of `/interactions` (phase 4).
- Using the header `Gitb-Test-Session-Identifier` (kept by phase 1 as the session's `itbSession`) for the listing.
  The test case passes the ITB session as the input `itbSession`, and the listing shows and filters by that input,
  as the Python adapter does. Whether ITB sends that header on the calls of this net is **not verified**.
- Telling the caller of `POST /interactions/{id}` whether ITB accepted the notification.

## Decisions

### D1. Module definition: no change

Compared `ModuleDefinition` with the Python adapter's `MODULE` (**verified** by reading both): the same id
`GazelleSimulationAdapter`; the same eight inputs in the same order (`simulator`, `operation`, `sequenceId`,
`simulationId`, `timeoutSeconds`, `interaction`, `itbSession`, `instruction`), all `use` `O`, `kind` `SIMPLE`,
type `string` except `timeoutSeconds` (`number`); the same seven outputs, all `string`, `completed` among them.
The differences are those phase 1 D10.10 names (version, description texts). `ModuleAndTransactionsTest` already
asserts the names. Nothing to do.

The test case needs `completed` twice (**verified** in `../maestro-tutorial/itb/README.md`, *The timeout*, and in
the test case): as a declared output, and as a `request name="completed"` of the step, because ITB keeps a handler
output only if a `request` of the step has its name. The second is the test suite's part.

### D2. A pending interaction is part of its session

`SessionStore` gains the pending interactions: per session entry a list, next to the waiting `callId`s and the
buffered reports, guarded by the same per-session lock. New operations, each atomic:

| Operation | Result |
|---|---|
| `addInteraction(sessionId, callId, replyTo, inputs)` | the new interaction, or nothing when the session is unknown |
| `interactions(itbSession or null)` | a snapshot of the pending ones over all sessions, in order of arrival |
| `takeInteraction(id)` | removes and returns it, or nothing |
| `remove(sessionId)` (phase 1) | unchanged: dropping the entry drops its interactions |

A pending interaction: `id` (random UUID), bridge `sessionId`, `callId`, `replyTo`, `since` (an `Instant`), and the
inputs as an ordered name → value map. `interaction`, `itbSession` and `instruction` are read from that map; they
are not separate fields.

Lookup by id walks the sessions; there are as many as ITB sessions running at once (**estimate**: a handful), so
no second index, which would be a second thing to keep consistent with `remove`.

Alternative considered: a second map for interactions, as the Python adapter's `INTERACTIONS` dict. Rejected:
`finalize` would have to clean two structures, and the race in D7 would need a lock over both.

**The two kinds of `receive` in one session.** The waiting-`callId` queue and the interaction list are separate
members of the entry. A plain `receive` goes into the queue and is paired with a report (phase 1 D4, unchanged); a
delegated one goes into the list and is never paired. In `iuaHcpTokenPerson` they are not open at the same time
(the interaction is completed before the resume and the `receive`), but nothing prevents it, and the spec's
requirement *An interaction next to a simulation wait* covers both orders. (**verified** for the sequence of the
test case: its step order; the independence is by construction and gets tests.)

**An unknown session.** A delegated `receive` for a session the bridge does not know is answered `204`, logged at
WARN and not held, as phase 1 does with a plain one. Difference from Python, see D8.1.

### D3. The receive side

`MessagingResource.receive` keeps its classification (flattened inputs contain `interaction`). The delegated branch
now calls `addInteraction` with the `callId`, the reply-to and the inputs: name → value of every flattened input,
in order, a missing value as the empty string (as phase 1 D10.8 does for parameters). The reply-to is the
`Gitb-Reply-To` of this `receive`, else the session's (phase 1 D6; **verified** that ITB sends the same value on
both, see Context). The method returns, Quarkus answers `204`.

The log line has the interaction's id, its name, the bridge session and the ITB session. The instruction text is
not logged at INFO (it is long; for (B) it names a test user but no secret, **verified** in ITB's session log of
the baseline run; other simulators' instructions are not known).

### D4. `GET /interactions`

A new resource class `InteractionsResource` at `/interactions`, apart from the GITB operations at the root path.

- `200`, `application/json`, an array in order of arrival; each element an object written in this order: `id`,
  `since`, then the inputs. This is the Python adapter's `dict(id=…, since=…, **inputs)` (**verified** there, and
  **verified** live today: `GET http://127.0.0.1:8160/interactions` answers `200`, `application/json`, `[]`).
  `run-iua-person.sh` reads `id`, `interaction` and `instruction` and parses the issuer out of the instruction with
  `\(issuer (\S+);` (**verified** in the script), so the instruction must pass through unchanged.
- `since` is `Instant.toString()` (UTC, `Z`); Python writes `datetime.now(timezone.utc).isoformat()` (`+00:00`).
  Both ISO 8601; nothing in the net reads it (**verified**: the script does not).
- `?itbSession=<v>` keeps the elements whose input `itbSession` equals `<v>`. No parameter or an empty one lists
  all (Python's `parse_qs` drops a blank value, **verified** by reading; the same result).
- An input named `id` or `since` does not replace the bridge's two properties: it is left out of the listing (it
  is still held and plays no further role). In Python the duplicate keyword makes `dict(...)` raise `TypeError` and
  the `GET` gets no answer (**inference** from reading the line; not run). See D8.3.

### D5. `POST /interactions/{id}`

- **Any content type.** `run-iua-person.sh` sends `curl -sS -f -X POST … -d '{}'` (**verified** in the script), and
  `curl -d` sets `Content-Type: application/x-www-form-urlencoded`. A JAX-RS method with
  `@Consumes(application/json)` would answer `415`, and `-f` would fail the script. So the method consumes `*/*`,
  takes the body as a string and parses it with the application's `ObjectMapper` itself. This is the one detail of
  this change that the typed-model habit of phase 1 would get wrong.
- **The body.** Empty or only whitespace: `{}`. A JSON object: the answers. Anything else (not JSON, an array, a
  scalar): `400` with `{"error": "…"}`, the interaction stays pending. Python treats all of these as `{}` and
  completes the step (**verified** by reading `Handler.body` and the `/interactions/` branch). The bridge differs on
  purpose (D8.4): a completion cannot be repeated, so a body the caller got wrong must not use it up.
- **The order of checks**: parse the body first, then `takeInteraction(id)`. A `400` therefore never removes an
  interaction, and an unknown id with a bad body gets `400` (the body is wrong whatever the id).
- **Answers.** `200` with `{}`; `404` with `{"error": "no such pending interaction"}` for an id that is not
  pending. Both are the Python adapter's status and body (**verified** by reading). The script only needs a 2xx.
- **The TAR**, built with `Tars`: result `SUCCESS`; context = one string item per property of the posted object, in
  its order, then `completed` = `true`; one `INFO` item `completed through the bridge's /interactions
  (<interaction>)`. Values: a JSON string as it is, `null` as the empty string, a number or boolean as its JSON
  text, an object or array as compact JSON text. A posted `completed` is left out. Python differs in the last three
  (D8.5, D8.6).
- **The notification**: `Notifier.notify(replyTo, sessionId, callId, tar)` with the bridge session id and the
  `callId` of the held `receive`, as the Python adapter's `complete_interaction` (**verified** there; ITB answered
  `204`, see Context). The notifier's delay of 500 ms (phase 1 D5) applies; it is not needed here, since the
  `receive` returned long ago, but a second path without it is not worth the saving. The `POST` is answered before
  the notification leaves; a failed notification is logged and not retried (phase 1 D5), and the interaction is
  gone either way, as in Python.

"Removed once notified" in the brief is implemented as removed when the completion is accepted, before the
notification is sent: that is what makes a second `POST` a `404` (D7), and it is the Python adapter's order
(`INTERACTIONS.pop` first, **verified**).

### D6. `finalize` and the timeout

Nothing new in `finalize`: `sessions.remove` drops the entry and with it the interactions (D2). The Python adapter
deletes them from its second dict in the same handler (**verified** by reading).

The timeout run then works as with Python (**inference**, to be verified by the run): ITB completes the step
itself after `acknowledgeTimeout`, the handler output `completed` is missing, the test case's `if` logs and
`exit success="false"`, ITB sends `finalize`, the bridge drops the interaction, and (B) is never resumed. (B)'s
simulation stays set up until its own time limit; that is (B)'s business and the same with Python.

Between ITB's timeout and its `finalize` the interaction is still listed and a `POST` would complete it: the
bridge would notify ITB for a step ITB has already left. In the test case the gap is the time of an `if`, a `log`
and an `exit`. What ITB answers to such a late notification is **not verified**; the bridge logs the answer.

### D7. Concurrency

All three operations take the per-session lock, and the session map is a `ConcurrentHashMap`.

- **Double `POST`.** `takeInteraction` removes under the lock, so exactly one caller gets the interaction, `200`
  and the one notification; the other gets `404`.
- **`POST` racing `finalize`.** Either `finalize` removes the entry first: the `POST` does not find the id, `404`,
  nothing is sent. Or the `POST` takes the interaction first: `200`, and the notification reaches ITB about 500 ms
  later for a session ITB is finalizing. ITB's answer to that is **not verified** (the same case as the late
  completion in D6); it is logged, nothing else depends on it. A `POST` that found the entry just before `finalize`
  removed it from the map still takes the interaction under the entry's lock and counts as having come first.
- **`GET` during either.** The listing copies under each entry's lock; it shows an interaction or it does not,
  never a half-removed one.
- **`addInteraction` racing `finalize`.** As phase 1's `addReceive`: if the entry is already gone, nothing is held.
  If the entry was found just before its removal, the interaction is added to an entry no longer in the map: it is
  unreachable and garbage, which is the wanted result.

### D8. Deliberate differences from the Python adapter

1. **An interaction for an unknown session is not held.** Python holds it with the `receive`'s own reply-to. With
   the bridge it would belong to no session and no `finalize` would drop it. ITB always initiates before the
   `receive` of the net's test case (**verified**, Context).
2. **Paths.** `/interactions` and `/interactions/{id}` exactly; Python also accepts a trailing slash, and for the
   `POST` any path that starts with `/interactions/`, taking the last segment as id.
3. **Inputs named `id` or `since`** are left out of the listing; Python fails the `GET` (**inference**).
4. **A body that is not a JSON object** is refused with `400` and the interaction kept; Python completes the step
   with no answers.
5. **Values that are not strings.** `true` and `2` are passed as `true` and `2`, an object as JSON text; Python
   passes `str()` of the Python value (`True`, `{'a': 1}`). `null` is the empty string in both.
6. **A posted `completed`** is left out; Python sends two context items of that name, the posted one first. Which
   one ITB keeps is **not verified**.
7. **The `INFO` item** says *the bridge's*, not *the adapter's*; `since` ends in `Z`, not `+00:00`.
8. **An input without a value** is listed as the empty string; Python lists `null`.

None of these is reached by `iuaHcpTokenPerson` or `run-iua-person.sh` (**verified** by reading both: the session
is initiated, the paths are exact, the inputs are `interaction`, `itbSession`, `instruction`, the body is `{}`).

### D9. Security

`/interactions` has no authentication, as in the Python adapter, and neither have the GITB operations or the
simulator callback (phase 1). The bridge binds `127.0.0.1` by default (phase 1, requirement *Addresses*;
**verified** in `application.properties`). Whoever reaches the port can read every pending instruction and
complete any pending step, since `GET /interactions` hands out the ids. That is acceptable on loopback and not on
a network. Authentication, and with it a way to scope the listing to a caller, is phase 4 (hosting); until then a
`quarkus.http.host` other than loopback exposes this, and the README says so next to the two operations.

No secrets are created or stored by this change. An instruction may carry whatever the simulator puts in it; it is
kept in memory only and not logged (D3).

### D10. Tests

With phase 1's stubs (`Stubs.itb`, `Itb`), no ITB and no simulator needed:

- `Itb` gains helpers for the two operations; the existing `Itb.receive(session, callId, inputs…)` already sends a
  delegated `receive`.
- `InteractionRelayTest` (`@QuarkusTest`), one test or more per scenario of the spec: held and listed, with and
  without `itbSession`, without `instruction`, an extra input, a map input, an unknown session; completion with
  `{}` and with answers of each JSON kind; the reply-to of the `receive`; form content type, empty body, bad
  bodies; unknown id; double `POST` in sequence and from two threads at once; `finalize` drops, a `POST` after
  `finalize`, another session's interaction stays; both orders of *An interaction next to a simulation wait*.
- The completion's `notifyForMessage` body is checked against `rest/gitb_client.json` in `ContractTest`, like the
  report's.
- `DeliveryTest`'s phase 1 test of a delegated `receive` (the report is not delivered for the interaction's
  `callId`) stays and still holds.
- The store's atomicity (D7) gets a plain unit test on `InMemorySessionStore`: many threads take one id, one wins.

## Risks / Trade-offs

- [The script's `curl -d` content type is refused] → D5; a test sends exactly that header.
- [A pending interaction of a session ITB never finalizes stays until the bridge restarts] → in memory, a few
  hundred bytes plus the instruction; expiry and persistence are phase 4. Each of the eight sessions the Python
  adapter's log shows an `initiate` for also has a `finalize` (**verified**, counted today). The log also has four
  `finalize` lines at 10:17:56 for sessions initiated before the adapter's restart; that ITB finalizes a session
  that was stopped is an **inference** from those.
- [A late completion notifies ITB for a step it has left] → D6, D7; logged. If the acceptance runs show ITB
  objecting in a way that matters, the fix is to answer the `POST` only after the notification, which this design
  does not need otherwise.
- [No authentication] → D9; loopback by default, stated in the README, phase 4.
- [The `400` for a bad body surprises a caller used to the Python adapter] → named in D8 and in the README; the
  net's only caller sends `{}`.
- [The timeout run has no script, so its result depends on a hand-made call] → the call is written into
  `acceptance.md` word for word; a script comes with phase 3.

## Migration Plan

No migration: two new operations, nothing removed. ITB keeps using the Python adapter until the domain parameter
`GazelleSimAdapter` points at the bridge; the acceptance runs switch it for their duration and switch it back.
Rollback is the parameter.

## Open Questions

- What ITB answers to a `notifyForMessage` for a step it has timed out or a session it has finalized. Does not
  change the design; observed and recorded if a run happens to show it, not provoked on purpose.
- Whether ITB calls `initiate` for a delegated `interact` outside a transaction. Matters only for a future test
  case; if it does not, D8.1 has to be revisited then.
