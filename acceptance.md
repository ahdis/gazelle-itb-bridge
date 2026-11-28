# Acceptance runs

The bridge against a running ITB, next to the results of the Python adapter
(`../maestro-tutorial/itb/gazelle-sim-adapter.py`), which are the baseline. One section per change.

## add-simulation-messaging (phase 1), 2026-11-28

### What ran

| | |
|---|---|
| ITB | 1.30.0 (`isaitb/gitb-srv:1.30.0`, `gitb-ui`, `gitb-mysql`, `gitb-redis`), ports 9000 and 8080 |
| Bridge | this repository's working tree at the commit that adds this file, `127.0.0.1:8161`, started with `java -jar target/quarkus-app/quarkus-run.jar` and the report bodies logged at DEBUG |
| Scripts and test suite | `../maestro-tutorial` at `c5c7819` (`itb/run-gazelle-sim.sh`, `itb/run-mcsd.sh`, the suite `gazelleSim`) |
| Simulators | Hello Gazelle (RU) on 8081; ch-iua (B) on 8102 (`../ch-iua-simulator` at `22a1021`) with the ch-oidc realm on 8091; Gazelle mCSD on 8648 with the Directory stubs on 8649 and 8659 (`--no-traceparent`) |
| Python adapter | on 8160, running throughout, not restarted |

All of these were running before the runs and were left running. ITB chose the adapter by its domain parameter
`GazelleSimAdapter`: it was `http://host.docker.internal:8160`, was set to `http://host.docker.internal:8161` with
`POST /api/rest/configure/domain` (community key) for the runs at 11:00, and set back at 11:03. ITB's REST API has
no operation that reads a domain parameter, so the value was read, before and after each change, from the table
`gitb.domainparameters` in the `itb-mysql` container (a `SELECT`). `itb-srv` has neither `curl` nor `wget`; that
ITB reaches the bridge is shown by the sessions below. During the runs the Python adapter's log did not grow
(48 lines before and after); after the parameter was set back, one `helloGazelle` run went through the Python
adapter again (its log grew to 55 lines, the bridge's did not grow) and the bridge was stopped. Port 8161 is free.

### Results

Baseline: the Python adapter's results in `../gazelle-itb-bridge-plan.md` (2026-11-27/28). Times are local
(UTC+1). "Report" is the size of the SimulationReport the simulator posted.

`../maestro-tutorial/itb/run-gazelle-sim.sh`, 11:00:24:

| Test case | Python baseline | Bridge | ITB session | Steps and items with the bridge |
|---|---|---|---|---|
| `helloGazelle` | SUCCESS | SUCCESS | `06157701-ff29-40ad-a85c-2ca7f9c063d8` | 1 setup SUCCESS (HTTP 202, AdditionalInstructions); 2 instructions SUCCESS; 3 resume SUCCESS (HTTP 201); 4 wait for the report SUCCESS, `INFO LOG to console. - PASSED - Successfully logged message to console.`; 5 check PASSED SUCCESS. Report 840 bytes, posted before the resume was answered and before the `receive` |
| `helloGazelleUnknownSequence` | FAILURE | FAILURE | `08fdf72d-cf2b-48c4-8714-d4e38b879b15` | 1 setup FAILURE, `ERROR setup: HTTP 500 {"details":"Error id …","stack":""}` (the simulator answers an unknown sequence with 500) |
| `iuaHcpTokenSelfTest` | SUCCESS, 21 checks PASSED | SUCCESS, 21 checks PASSED | `785fc5c5-9ff8-49d6-a17c-728737248444` | 1 setup with `self_test` SUCCESS (HTTP 202); 2 resume SUCCESS (HTTP 201); 3 wait for the report SUCCESS, `INFO ch-iua HCP Token Request - PASSED - coverage 54: graded 21, SKIPPED 0, MANUAL 5, owned by other sequences 28`, `INFO validation ch-iua-authorization-client@477fa9f: PASSED`; 4 check PASSED SUCCESS. Report 28 267 bytes; its transcript has 21 `PASS` lines and its validation report counts 21 assertions, none failed |

`../maestro-tutorial/itb/run-mcsd.sh`, 11:00:45 (test case `mcsdDirectory`, one run per sequence
`EPR mCSD ITI-130 Directory - …`; setup answered HTTP 201, SwitchToExecution, in every run):

| Sequence | Python baseline | Bridge | ITB session | Report |
|---|---|---|---|---|
| Add Update and Delete a PractitionerRole | SUCCESS | SUCCESS | `05a01fdd-6ed8-4987-b6bd-9e448facc70b` | 14 695 bytes, PASSED |
| Add Update and Delete a Practitioner | SUCCESS | SUCCESS | `bd17adfd-d9f9-4b10-a027-1cb635167ed2` | 22 030 bytes, PASSED |
| Add Update and Delete an Organization | SUCCESS | SUCCESS | `70da15a1-fee1-4287-99c1-d7d172633c82` | 20 771 bytes, PASSED |
| Transaction Bundle | SUCCESS | SUCCESS | `199c383d-16b6-428a-9033-19083f132d2f` | 24 165 bytes, PASSED |
| Create PractitionerRole - Error Case | SUCCESS | SUCCESS | `902c5502-98a9-48f0-94ac-fa4b3792cd9c` | 4 422 bytes, PASSED |
| Update PractitionerRole - Error Case | SUCCESS | SUCCESS | `9535345d-af4b-4b09-9491-eab2d2b6b00d` | 4 482 bytes, PASSED |
| Transaction - Error Case | SUCCESS | SUCCESS | `7a379f3b-c2d5-419e-b686-c55eba624aab` | 16 196 bytes, PASSED, posted before the `receive` |
| Add Update and Delete a PractitionerRole, against the Directory without `traceparent` (8659) | FAILURE | FAILURE | `0df2f964-7e25-41da-8c2c-7a743d59e3c0` | 14 625 bytes, FAILED; three items `ERROR ITI-130 - FAILED - Invalid traceparent: Trace parent must not be null or empty` |

Back on the Python adapter, 11:03:05: `TEST_CASES=helloGazelle ./run-gazelle-sim.sh` gave SUCCESS (ITB session
`3787de0b-e04f-40b2-b0f5-7c09c92f9d77`), with the same five step lines and the same item as the bridge's run.

No difference from the baseline was found, so nothing was fixed between the runs: they ran once.

### What the runs settled

Items [design.md](openspec/changes/archive/2026-11-28-add-simulation-messaging/design.md) marked as not verified, an estimate or an inference:

- **The omitted `item`.** ITB accepts a TAR whose context items carry no `item` property (the bridge never writes
  an empty `item` array): 10 `notifyForMessage` calls answered `204`, 13 `send` TARs accepted. The TAR `date` with
  the local offset is accepted as well.
- **The `outcome` property.** All three simulators send it: Hello Gazelle and ch-iua (B)
  `{"outcome":"additional-instructions","simulationId":…,"instruction":…}` with `202` and
  `{"outcome":"switch-to-execution"}` with `201`, mCSD `{"outcome":"switch-to-execution"}` with `201`. The bridge
  still takes the outcome from the HTTP status.
- **Whether each simulator's report binds to `SimulationReportDTO`.** All ten reports bound: Hello Gazelle (1),
  ch-iua (B) (1), mCSD (8, the failed one included). None was mapped from the JSON tree. Four of them are test
  fixtures (`src/test/resources/reports/`, as received: `hello-gazelle`, `ch-iua-hcp-token-request`, `mcsd-passed`,
  `mcsd-failed`), with a fifth derived from Hello Gazelle's whose `result` is `WEIRD`; `RecordedReportsTest` maps
  each bound and from the tree to the same TAR, and the derived one from the tree. The fixtures were checked for
  secrets: (B)'s transcript redacts its tokens itself (what looks like one is the public modulus of a JWKS), and
  the mCSD requests carry the stub's placeholder `Bearer mcsd-directory-sut-does-not-check-this`.
- **The notify delay.** With `bridge.notify-delay=500ms` the notification left 508 to 541 ms after the `receive`
  and the report were paired, and ITB accepted every one. Whether ITB accepts a notification that arrives before
  its `receive` call returned is still not verified.
- **The early report.** Twice a report arrived before its `receive` (Hello Gazelle, which posts it while the
  resume call is open, and one mCSD run); it was buffered and delivered after the `receive`.
- **Report sizes.** The largest report was 28 267 bytes (ch-iua (B)), the largest mCSD one 24 165 bytes: far from
  Quarkus' 10 MB limit, which was left as it is.
- **The domain parameter update.** `POST /api/rest/configure/domain` with `{"key", "value"}` and the community key
  answered `200` both times and took effect for the next session, without a restart of ITB.

Not settled: whether ITB reads the module definition once per session or caches it per address (the bridge does
not log `getModuleDefinition`).

### Tests without ITB

`mvn -B install`: 91 tests in 14 classes, all green (86 before the recorded reports were added). They play ITB
against the bridge with a stub simulator and a stub of ITB's callback, and check the bridge's JSON against
`rest/gitb_ms.json` and `rest/gitb_client.json`.

## add-interaction-relay (phase 2), 2026-11-28

### What ran

| | |
|---|---|
| ITB | 1.30.0 (`isaitb/gitb-srv:1.30.0`, `gitb-ui`, `gitb-mysql`, `gitb-redis`), ports 9000 and 8080 |
| Bridge | this repository's working tree at the commit that adds this section, `127.0.0.1:8161`, started at 13:17:28 with `java -jar target/quarkus-app/quarkus-run.jar` and the report bodies logged at DEBUG, stopped by its PID at 13:20 |
| Scripts and test suite | `../maestro-tutorial` at `ed0c25d`, unchanged (`itb/run-iua-person.sh`, `itb/run-gazelle-sim.sh`, `itb/run-mcsd.sh`, the suite `gazelleSim` with `iuaHcpTokenPerson`) |
| Simulators | Hello Gazelle (RU) on 8081; ch-iua (B) on 8102 (`../ch-iua-simulator` at `22a1021`) with the ch-oidc realm on 8091 and the reference client's JWK Set in `/tmp/ch-iua-as-sim`; Gazelle mCSD on 8648 with the Directory stubs on 8649 and 8659 |
| Python adapter | on 8160, running throughout, not restarted |

All of these were running before the runs and were left running; only the bridge was started and stopped. The
domain parameter `GazelleSimAdapter` read `http://host.docker.internal:8160` (a `SELECT` on `gitb.domainparameters`
in `itb-mysql`, as in phase 1), was set to `http://host.docker.internal:8161` with
`POST /api/rest/configure/domain` at 13:17:33 (`200`, read back), and set back to `:8160` at 13:19:59 (`200`, read
back). During the runs through the bridge the Python adapter's log did not grow (62 lines before and after each
run). After the parameter was set back, `TEST_CASES=helloGazelle ./run-gazelle-sim.sh` gave SUCCESS through the
Python adapter (ITB session `9df26199-7d6b-4975-a4d3-35a737b0f344`; its log grew to 69 lines, the bridge's stayed at
105), and the bridge was stopped. Port 8161 is free; 8160 and the simulators listen.

### Results

Baseline: the Python adapter's results in the change's proposal and in `../gazelle-itb-bridge-plan.md`. Times are
local (UTC+1). Each run ran once; no result differed from the baseline, so nothing was changed between the runs.

| Run | Python baseline | Bridge | ITB session | Steps and items with the bridge |
|---|---|---|---|---|
| `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8161 ../maestro-tutorial/itb/run-iua-person.sh` (delegated), 13:17:38 | SUCCESS, 21 checks PASSED | SUCCESS, 21 checks PASSED | `7b496a64-10fa-4671-8e5e-490945cd3d9f` | 1 onboarding SUCCESS; 2 setup SUCCESS (HTTP 202); 3 *Run your Authorization Client against the simulator* SUCCESS (completed, not skipped); 4 *Stop if nobody acknowledged in time* SUCCESS; 5 resume SUCCESS (HTTP 201); 6 wait for the report SUCCESS, `INFO ch-iua HCP Token Request - PASSED - coverage 54: graded 21, SKIPPED 0, MANUAL 5, owned by other sequences 28`, `INFO validation ch-iua-authorization-client@477fa9f: PASSED`; 7 check PASSED SUCCESS. Report 28 065 bytes: 21 `PASS` lines in its transcript, 21 assertions and none failed in its validation report. `iua-client.py all` exit 0 |
| the same with `SKIP=1`, 13:18:07 | SUCCESS | SUCCESS | `a0347154-077d-4936-aa4a-e229ebacbd82` | 1 onboarding, 2 setup, 3 *Stop if nobody acknowledged in time*, 4 resume, 5 wait for the report (the same two items, graded 21), 6 check PASSED: all SUCCESS; the acknowledgement step is not in the report. Report 28 066 bytes |
| the timeout run (below), 13:18:30 | FAILURE about 5 s after the step started, (B) not resumed, the pending interaction dropped | the same; `GET /interactions` `[]` afterwards | `7fdab3f2-35e1-4ce0-b98c-a97daebe8d14` | 1 onboarding SUCCESS; 2 setup SUCCESS; 3 the acknowledgement SUCCESS (ITB's own, at its timeout); 4 *Stop if nobody acknowledged in time* FAILURE; 4[T].1 the `exit` FAILURE; no resume step, no report step. The same five steps with the same results as the Python baseline's session `44af51a6-cf83-4051-83a7-e9c9ee89146f` (read again today) |
| `../maestro-tutorial/itb/run-gazelle-sim.sh` (regression), 13:18:52 | SUCCESS / FAILURE as expected / SUCCESS, 21 PASSED | the same | `124cac6f-9c4e-4bd5-9bd0-084a31bec5f9`, `470451da-934a-43ca-b662-ceb5e15b458e`, `e3ed0ef2-6934-477c-8b9c-c240e4229b46` | `helloGazelle` SUCCESS, five steps, `INFO LOG to console. - PASSED - Successfully logged message to console.` (report 841 bytes, posted before the resume was answered); `helloGazelleUnknownSequence` FAILURE at step 1, `ERROR setup: HTTP 500 …`; `iuaHcpTokenSelfTest` SUCCESS, four steps, graded 21 (report 28 268 bytes). The phase 1 results |
| `../maestro-tutorial/itb/run-mcsd.sh` (regression), 13:19:07 | 7 × SUCCESS, FAILURE as expected | the same | below | the phase 1 results |
| the ITB UI walkthrough, as the vendor user | SUCCESS, SUCCESS | SUCCESS, SUCCESS | `88089f40-d235-4146-9f29-857dde10033a` (the person's run) | run by the driver, see *Driver verification*: mCSD Directory SUCCESS (ITI-130 PASSED); *ch-iua HCP Token Request, run by a person* SUCCESS, 21 graded PASSED. In the UI `delegateInteractions` is false, so the bridge sees the messaging steps only |

`run-mcsd.sh`, test case `mcsdDirectory`, one run per sequence `EPR mCSD ITI-130 Directory - …`:

| Sequence | Bridge | ITB session | Report |
|---|---|---|---|
| Add Update and Delete a PractitionerRole | SUCCESS | `ca4b7b7c-7ae4-46c2-bfbf-4bbf93f20ff4` | 14 694 bytes, PASSED |
| Add Update and Delete a Practitioner | SUCCESS | `2945c6cd-260e-4449-af8b-051a67cafc3b` | 22 032 bytes, PASSED |
| Add Update and Delete an Organization | SUCCESS | `c4e84a20-8db5-454d-ab88-4dd05c34d404` | 20 772 bytes, PASSED |
| Transaction Bundle | SUCCESS | `b959a3ca-078b-4cf2-920f-249dd2bfc65b` | 24 165 bytes, PASSED |
| Create PractitionerRole - Error Case | SUCCESS | `81509b3e-a692-4ff8-8728-fac8e4b77db4` | 4 422 bytes, PASSED, posted before the `receive` |
| Update PractitionerRole - Error Case | SUCCESS | `42507c05-9de5-4cd7-b6b5-e55e14397995` | 4 482 bytes, PASSED, posted before the `receive` |
| Transaction - Error Case | SUCCESS | `984cfcbf-dc5c-4892-920b-38a2fc847b0e` | 16 196 bytes, PASSED |
| Add Update and Delete a PractitionerRole, against the Directory without `traceparent` (8659) | FAILURE, as expected | `b5780968-2283-4ee8-a6e2-cad6640326e3` | 14 627 bytes, FAILED; three items `ERROR ITI-130 - FAILED - Invalid traceparent: Trace parent must not be null or empty` |

### Driver verification

The driver repeated the runs after the commit `5674854`, with its own bridge on 8161 (PID 15055, stopped since) and
`GazelleSimAdapter` at the bridge for their duration. Reported by the driver; not run in the session that wrote the
sections above and below.

| Run | Result | ITB session |
|---|---|---|
| `mvn install` | 213 tests, green | |
| `run-iua-person.sh` delegated | SUCCESS, 21 PASSED | `f5a1bd3c-3909-47d9-a65c-bc47e3009f7e` |
| the same with `SKIP=1` | SUCCESS | |
| the timeout run | FAILURE, 12:24:27 to 12:24:33 UTC, with the log line *The acknowledgement timed out after 5000 ms; (B) is not resumed.*, no resume, `GET /interactions` `[]` afterwards | `732b03e1-05a7-45d5-a518-1b43d0f2e663` |
| ITB UI walkthrough as the vendor user: mCSD Directory | SUCCESS (ITI-130 PASSED) | |
| ITB UI walkthrough as the vendor user: *ch-iua HCP Token Request, run by a person* | SUCCESS, 21 graded PASSED | `88089f40-d235-4146-9f29-857dde10033a` |

The Python adapter's log did not grow during any of these. Afterwards the parameter was set back to `:8160` and
`helloGazelle` gave SUCCESS through the Python adapter.

### The delegated run in the bridge's log

ITB session `7b496a64…`, bridge session `84c319af-8249-43b3-9b06-f0eff608cfe7`:

| Time | |
|---|---|
| 13:17:38.950 | `initiate`, `Gitb-Reply-To http://localhost:8080/itbsrv/api/gitb`, ITB session `7b496a64…` |
| 13:17:39.143 | `send` setup to (B): HTTP 202, additional instructions |
| 13:17:39.165 | `receive (interaction)` `callId=699f8dd5-9564-4a6b-9c44-ff8730f9772c`: interaction `8ebf5a44-5be6-4937-966f-956b6f388c5c` (`acknowledge`) pending for ITB session `7b496a64…` |
| 13:17:39.909 | the script's `POST /interactions/8ebf5a44…` with `curl -d '{}'`: completed with no answers |
| 13:17:40.447 | `notifyForMessage` `callId=699f8dd5…` `result=SUCCESS -> HTTP 204` |
| 13:17:40.475 | `send` resume to (B): HTTP 201 |
| 13:17:40.486 | `receive` `callId=766ea28b-c9e5-487e-a7ae-29c868e1fad3` |
| 13:17:44.263 | (B)'s report, 28 065 bytes, PASSED |
| 13:17:44.786 | `notifyForMessage` `callId=766ea28b…` `result=SUCCESS -> HTTP 204` |
| 13:17:45.342 | `finalize` |

With `SKIP=1` (bridge session `5cf75060-1d07-45b9-a515-541b1cc2d234`) the log has `initiate`, setup, resume,
`receive`, the report, one `notifyForMessage` and `finalize`: no `receive (interaction)`. The script took the issuer
from ITB's session log and did not call the bridge.

### The timeout run

There is no script for it yet (phase 3). The start call, word for word, with `$JWKS` standing for the content of
`/tmp/ch-iua-as-sim/ch-iua-reference-client-jwks.json` as a JSON string (the public JWK Set of the reference
client, as `run-iua-person.sh` builds it):

```bash
curl -sS -X POST "http://localhost:9000/api/rest/tests/start" -H "ITB-API-KEY: gzl-org" -H "Content-Type: application/json" -d @- <<BODY
{"system":"gzl-system","actor":"gzl-actor","testCase":["iuaHcpTokenPerson"],"waitForCompletion":false,
 "inputMapping":[
   {"input":{"name":"clientId","value":"ch-iua-reference-client","embeddingMethod":"STRING"}},
   {"input":{"name":"clientJwks","value":$JWKS,"embeddingMethod":"STRING"}},
   {"input":{"name":"delegateInteractions","value":"true","type":"boolean","embeddingMethod":"STRING"}},
   {"input":{"name":"acknowledgeTimeout","value":"5000","type":"number","embeddingMethod":"STRING"}}]}
BODY
```

Then, once a second, `GET http://127.0.0.1:8161/interactions?itbSession=<session>` and
`POST /api/rest/tests/status` for the session, and nothing else: nobody acknowledged.

| Time | |
|---|---|
| 13:18:30.210 | `initiate` (bridge session `8bdd0205-aeb5-4af4-99df-ca87eecb7130`) |
| 13:18:30.256 | `send` setup to (B): HTTP 202 |
| 13:18:30.269 | `receive (interaction)` `callId=5621b0e1-2499-4a4a-9afa-efc16d0c1a73`: interaction `4a8ff8f9-f2b5-47c5-acdf-44caa26f7e86` (`acknowledge`) pending |
| 13:18:31 to 13:18:35 | `GET /interactions?itbSession=7fdab3f2…` lists it at each of five polls: `acknowledge`, `since` `2026-11-28T12:18:30.269002Z`, an instruction of 1091 characters |
| 13:18:35.274 | ITB's own report of the acknowledgement step (SUCCESS), 5.005 s after the bridge held it; at .292 the `if` and the `exit` FAILURE |
| 13:18:35 | ITB's session log: *The acknowledgement timed out after 5000 ms; (B) is not resumed.*, then *Session finished with result [ERROR]* |
| 13:18:35.813 | `finalize`: the next line of the bridge's log after the pending interaction. No resume `send`, no `notifyForMessage` |
| 13:18:36 | `GET /interactions?itbSession=7fdab3f2…` answers `[]`, and so does `GET /interactions`; ITB reports FAILURE, start 12:18:30, end 12:18:36 UTC |

### What the runs settled

Items [design.md](openspec/changes/archive/2026-11-28-add-interaction-relay/design.md) marked as not verified or an inference:

- **The timeout sequence (D6).** As inferred: ITB completes the step itself after `acknowledgeTimeout`, calls
  nothing on the bridge until `finalize`, the test case exits, and `finalize` drops the interaction. (B) is not
  resumed. ITB's `finalize` came about 0.5 s after its timeout.
- **`Gitb-Test-Session-Identifier`.** ITB sends it on `initiate`, and its value is the ITB session: the bridge
  logged the same id that the test case passed as the input `itbSession`, in all three `iuaHcpTokenPerson` runs.
  The listing still shows and filters by the input, as specified.
- **The reply address of a delegated `receive`.** The completion went to the address the session knows from
  `initiate` and ITB answered `204`. Whether that `receive` carried its own `Gitb-Reply-To` is not in the bridge's
  log, so the Python adapter's observation (the same value on both) was not checked again.
- **The script's `curl -d '{}'`.** Accepted with its form content type: `200`, the step went on.
- **The README's `curl` lines** were run against the started bridge: `GET /interactions` and
  `GET /interactions?itbSession=nope` answered `200` with `[]` (`application/json`), `POST /interactions/nope -d '{}'`
  `404` with `{"error":"no such pending interaction"}`, the same with `-d 'oops'` `400` with
  `{"error":"the body is not JSON"}`; the `200` with `{}` is the script's call above.
- **The notify delay** on a completion: 538 ms from the `POST` to ITB's `204`.

Not settled, because no run showed it and none was made to: what ITB answers to a `notifyForMessage` for a step it
has timed out or a session it has finalized; whether ITB calls `initiate` for a delegated `interact` outside a
transaction.

All 12 reports of these runs bound to `SimulationReportDTO`; the bridge logged no warning and no error.

### Tests without ITB

`mvn -B install`: 213 test executions in 16 classes, all green (91 in 14 classes after phase 1). Four of the new
tests run 20 times each (the two store races and the double `POST`, in sequence and from two threads), which is 80
of the executions. New: `InMemorySessionStoreTest` (the store's pending interactions and their atomicity, without
Quarkus), `InteractionRelayTest` (every scenario of the spec against the stub ITB), one more test in `ContractTest`
(the completion's `notifyForMessage` against `rest/gitb_client.json`) and two in `EndToEndTest` (the delegated
sequence of `iuaHcpTokenPerson` and its timeout variant).
