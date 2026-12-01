# Tasks: add-progress-events

Build and test with JDK 25 and system `mvn`:
`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`. Decisions D1–D13 are in
design.md; requirement names are those of the spec files under `specs/`.

Standing rules for every task: never commit a key, token or password, and never write `ITB_VENDOR_PASSWORD` or a
token to a file in the repository or to `itb/out/`; do not edit ch-iua-simulator; do not stop, rebuild or restart
the container `gazelle-itb-bridge-adapter-bridge-1` on 8161 (ITB's adapter), ITB (compose project `itb`), a
simulator or the realm; the bridge under test is a jar on `127.0.0.1:8162`, stopped by its PID and not by a
pattern; ITB's parameter `GazelleSimAdapter` is changed with `itb/use-adapter.sh` only and is
`http://host.docker.internal:8161` again at the end; commit on `main`, do not push, run `itb/check-public.sh`
before every commit.

## 1. Stubs and the outgoing GET

- [x] 1.1 `Http.get(url, timeout)`: HTTP/1.1, `Accept: application/json`, the loopback redirect of `post`. Extend
  `LoopbackHostTest` for a `GET`; verify with `mvn -Dtest=LoopbackHostTest test`.
- [x] 1.2 `StubSimulator`: `sequences(String json)` and `sequencesAnswer(status, body, delay)` program
  `GET /simulation/v1/sequences` (default `200` and `[]`); `lookups()` lists those requests and `requests()` no
  longer contains them; a static helper posts an event to a given `progress_url` and returns the status. Verify:
  the whole existing suite passes unchanged (219 tests) once 2.x calls the lookup.
- [x] 1.3 `StubItb`: `answer(pathSuffix, status, delay)` programs the answer of one operation (default `204`
  everywhere), and `calls(pathSuffix)` filters the recorded calls. Verify with a test of the stub's own: `/log`
  answered `403` while `/notifyForMessage` is answered `204`.

## 2. Opt-in at setup

- [x] 2.1 The four settings of D10 in `application.properties`, each with a comment, none with a secret. Verify:
  the application starts in tests with the defaults.
- [x] 2.2 The lookup (D1): read the sequences through `Http.get` with the lookup timeout, find the sequence by
  `id`, decide on `progress_url` of type `TEXT`, take the label from the first simulated role. Every failure is
  "no progress" and one log line. Unit test over recorded answers: (B)'s shape with and without the parameter,
  another type, no such sequence, `[]`, an object instead of an array, not JSON.
- [x] 2.3 `SendHandler`: before a setup (not a resume, not a refused send), when progress is enabled, ask the
  lookup; with progress, drop an input named `progress_url` and append the bridge's parameter last; register the
  label for the session with the forwarder. Test class `ProgressOptInTest` for the requirements "Progress is
  offered only to a sequence that declares it", "The progress parameter" and "Progress can be switched off".
- [x] 2.4 Test "A setup without progress is the setup of before": the same `send` once with progress enabled and
  a sequence list without the parameter, once with `bridge.progress.enabled=false` (a test profile); the two
  request bodies are equal as strings and the two URLs equal but for the session id. Also the scenario "An input
  of that name for a sequence that does not declare it".
- [x] 2.5 Tests for "A lookup that fails switches progress off and nothing else": `500`, a lookup that does not
  answer (the setup arrives within the lookup timeout plus a second, without the parameter), nothing listening
  (the TAR equals the one of `SendFailureTest`'s unreachable case).

## 3. The endpoint and the forwarder

- [x] 3.1 `ProgressForwarder` (D4, D7, D8): per session a label, a count and a queue; `accept` appends and starts
  a drain on a virtual thread if none runs; the drain posts `/log` through `Http.post` with the forward timeout,
  logs `progress <session> #<n> <level> -> HTTP <status>` at `INFO`, a failure at `WARN` without the message, the
  message at `DEBUG` only; `end(session)` clears and removes; the cap adds one `WARNING` notice. Unit test with a
  fake poster for order and the cap.
- [x] 3.2 The line (D6): label, parts joined by ` - `, control characters to one space, the three length cuts.
  Unit test with the four scenarios of "The line in ITB's log" and the long message of "The size limit".
- [x] 3.3 `ProgressResource` (D3): the four answers in the order of D3; `MessagingResource.finalize` calls
  `end`. Test class `ProgressEndpointTest`: "The progress endpoint", "Events for an unknown or ended session are
  dropped", "A body that is not an event", "The size limit", "Progress can be switched off" (`404`).
- [x] 3.4 Test class `ProgressForwardingTest` against `StubItb`: "An event becomes one entry of ITB's session log"
  (the `LogRequest` has the bridge's session id; no reply address, nothing sent), "Events reach ITB in order"
  (fifty numbered events; a second session is served while the first one's `/log` hangs), "A forward that fails
  is dropped" (`403` on the second of three; nothing listening, then a report is still answered `200`), "ITB is
  slow" (three events answered within a second each while `/log` takes five), "A cap on the events of a session".
- [x] 3.5 Test "Events never change the result": the TAR delivered for a report after five events (two `WARNING`,
  one `ERROR`) equals, but for its date, the TAR of the same report in a session without events; an event alone
  produces no `notifyForMessage`.
- [x] 3.6 Test "Progress state does not survive a restart" on a store on disk (as `StoreOnDiskTest` restarts):
  an event after the restart is answered `204`, forwarded as `[simulator] m`, and the session's file is byte for
  byte the one of before the event.

## 4. Authentication, loopback, documentation

- [x] 4.1 `AuthenticationTest` (both tokens set): the two new scenarios of "What stays open". `BearerTokenFilter`
  itself is not changed; its comment names the progress endpoint.
- [x] 4.2 `LoopbackHostTest`: the scenarios "The sequence lookup", "A progress event to ITB's log" and "The
  progress URL is passed on as it is".
- [x] 4.3 `README.md` and `itb/README.md`: what progress events are, the parameter a simulator declares, the
  endpoint and its answers, the settings, the extra `GET` per setup, the one deliberate difference from the Python
  reference adapter (D13), and that ITB's session dashboard does not refresh an open log while the execution page
  does. Verify: `itb/check-public.sh` exits 0 and every command in the new text runs as written.
- [x] 4.4 Full build: `mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install` is green;
  record the number of tests next to the 219 of before. Commit.

## 5. Acceptance

**Driver steps, not ticked by the apply (decided at the review of the proposal, 2026-12-01):** 5.4 to 5.6 need
ch-iua's (B) rebuilt with its own change and restarted, 5.7 needs `ITB_VENDOR_PASSWORD`, and 5.8 closes them. What
the apply did of them without (B)'s change is in `acceptance.md`, section `add-progress-events`, with the commands
for the rest: the script part of 5.5 (`EXPECT_PROGRESS=1`, run against today's (B) and with events posted by hand),
the script of 5.7 (written, **not run**), and the clean-up and the record of 5.8 for stage 1.

- [x] 5.1 Preconditions, before anything is started: `GET /simulation/v1/sequences/checksum` answers on Hello
  Gazelle (8081), (B) (8102) and mCSD (8648), and the Python adapter answers on 8160. On 2026-12-01 nothing
  listened on 8081 and 8160: ask the driver to start them, or record that the corresponding runs were left out.
  Record that Hello Gazelle's sequences declare no `progress_url`. Start the jar of this change on 8162, note
  its PID.
- [x] 5.2 Stage 1, before ch-iua's change: `itb/run-net.sh progress http://127.0.0.1:8162`. Expected: every
  script exits 0 and `diff itb/out/net-progress.txt itb/out/net-bridge.txt` prints nothing (baseline of
  2026-11-28, 98 lines). The jar's log shows one lookup per setup and no `progress_url` sent. Record in
  `acceptance.md`.
- [x] 5.3 `itb/run-net.sh python` (if the Python adapter runs): identical to the baseline `net-python.txt` and to
  `net-progress.txt`. Then `itb/use-adapter.sh bridge`; verify ITB's parameter reads
  `http://host.docker.internal:8161`.
- [ ] 5.4 (driver) **Wait for the driver: ch-iua's change is applied and (B) restarted.** Then record (B)'s sequence
  checksum next to `0x6F17EA37` and which of its sequences declare `progress_url`.
- [ ] 5.5 (driver) `run-iua-person.sh`: with `EXPECT_PROGRESS=1`, count the session log entries that carry a simulator
  label, print the count, exit non-zero at zero; without it, unchanged. Then, ITB pointed at the jar,
  `EXPECT_PROGRESS=1 itb/run-iua-person.sh` against the real (B). Expected: SUCCESS, at least one
  `[ch-iua-authorization-server]` entry, the entries in the order of the jar's `progress … #<n>` lines, and the
  same number of both. Record the entries in `acceptance.md`.
- [ ] 5.6 (driver) Stage 2 of the net: `itb/run-net.sh progress2 http://127.0.0.1:8162` and `itb/run-net.sh python`.
  Expected: both summaries identical to each other and to the baseline, although (B) now sends events through
  the bridge. A differing line is a finding for the driver (the interface forbids that events change a report),
  not something to filter away.
- [ ] 5.7 (driver) `itb/ui/iua-person.mjs` with `ITB_UI_PROGRESS=1` and `ITB_UI_PROGRESS_STEPS` (D12): "View log" open on
  the execution page while the client runs, the two checks, a screenshot of the open log in `itb/out/ui/`.
  Without the variable the script is the one of before. Run it if `ITB_VENDOR_PASSWORD` is in the environment;
  otherwise leave this task unticked for the driver and write the command into `acceptance.md`.
- [ ] 5.8 (driver) Clean up and record: stop the jar by its PID, `itb/use-adapter.sh bridge`, verify the parameter and
  that the container on 8161, ITB and the simulators are running as before. `acceptance.md` gets the section
  `add-progress-events` with what ran, the results next to the baselines, and the docs outside this repository
  that the driver has to change (the list in proposal.md). `itb/check-public.sh`, commit.

## Workflow follow-up

- The driver updates ITB's adapter (the container on 8161) to the new image after acceptance.
- The driver changes the docs outside this repository listed in proposal.md.
- Archive the change after the driver's review; `progress-events` becomes a main spec.
