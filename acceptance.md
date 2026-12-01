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

Since phase 3 this run is `itb/run-timeout.sh`, which also checks its four conditions. In phase 2 it was this start call, word for word, with `$JWKS` standing for the content of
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

## add-test-suite-and-switch (phase 3), 2026-11-28

The net now runs from this repository (`itb/`, see [itb/README.md](itb/README.md)), and the bridge is the adapter
ITB uses. Times are local (UTC+1).

### What ran

| | |
|---|---|
| ITB | the running 1.30.0 on 9000 and 8080 (compose project `itb`), not restarted; and a throwaway 1.30.0 from `itb/docker-compose.yml` on 9100 and 8180 (project `gazelle-itb-bridge-throwaway`), created and removed by this change |
| Scripts and test suite | this repository at `87f833d` (`itb/`, the suite in `itb/testsuite/gazelle-sim/`); on the throwaway instance the working tree that became that commit |
| Bridge | this repository's Java code at `87f833d` (unchanged since `5674854`), `127.0.0.1:8161`, report bodies at DEBUG. Started twice by this change: PID 43110 for the throwaway instance (from about 16:21 for about a quarter of an hour, before the commit), PID 59040 for the acceptance runs (16:39:45 to 16:43:42). Both stopped by their PID; 8161 is free |
| Simulators | Hello Gazelle on 8081; ch-iua (B) on 8102 (`ch-iua-simulator` at `22a1021`) with the ch-oidc realm on 8091; Gazelle mCSD on 8648 with the Directory stubs on 8649 and 8659. All running before and after, none restarted |
| Python adapter | `maestro-tutorial` at `627bbad`, on 8160, running throughout, not restarted |

### The deploy from here, with the parameter unchanged (task 3.1, run by the driver)

Reported by the driver; not run in the session that wrote this section, in which the permission classifier refused
the call. `GAZELLE_SIM_ADAPTER_URL=http://host.docker.internal:8160 itb/deploy-suite.sh` against the running ITB,
twice in a row: both exit `0`; for each of the four parameters `PUT /api/rest/configure/domain` answered `400` with
`error_code` 523 and `POST` then `200`; the deploy answered `200` with the five test cases. The parameter values
afterwards were the ones before (`GazelleSimAdapter` `http://host.docker.internal:8160`, `HelloGazelleSimulator`
`http://127.0.0.1:8081`, `IuaAsSimulator` `http://127.0.0.1:8102`, `McsdSimulator`
`http://127.0.0.1:8648/mcsd-simulator`). `helloGazelle`, started with `maestro-tutorial`'s script through the
Python adapter, gave SUCCESS (ITB session `289ae8c9-1594-4211-8ada-4090a28d6a63`): the suite deployed from here
works through the Python adapter.

Run in this session: `ITB_SPECIFICATION=nope itb/deploy-suite.sh` against the running ITB answered
`400` `error_code` 519 at the specification check and exited `1`; the parameter table and the lists of test suites
and test cases, read by `SELECT` before and after, were the same.

### The parameter `GazelleSimAdapter` of the running ITB

Read from `gitb.domainparameters` in `itb-mysql` (a `SELECT`) after each change.

| Time | By | Value |
|---|---|---|
| before | | `http://host.docker.internal:8160` |
| 16:39:49 | `itb/deploy-suite.sh` with its defaults (`PUT` `400`/523, `POST` `200`) | `http://host.docker.internal:8161` |
| 16:39:54 | `itb/run-net.sh bridge` (`use-adapter.sh`, `200`) | `http://host.docker.internal:8161` |
| 16:42:10 | `itb/run-net.sh python` (`use-adapter.sh`, `200`) | `http://host.docker.internal:8160` |
| 16:43:34 | `itb/use-adapter.sh bridge` (`200`) | `http://host.docker.internal:8161` |
| **at the end** | | **`http://host.docker.internal:8161`** |

The bridge is stopped, so a `gazelleSim` test case started in ITB fails at its first step until a bridge runs on
8161. `itb/use-adapter.sh python` goes back to the Python adapter.

### Results through the bridge (`itb/run-net.sh bridge`, 16:39:54 to 16:41:10)

Every script exited `0`. No result differed from the baseline, so nothing was fixed and each run ran once. During
it the Python adapter's log did not grow (292 lines before and after).

| Script | Baseline | Bridge | ITB session |
|---|---|---|---|
| `itb/run-gazelle-sim.sh`: `helloGazelle` | SUCCESS | SUCCESS, five steps, `INFO LOG to console. - PASSED - Successfully logged message to console.` (report 841 bytes) | `de07a79c-c2bc-41e5-b716-c79386e36e83` |
| `helloGazelleUnknownSequence` | FAILURE at setup | FAILURE at step 1, `ERROR setup: HTTP 500 …` | `2b9434ff-ab76-4ef5-baf0-54ecc1c10fc7` |
| `iuaHcpTokenSelfTest` | SUCCESS, 21 PASSED | SUCCESS, four steps, `coverage 54: graded 21, SKIPPED 0, MANUAL 5, owned by other sequences 28` (report 28 268 bytes) | `d6ec77fd-5c07-4d04-99d4-f4be7f9055e5` |
| `itb/run-mcsd.sh`: seven sequences | 7 × SUCCESS | 7 × SUCCESS, below | below |
| the run against the stub without `traceparent` | FAILURE | FAILURE at the report step, three `ERROR ITI-130 - FAILED - Invalid traceparent: Trace parent must not be null or empty` (report 14 627 bytes, FAILED) | `1bbe986a-7f02-4226-b34b-1ae6dddcd34f` |
| `itb/run-iua-person.sh` (delegated) | SUCCESS, 21 PASSED | SUCCESS, seven steps, graded 21; the acknowledgement completed at `POST /interactions/6db85dc8-95ba-455d-b975-4d04361cc239`; `iua-client.py all` exit 0 (report 28 067 bytes) | `927d4043-d528-4ada-a24c-9746e5e8e74c` |
| `SKIP=1 itb/run-iua-person.sh` | SUCCESS | SUCCESS, six steps, no acknowledgement step, graded 21 (report 28 067 bytes) | `a38854c5-f246-4040-99e2-f86597ff0b03` |
| `itb/run-timeout.sh` | FAILURE after about 5 s, (B) not resumed, nothing pending | FAILURE at *Stop if nobody acknowledged in time*; ended about 6 s after the start call, by the script's whole-second clock; the interaction was pending while it ran; no resume step; `GET /interactions?itbSession=…` `[]` afterwards; ITB's log: *The acknowledgement timed out after 5000 ms; (B) is not resumed.* | `2c61bc15-e0e4-4941-9eba-c58cf10fce87` |

`run-mcsd.sh`, test case `mcsdDirectory`, one run per sequence `EPR mCSD ITI-130 Directory - …`:

| Sequence | Bridge | ITB session | Report |
|---|---|---|---|
| Add Update and Delete a PractitionerRole | SUCCESS | `04d71eb4-789d-49e6-9015-6207da0a6155` | 14 695 bytes, PASSED |
| Add Update and Delete a Practitioner | SUCCESS | `7a3087f9-61fb-4845-b7ef-5bbc4b7c81d0` | 22 032 bytes, PASSED |
| Add Update and Delete an Organization | SUCCESS | `86ef95aa-3b01-426f-a1ab-aea813104d9a` | 20 773 bytes, PASSED |
| Transaction Bundle | SUCCESS | `e406e948-e77c-4c2d-9043-e578985cc41d` | 24 164 bytes, PASSED |
| Create PractitionerRole - Error Case | SUCCESS | `0326bd07-fc8a-4f99-aa25-961995996370` | 4 422 bytes, PASSED |
| Update PractitionerRole - Error Case | SUCCESS | `9e91d921-fd7d-49d7-99fd-29ff685bf9a7` | 4 482 bytes, PASSED |
| Transaction - Error Case | SUCCESS | `ae23d9b3-4e9c-496e-a0df-8d60e02e071f` | 16 196 bytes, PASSED |

The bridge received 15 reports while it ran for these runs (12 of the net, 2 of the walkthrough below, 1 of the
last `helloGazelle`); all bound to `SimulationReportDTO`, and it logged no warning and no error.

### The UI walkthrough, as the vendor user, through the bridge (16:41:20 to 16:42:02)

`vendor@example.org`, the password given in the environment of each command and written nowhere. Both scripts
exited `0`; `git status` showed no new file afterwards (screenshots, the instructions and the client's log are in
`itb/out/ui/`).

| Script | Baseline | Result | ITB session | In the bridge's log |
|---|---|---|---|---|
| `node itb/ui/mcsd.mjs` | SUCCESS | SUCCESS, `ITI-130 - PASSED` in the report step | `d3670184-1e19-49e5-aa4f-7de37f3756a7` | `initiate`, setup, `receive`, the report (14 696 bytes, PASSED), `notifyForMessage`, `finalize` |
| `node itb/ui/iua-person.mjs` | SUCCESS | SUCCESS, `ch-iua HCP Token Request - PASSED - coverage 54: graded 21, SKIPPED 0, MANUAL 5, owned by other sequences 28`; `iua-client.py all` exit 0 | `c9f1e0a0-770f-4cc5-ad56-218d7259b768` | `initiate`, setup, resume, `receive`, the report (28 132 bytes, PASSED), `notifyForMessage`, `finalize`: the messaging steps only, no `receive (interaction)`; `GET /interactions` `[]` |

While the scripts were written, the same two ran through the Python adapter as well (the parameter was still at
`:8160`): SUCCESS (`e09f6d3f-7bea-42d7-8596-607c82fc5d55`) and SUCCESS with 21 graded
(`d0ace598-80d5-4473-b6c4-2652dd155c59`). Two more mCSD sessions were started in the user interface by probes
then.

### Results through the Python adapter, and the comparison (`itb/run-net.sh python`, 16:42:10 to 16:43:26)

Every script exited `0`, with the same results: `helloGazelle` SUCCESS (`5e73f3ac-f252-45db-910f-c0eb1a65b55b`),
`helloGazelleUnknownSequence` FAILURE (`96c25e28-afbe-4dde-a790-e629998fe3dd`), `iuaHcpTokenSelfTest` SUCCESS
(`13828730-85d4-49d0-8cfb-3e8404a3932b`), seven mCSD sequences SUCCESS and the run without `traceparent` FAILURE
(`06875a88-d532-473d-858e-1662a37f8d09`), `iuaHcpTokenPerson` delegated SUCCESS
(`a17eabe8-2af2-458f-a2b8-a2bbd1103601`) and skipped SUCCESS (`819c9c16-b0c2-4f59-a75d-3d38cc308a5e`), the timeout
run FAILURE (`ca35781e-2d75-48c8-a001-30215227c3be`). During it the bridge's log did not grow (120 lines before and
after); the Python adapter's grew from 292 to 380.

```
$ diff itb/out/net-bridge.txt itb/out/net-python.txt
$ echo $?
0
```

**Not diverged**: the two summaries, 98 lines each, are identical. The filter that makes a summary from a log is
at the end of `itb/run-net.sh`: it keeps the section titles, the result lines, the step lines and the report item
lines, drops everything else (the scripts' own lines and ITB's session-log lines), removes the session id of a
result line, and replaces every UUID together with a counter that follows it. The counter was added after two
runs through the *same* adapter (the Python one, on the throwaway instance) differed in one line,
`ERROR setup: HTTP 500 {"details":"Error id <uuid>-12","stack":""}` against `…-13`: Hello Gazelle numbers its
errors. Nothing else differed between any two of the five summaries made (bridge and Python twice on the
throwaway instance, bridge and Python on the running one).

The last run, after `itb/use-adapter.sh bridge` at 16:43:34: `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh`
SUCCESS through the bridge (`390232ee-b287-4755-9af7-c30730e44275`; the Python adapter's log stayed at 380 lines).
Then the bridge was stopped.

### A fresh instance (task 3.4)

`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-throwaway ITB_UI_PORT=9100 ITB_SRV_PORT=8180`, `docker compose -f
itb/docker-compose.yml up -d`, `itb/setup-itb.sh`: every call `200`, the suite deployed with its five test cases,
`GazelleSimAdapter` `http://host.docker.internal:8161`. With the bridge started and `ITB_URL=http://localhost:9100`:

| Run | Result | ITB session (throwaway instance) |
|---|---|---|
| `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` | SUCCESS | `1a5bf8a8-c4b4-44b8-8da1-b1f0cfdc1314` |
| `SEQUENCES="Transaction Bundle" NEGATIVE=0 itb/run-mcsd.sh` | SUCCESS | `57f9ab68-14c8-4574-86df-0a3a7c04aae6` |

The run scripts were developed against this instance as well: the whole net through the bridge and twice through
the Python adapter (every script exit `0`), a second `deploy-suite.sh` (`PUT` `400`/523 then `POST` `200`, tables
unchanged), `use-adapter.sh python`, `bridge` and a URL (each `200` and read back), and the checks that must fail:
an expectation overridden to SUCCESS (exit `1`), `ACK_TIMEOUT_MS=600000` (the script stopped the session at its
15 s limit and exited `1`; `GET /interactions` `[]` afterwards), no adapter on 8161 (exit `2` before any call to
ITB), `CH_IUA_SIMULATOR` pointing nowhere (exit `2`), and `SKIP_IUA=1 itb/run-net.sh x` (exit `0`, four runs listed
as skipped). The instance was set up twice: the first `setup-itb.sh` stopped at its own check of the database
write (below), the instance was removed with `down -v` and created again.

Removed with `docker compose down -v` for that project only. `docker ps` afterwards: the four `itb-*` containers
and the six of the other projects with the creation times they had before, none of the throwaway project, no
volume of it.

### What the runs settled

Items [design.md](openspec/changes/archive/2026-11-28-add-test-suite-and-switch/design.md) marked as an estimate or an inference:

- **Ports published on loopback (D2).** ITB works with `127.0.0.1:9100` and `127.0.0.1:8180`; the bridge's
  notifications reached `http://localhost:8180/itbsrv`.
- **The project name (D2).** With its own project name the instance ran next to the project `itb` and the third
  ITB on the machine, and neither was touched.
- **The database write with `docker compose exec` (D2).** Works. The first version of `setup-itb.sh` checked it
  with `SELECT ROW_COUNT()`, which did not give `1` although the flag was set; it now reads the flag back.
  Enabling the flag before the deploy, where the script it comes from does it after, works too.
- **The summary filter (D6).** One value had to be added, the error counter above.
- **The expected diff (D6).** Empty, by `diff`, not by reading.
- **Finding a test case by name in the user interface (D7).** Works, but not as sketched: the side menu shows
  icons without text, so *My conformance statements* is found by where its entry leads; the statement is opened
  by its name; the test case is the `.testCaseName` with exactly that text, and its run button is on the same
  line. `ITB_UI_TEST_URL` was not needed.
- **How the page shows the result (D7).** The icon next to the test case's name carries `test-case-success` or
  `test-case-error`. A session has ended when *Download report* is enabled; *Start* stays disabled until *Reset*,
  so it cannot be the signal.
- **Step descriptions.** ITB's report prefixes them with `Step <n>: `; the check of the step expected to fail
  compares the end of the description.

Not settled: the Hello Gazelle clone, build and start commands in `itb/README.md` were not run (the simulator was
running), nor the administrator's first login and *Create user* (the vendor account existed). The walkthrough was
not repeated against a fresh instance. `deploy-suite.sh` was not run with keys other than the default ones.

A side effect on the machine: `npx playwright install chromium` for Playwright 1.62.1 removed an older Chromium
(build 1255) from Playwright's cache as unused.

### Driver verification

Reported by the driver after `8cfca6a`; not run in the session that wrote the sections above. `mvn install`: 219
tests, green. No password, home path or key in the commits `fd69ab8..8cfca6a`; `itb/check-public.sh` exits `0`.
`itb/run-net.sh driver bridge` through the driver's own long-running bridge on 8161 (PID 67260, left running)
exits `0` with all 14 runs as expected, and `itb/out/net-driver.txt` equals both `net-bridge.txt` and
`net-python.txt`. `GazelleSimAdapter` stays at `http://host.docker.internal:8161`.

### Tests without ITB

`mvn -B install`: 219 test executions in 17 classes, all green (213 in 16 after phase 2). New: `TestSuiteTest`,
six tests on the files in `itb/testsuite/gazelle-sim/` (valid against `schema/gitb_tdl.xsd`; the suite lists
exactly the test cases that have a file; every handler is `$DOMAIN{GazelleSimAdapter}` over REST; no adapter or
simulator address in a file; the control inputs and the outputs read are in the module definition; the three
variables of `iuaHcpTokenPerson` and what the acknowledgement takes from them). With a handler in
`mcsdDirectory.xml` changed to an address by hand, two of them failed; it was changed back.

`itb/check-public.sh` exits `0` on the tree and on the commits not pushed. With a scratch file holding a home
path, a PEM key block, a Markdown link out of the repository, and the private repository's name in a script under
`itb/`, it exited `1` each time and named file and line; the same name in a Markdown file passed.


## add-container (phase 4), 2026-11-28

The bridge as a container next to ITB, with health endpoints, sessions that survive a restart and two optional
tokens (change `add-container`, [design.md](openspec/changes/archive/2026-11-29-add-container/design.md)). Times are local (UTC+1);
the container's own log is in UTC, one hour behind. No token and no password is in this section: where one was
used, it was generated into a `/tmp` work directory of mode 700, read from there by the commands, and the directory
was removed afterwards.

**Task 7.3, the UI walkthrough through the container, is a driver step** (decided at the review of the proposal):
it was not run by the apply and is not ticked in `tasks.md`. The commands for it are
[below](#the-ui-walkthrough-task-73-a-driver-step-not-run).

### What ran

| | |
|---|---|
| ITB | the running 1.30.0 on 9000 and 8080 (compose project `itb`): no `docker compose` on it, not restarted; its parameter `GazelleSimAdapter` changed through `itb/use-adapter.sh` only, and its table `domainparameters` read with a `SELECT`. And a throwaway 1.30.0 from `itb/docker-compose.yml` on 9100 and 8180 (project `gazelle-itb-bridge-throwaway`), created and removed by this change |
| Bridge, as a container | this repository at `154d6d3` (the code of the three commits `8b63358`, `dfe536f`, `154d6d3`), image `ghcr.io/ahdis/gazelle-itb-bridge:0.1.0-SNAPSHOT` built locally, not pushed. Three compose projects of this change, each created and removed by it: `gazelle-itb-bridge-acceptance` on 8162 (21:26:24 to 21:33), `gazelle-itb-bridge-nostore` on 8163 (sessions in memory, 21:28:31 for about a minute), `gazelle-itb-bridge-tokens` on 8163 (both tokens, 21:29 to 21:33) |
| Bridge, as a jar | the jar of phase 3 on `127.0.0.1:8161`, PID 67260, started 16:49:26 by the driver: running before, throughout and after, never restarted. Jars of this change's build were started on 8163 four times for single checks and stopped by their PID each time |
| Simulators | Hello Gazelle on 8081; ch-iua (B) on 8102 with the ch-oidc realm on 8091; Gazelle mCSD on 8648 with the Directory stubs on 8649 and 8659. All running before and after, none restarted |
| Python adapter | on 8160, PID 67612, running throughout, not restarted |

### The parameter `GazelleSimAdapter` of the running ITB

Read from `gitb.domainparameters` in `itb-mysql` (a `SELECT`) where the table says so; otherwise the value
`use-adapter.sh` printed with ITB's `200`.

| Time | By | Value |
|---|---|---|
| before (21:26:33) | read | `http://host.docker.internal:8161` |
| 21:26:37 | `itb/run-net.sh container http://127.0.0.1:8162` | `http://host.docker.internal:8162`, read at 21:27:54 |
| about 21:28:32 | `itb/use-adapter.sh http://127.0.0.1:8163`, for the run against the container without a store | `http://host.docker.internal:8163` |
| about 21:28:50 | `itb/use-adapter.sh bridge`, before the throwaway instance was made | `http://host.docker.internal:8161` |
| 21:33:43 | `itb/use-adapter.sh bridge` (task 7.5) | `http://host.docker.internal:8161`, read |
| about 21:34:25 | `itb/use-adapter.sh http://127.0.0.1:8163`, for the person's run against a jar with a token | `http://host.docker.internal:8163` |
| about 21:34:40 | `itb/use-adapter.sh bridge` | `http://host.docker.internal:8161` |
| 21:34:46, 21:36:55 | `itb/run-net.sh python-tokens python`, twice | `http://host.docker.internal:8160` |
| 21:38:11 | `itb/use-adapter.sh bridge` | `http://host.docker.internal:8161`, read |
| **at the end** | | **`http://host.docker.internal:8161`** |

The other four parameters of that table were the same in every read: `HelloGazelleSimulator`
`http://127.0.0.1:8081`, `IuaAsSimulator` `http://127.0.0.1:8102`, `McsdSimulator`
`http://127.0.0.1:8648/mcsd-simulator`, and `FHIRValidator`, which is not of this project.

### The image and the compose file (tasks 5.1 to 5.3)

- `docker build --pull -f src/main/docker/Dockerfile.jvm` with an empty Docker configuration directory (no
  credentials, no credential store): exit `0`. The base image was pulled anonymously.
- A container of the image on 8163: `GET /getModuleDefinition` `200`; `GET /q/health/ready` `200` with
  `session-store` `UP`; `id -u` 185 and PID 1 is `java -jar /deployments/quarkus-run.jar`, owned by 185; the store
  directory is `drwx------` of that user and the file of a session created by `initiate` is `-rw-------`; health
  status `healthy`; `docker stop` returned after 0.2 s with exit code 143. `docker history` names no token, secret
  or password; the image's environment has `QUARKUS_HTTP_HOST=0.0.0.0` and
  `BRIDGE_STORE_DIR=/var/lib/gazelle-itb-bridge` of ours and nothing else. Removed by its name with its volume.
- The Maven build with `-Dquarkus.container-image.build=false` and without it: both exit `0`, 345 tests each;
  `docker image ls -a` (22 images, with ids and creation times) was identical before, between and after.
- `COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance BRIDGE_PORT=8162 docker compose -f
  itb/docker-compose.bridge.yml up -d --build`: one container (`gazelle-itb-bridge-acceptance-bridge-1`), one
  volume (`gazelle-itb-bridge-acceptance_sessions`), and the project's default network; 8162 bound on `127.0.0.1`
  only (`lsof`); ready `200`; the ten other containers on the host with the start times they had before; the jar on
  8161 still answered. In the container: `BRIDGE_PUBLIC_URL=http://127.0.0.1:8162`,
  `BRIDGE_LOOPBACK_HOST=host.docker.internal`, both token variables empty.

### Results through the container (`itb/run-net.sh container http://127.0.0.1:8162`, 21:26:37 to 21:27:54)

Exit `0`; every script exited `0`; each run ran once.

```
$ diff itb/out/net-container.txt itb/out/net-bridge.txt
$ diff itb/out/net-container.txt itb/out/net-python.txt
```

Both print nothing: **the summary through the container, 98 lines, is identical to the jar's and to the Python
adapter's of phase 3.** During the run the jar's log did not grow (107 lines before and after).

| Script | Baseline (phase 3) | Container | ITB session |
|---|---|---|---|
| `itb/run-gazelle-sim.sh`: `helloGazelle` | SUCCESS | SUCCESS | `f50ea2cf-e46d-41a8-b1d0-6944f5b25b31` |
| `helloGazelleUnknownSequence` | FAILURE at setup | FAILURE | `6782ef1e-15fb-44c3-a8d1-c0f9ee596d24` |
| `iuaHcpTokenSelfTest` | SUCCESS | SUCCESS | `2a5f3d60-6e7a-43ff-a794-47b6232f8d46` |
| `itb/run-mcsd.sh`: seven sequences | 7 × SUCCESS | 7 × SUCCESS | `7476963a-ac34-49af-b124-5f062e5572a7`, `9d5534ad-d1ed-4592-ae20-783422c81012`, `ce8fb5ff-0b9a-48a2-9d9c-b37eceb7375b`, `94c2040d-7794-4fca-890b-a8c8c5b549dd`, `2d3ef3e4-0054-4682-8f5d-ad6c04908b95`, `bdf9c528-5e7d-4235-8750-e480fdc2f878`, `adc232d5-eed0-4b24-a95d-5aba4c9cd779` |
| the run against the stub without `traceparent` | FAILURE | FAILURE | `84cb50bc-ae02-4c66-a4d4-333de4fa0b3d` |
| `itb/run-iua-person.sh` (delegated) | SUCCESS | SUCCESS; acknowledged at `POST /interactions/4284a45c-216a-439e-884a-d22018fcabde` | `13fdd7ab-129b-4634-a6b6-1fce6a27152d` |
| `SKIP=1 itb/run-iua-person.sh` | SUCCESS | SUCCESS | `df599487-ad80-4514-9342-38e9e272c32e` |
| `itb/run-timeout.sh` | FAILURE, (B) not resumed, nothing pending | FAILURE at the stop step, about 6 s after the start call; pending while it ran; no resume step; nothing pending afterwards | `faeb23ce-55ad-4cfc-b900-bdf2d5e53616` |

The container's log for the run: 14 `initiate`, 14 `finalize`, 12 reports received, all bound to
`SimulationReportDTO`, 13 `notifyForMessage` answered `204` by ITB, no `WARN`, no `ERROR`. Its 31 calls were all
rewritten and logged with both addresses:

| Calls | Address in the request | Called at |
|---|---|---|
| 13 | `http://localhost:8080/itbsrv/api/gitb/notifyForMessage` (ITB's `Gitb-Reply-To`) | `http://host.docker.internal:8080/…` |
| 2 + 1 | `http://127.0.0.1:8081/simulation/v1/simulations…` setup, and resume | `http://host.docker.internal:8081/…` |
| 4 + 3 | `http://127.0.0.1:8102/…` setup, and resume | `http://host.docker.internal:8102/…` |
| 8 | `http://127.0.0.1:8648/mcsd-simulator/…` setup | `http://host.docker.internal:8648/…` |

The callback in each setup stayed `http://127.0.0.1:8162/simulation/v1/report?session=<id>`, and the twelve
reports arrived there. After the run the store directory in the container was empty: every session was finalized.

### The restart run (task 7.2, 21:28:11 to 21:28:20)

`BRIDGE_CONTAINER=gazelle-itb-bridge-acceptance-bridge-1 GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162
itb/run-restart.sh`, with `GazelleSimAdapter` at the container: **exit `0`, SUCCESS.**

| | |
|---|---|
| ITB session | `153987a6-71f5-4b0f-b73b-362a40f73e79`, SUCCESS, seven steps, `ch-iua HCP Token Request - PASSED - coverage 54: graded 21, SKIPPED 0, MANUAL 5, owned by other sequences 28`; `iua-client.py all` exit 0 |
| Interaction listed before the restart | `f9697e45-358f-4baa-b06d-382b3253ada6` |
| Interaction listed after the restart | `f9697e45-358f-4baa-b06d-382b3253ada6`, the same |
| Other containers | every one with the start time it had before; only `gazelle-itb-bridge-acceptance-bridge-1` has a new one |

The container's log (UTC):

```
20:28:11,773 receive (interaction) 8608f0cf-… callId=cef6bdca-…: interaction f9697e45-… (acknowledge) pending for ITB session 153987a6-…
20:28:12,829 gazelle-itb-bridge stopped in 0.022s
20:28:13,711 session 8608f0cf-… loaded: 0 waiting receive(s), 0 buffered report(s), 1 pending interaction(s)
20:28:13,711 session store /var/lib/gazelle-itb-bridge: 1 session(s) loaded
20:28:13,765 gazelle-itb-bridge 0.1.0-SNAPSHOT … started in 0.423s. Listening on: http://0.0.0.0:8161
20:28:14,510 interaction f9697e45-… (acknowledge) of 8608f0cf-… completed with []
20:28:15,147 notifyForMessage 8608f0cf-… callId=cef6bdca-… result=SUCCESS -> HTTP 204
20:28:19,408 notifyForMessage 8608f0cf-… callId=8361ce9f-… result=SUCCESS -> HTTP 204
20:28:19,955 finalize 8608f0cf-…
```

ITB made no call to the bridge between the `receive` and the completion, and took the notification for the
`callId` of before the restart.

**Against a container without a store** (`gazelle-itb-bridge-nostore`, the same compose file with
`BRIDGE_STORE_DIR` empty through an override file outside the repository, on 8163; it logged *sessions are in
memory*): `run-restart.sh` **exited `1`** and said *The interaction is gone after the restart:
97ff754a-508c-46af-aa55-8e73d7b1e3bc was pending before it, none is after it.* It stopped ITB's session
`0fa2ff46-6b08-407e-9195-34dbb9974811` (result UNDEFINED, ended). The container was removed with its volume and
network (`down -v`); 8163 was free.

Also run: `itb/run-restart.sh` without `BRIDGE_CONTAINER` exits `2` with the usage and calls nothing; with a name
no running container has, `2`; with `SKIP_IUA=1`, *skipped …* and `0`.

### The UI walkthrough (task 7.3): a driver step, not run

Not run by the apply. For the driver, with the vendor's password in the environment of each `node` command only:

```bash
COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance BRIDGE_PORT=8162 docker compose -f itb/docker-compose.bridge.yml up -d --build
itb/use-adapter.sh http://127.0.0.1:8162
ITB_VENDOR_PASSWORD=... node itb/ui/mcsd.mjs
ITB_VENDOR_PASSWORD=... node itb/ui/iua-person.mjs
itb/use-adapter.sh bridge
COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance docker compose -f itb/docker-compose.bridge.yml down -v
```

Expected as in phase 3: both exit `0`, SUCCESS with `ITI-130 - PASSED`, and SUCCESS with (B)'s sequence PASSED;
screenshots in `itb/out/ui/`; `docker logs gazelle-itb-bridge-acceptance-bridge-1` shows the two sessions with
rewritten addresses, and the jar's log does not grow. The acceptance container of this record was removed in task
7.5, so the first command makes it again from the image that is still local.

### The tokens against a real ITB (task 7.4, throwaway instance, about 21:29 to 21:33)

`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-throwaway ITB_UI_PORT=9100 ITB_SRV_PORT=8180`, `docker compose -f
itb/docker-compose.yml up -d`, `itb/setup-itb.sh`: every call `200`. A bridge container
(`gazelle-itb-bridge-tokens`, 8163) with both tokens, each 64 hexadecimal characters from `openssl rand`.

| Step | Result |
|---|---|
| The container without a token in the request | `GET /q/health/ready` `200`; `GET /getModuleDefinition` `401` |
| `GazelleSimAdapter` registered as a test service: type messaging, API REST, header `Authorization`, value `Bearer <messaging token>`, with the call ITB's user interface makes (`POST /api/domains/1/services`, form fields, an administrator's session) | `200`; the parameter keeps its name and value and is flagged a test service; ITB stores the header value of 71 characters as 108 |
| `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` without `BRIDGE_MESSAGING_TOKEN` in the script's environment | exit `2`, before any call to ITB: *The adapter … refused GET /getModuleDefinition (401): it runs with a messaging token. Set BRIDGE_MESSAGING_TOKEN …* |
| the same with `BRIDGE_MESSAGING_TOKEN` | **SUCCESS**, five steps, `LOG to console. - PASSED` (ITB session `3b35e683-953c-426e-af6a-ca61904a4c78`). The container's log: `initiate`, setup, resume, the report (841 bytes, PASSED: the callback carries no token), `notifyForMessage` to `http://host.docker.internal:8180/…` `204`, `finalize`; no refusal for any of ITB's calls |
| The header removed from the registration (`POST /api/domains/1/services/1` without the header fields: `200`, the header columns `NULL`), then the same run | the script exits `1`: ITB gave its start call no answer (*Empty reply from server*, about 75 s later). The container's log: `POST /initiate refused: 401, no valid bearer token`. ITB's test engine: `Remote service returned non-success status code: 401` at `RemoteMessagingModuleRestClient.initiate`; `gitb-ui`: *Configuration failure of test session [a10dc806-38a3-4455-b24d-4141178eb11b]* |
| `GET /interactions` on the container | without a token `401`; with the interactions token `200` and `[]`; with the messaging token `401` |
| The tokens in the container's log, in `itb/out/`, in the repository | none (`grep` with the values read from their files) |

Removed: the token container and the throwaway instance, each with `down -v` for its own project; no container,
volume or network of either left; 9100, 8180 and 8163 free; the other containers with their earlier start times.

How the administrator's session was made, for whoever repeats it: the one-time password of `admin@itb` from the
log of the throwaway `gitb-ui`, replaced with a generated one by `POST /api/oauth/replacePassword` (form fields
`email`, `password`, `old_password`), which answers with the access token the user interface sends as a bearer
token. Password and access token were in the work directory only.

**The person's run with an interactions token** (requirement *The scripts send the tokens when they are set*),
against the running ITB and a jar of this change on 8163 started with `BRIDGE_INTERACTIONS_TOKEN`:

| Run | Result |
|---|---|
| `itb/run-iua-person.sh` without the variable | exit `2`, before a session is started: *The adapter … refused GET /interactions (401): it runs with an interactions token. Set BRIDGE_INTERACTIONS_TOKEN …* |
| with `BRIDGE_INTERACTIONS_TOKEN` | exit `0`, SUCCESS (`a1129c07-fecc-43ff-acd8-020e10461c2d`), acknowledged at `POST /interactions/a5406283-59cd-4934-b3b1-9e4dd1f1bb3d`; the token is in no line of the output and in no file of `itb/out/` |

**The Python reference adapter with both variables set** (`itb/run-net.sh python-tokens python`), twice:

- The first run (21:34:46) exited `1`: of its fourteen sessions one differed, `mcsdDirectory [Transaction Bundle]`
  (`0e2449b5-21c0-4e90-8bf7-6189d6d6ba78`): ITB ended its step *Wait for the simulator's report* after thirty
  seconds with `Unexpected error`, `HTTP connect timed out`. That is ITB's own call to the adapter on 8160, a call
  the scripts and their variables have no part in. The cause was not looked into.
- The second run (21:36:55) exited `0`, and its summary is identical to `net-python.txt` and to
  `net-container.txt` (`diff` prints nothing): the Python adapter ignores the header.

Without the variables the scripts' requests are the ones of before: the `curl --trace-ascii` of
`GET /getModuleDefinition` and of `GET /interactions?itbSession=x` against the jar on 8161, with the command of
the scripts before this change and through the new helper, are byte for byte the same.

### Back to the jar (task 7.5, 21:33:43, and again at the end)

`itb/use-adapter.sh bridge` (`200`), read back: `http://host.docker.internal:8161`. `TEST_CASES=helloGazelle
itb/run-gazelle-sim.sh`: SUCCESS through the jar (`dba3bfb1-370d-4fbb-821a-bef22cd16d95`; the jar's log grew from
107 to 114 lines, the Python adapter's stayed at 380), and once more after the last run of this record
(`defbb132-b783-46f0-bb6e-5cd155c31591`, 114 to 121). `COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance docker
compose -f itb/docker-compose.bridge.yml down -v` removed the container, its volume and its network.

### What the runs settled

Items [design.md](openspec/changes/archive/2026-11-29-add-container/design.md) marked as an estimate or an inference, and what
differed from it:

- **The rewrite works end to end** (D3, risk 1). All three simulators of the net took setup and resume addressed
  to `Host: host.docker.internal:<port>`, ITB took `notifyForMessage` there, and the summary is the jar's.
- **`/q` does not collide with the messaging service at `/`** (D2): both answer in one application; `HealthTest`
  and every run above.
- **Delayed notifications run after `shutdown()`** (D6): `NotifierStopTest`, and a jar that got `SIGTERM` right
  after a completion was answered `200`, half a second before the notification was due: a listener in the place
  of ITB received `POST …/notifyForMessage` 0.5 s later, then the process exited with 143.
- **A pending interaction survives a restart and ITB notices nothing** (D5, an inference from phase 2): the
  restart run.
- **An empty token variable is no token** (D7): the compose file passes `BRIDGE_INTERACTIONS_TOKEN=` and
  `BRIDGE_MESSAGING_TOKEN=`, and the whole net ran through that container.
- **A simulator's callback needs no credentials** (D7, an inference): with both tokens set, Hello Gazelle's report
  was taken.
- **Differs: ITB answers `notifyForMessage` with `204`**, not `200` as task 7.2 words it. It did in every phase.
- **Differs: a refused `initiate` is not a failed session in ITB.** The design expected *the session fails*. ITB
  logs a configuration failure, never records the session, and leaves its REST start call without an answer; the
  refusal is visible in the bridge's log and in the test engine's. A wrong or missing header on a hosted ITB will
  therefore look like ITB hanging, not like a red test.
- **Differs: a buffered report is stored as the report's text**, which for a JSON object is the body re-indented,
  not the bytes received (D5). Read again at start it gives the same report and the same TAR
  (`FileSessionStoreTest`, also for a body that is not JSON), and the report already holds this text and no other.
- **Differs: `Http` is a singleton without a client proxy** (was application scoped), so that the notifier can
  still post while the application's beans are destroyed.
- **Addition: the scripts ask `GET /interactions` once before they start a session** (`require_interactions`, in
  `run-iua-person.sh` when it delegates and in `run-timeout.sh`), so that a missing token ends the script before
  ITB is called. It is one more request per run, the same bytes as the listing that follows.
- **Addition: an unreadable store directory** (it cannot be created or listed at start) is treated as a failed
  write: logged, sessions in memory, not ready until a write succeeds.
- The compose project has a default network besides its container and volume; `down -v` removes all three. The
  image also declares the base image's ports 8080 and 8443 as exposed; nothing listens on them.
- ITB's test-service registration can be changed with the user interface's update call, and leaving the header
  fields out clears the header. `itb/use-adapter.sh` was not run against a registered service here (the design
  did).
- Not settled: Linux (D3), and what ITB's health monitoring of a registered test service calls (D2).

### Tests without ITB

`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`: 345 test executions in 28
classes, all green (219 in 17 after phase 3), and the same without the property. New, 126:

| Class | Tests | |
|---|---|---|
| `LoopbackHostTest`, and one in `SetupTest` | 8 + 1 | setup, resume and `notifyForMessage` arrive at the stubs with the configured host in `Host` for `127.0.0.1` and `[::1]`; the callback URL and a loopback simulation parameter are passed on unchanged; the rewrite itself for the three loopback hosts, another host and no setting |
| `HealthTest` | 3 | live and ready `UP` with sessions in memory, with no ITB and no simulator asked; the root path is still the messaging service |
| `FileSessionStoreContractTest` | 49 | every test of `InMemorySessionStoreTest`, the two races included, against the store on disk; after each, a store opened on the same directory lists the same interactions and no temporary file is left |
| `FileSessionStoreTest` | 38 | the scenarios of the session-persistence spec on a temporary directory: write and reload of an interaction, a waiting receive, a buffered report (the same TAR), the order of arrival; nothing on disk after `finalize`; a completed interaction gone; completed twice at once (20 repetitions); a cut-off file, another version, a file that names another session, a file of another name; a session of eight days ago; a directory made read-only (served from memory, not ready, ready after the next write); modes 700 and 600 |
| `StoreOnDiskTest` | 7 | a restart in one test, over HTTP: the store bean destroyed and made again from the directory; an interaction, a waiting receive and a buffered report after it; `finalize`; readiness `503` and `200` around a failed write |
| `NotifierStopTest` | 2 | what is scheduled is sent before the notifier stops |
| `AuthenticationTest` and four classes with other profiles | 12 + 6 | every scenario of the api-authentication spec, with tokens generated per run: both tokens, one, the other, none, empty values; a refusal has no effect and is logged with its path and without a token |

`StoreOnDiskTest`'s restart tests were also run with the store directory taken out of the profile: both failed,
*the interaction is listed after the restart ==> expected: <1> but was: <0>*.

Started jars of this build, each on 8163 and stopped by its PID: live and ready answered as the README says;
with an interactions token the documented `curl` got `200` with the token and `401` with `WWW-Authenticate:
Bearer` without it, and the log had the refusal and not the token.

`itb/check-public.sh` exits `0` on the tree and on the commits not pushed.

### The state everything was left in

- `GazelleSimAdapter` of the running ITB: `http://host.docker.internal:8161`, read from the table.
- The jar on `127.0.0.1:8161`, PID 67260, and the Python adapter on 8160, PID 67612: running, never restarted.
  ITB (project `itb`), the simulators and every other container: running, with the start times they had before.
- 8162, 8163, 8164, 9100 and 8180 are free. No container, volume or network of this change is left. The image
  `ghcr.io/ahdis/gazelle-itb-bridge:0.1.0-SNAPSHOT` is in the local Docker only; nothing was pushed.
- The `/tmp` work directories with the generated tokens and the throwaway administrator's password are removed.
- Whether the container takes over 8161 from the jar is the driver's decision (design.md, Migration Plan); the
  jar that runs there is still the build of phase 3, without this change.
- The change is not archived.

### Driver verification (2026-11-29)

Run again by the driver, on this repository at `1b72d5e`:

- `mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`: exit `0`, 345 tests, none
  failed or skipped. `itb/check-public.sh` exit `0`; the commits since the proposal hold no token, password or home
  path.
- A fresh container on 8162 (`COMPOSE_PROJECT_NAME=gazelle-itb-bridge-acceptance BRIDGE_PORT=8162 docker compose -f
  itb/docker-compose.bridge.yml up -d --build`), ready `UP`.
- `itb/run-net.sh driver4 http://127.0.0.1:8162`: exit `0`; `out/net-driver4.txt` is identical to
  `out/net-python.txt` and `out/net-bridge.txt`. The jar's log did not grow.
- `BRIDGE_CONTAINER=gazelle-itb-bridge-acceptance-bridge-1 GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162
  itb/run-restart.sh`: exit `0`, all seven steps SUCCESS; interaction `1f3ad3cb-b8e5-42f8-9757-16de1f9aee33`
  listed before and after the restart; the container's log shows the session loaded with one pending interaction.
- **Task 7.3, the UI walkthrough through the container**, with the vendor's password in the environment of the
  `node` command only: `itb/ui/mcsd.mjs` exit `0`, SUCCESS (`47db1145-4c7b-489f-bedb-067e3d96f201`, ITI-130
  PASSED); `itb/ui/iua-person.mjs` exit `0`, SUCCESS (`e3984c7a-8072-4fa7-8c8b-5d942e693db9`, PASSED, coverage
  54). Both sessions are in the container's log; the jar's log did not grow; the password is in no file of the
  repository.
- `itb/use-adapter.sh bridge`, the acceptance container removed with `down -v`, `helloGazelle` SUCCESS.

**The switch, decided by the user at review:** the jar (PID 67260) was stopped by its PID, and
`docker compose -f itb/docker-compose.bridge.yml up -d` started `gazelle-itb-bridge-adapter-bridge-1` on
`127.0.0.1:8161` (`restart: unless-stopped`, volume `gazelle-itb-bridge-adapter_sessions`).
`TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` through it: SUCCESS (`ca8522af-80ab-4f3a-954f-92b392cd3789`), with
the rewritten addresses in its log. `GazelleSimAdapter` stays `http://host.docker.internal:8161`.

## add-progress-events (phase 5), 2026-12-01

A simulator's progress in ITB's session log (change `add-progress-events`,
[design.md](openspec/changes/archive/2026-12-01-add-progress-events/design.md)). Times are local (UTC+1). No password and no token is
in this section; none was used.

**What is the driver's, and not ticked in `tasks.md`:** everything that needs ch-iua's (B) with its own change
(tasks 5.4 to 5.6) and the UI walkthrough, which needs the vendor's password (task 5.7), with the clean-up after
them (task 5.8). (B) was the build of before throughout this record: its sequence checksum read `0x6F17EA37` before
and after, and none of its nine sequences declared `progress_url`. The commands are
[below](#the-driver-steps-tasks-54-to-58).

### What ran

| | |
|---|---|
| ITB | the running 1.30.0 on 9000 and 8080 (compose project `itb`): no `docker compose` on it, not restarted; its parameter `GazelleSimAdapter` changed through `itb/use-adapter.sh` only (`run-net.sh` calls it) and read from `gitb.domainparameters` with a `SELECT` |
| Bridge under test | the jar of this change, the tree of commit `f702188`, on `127.0.0.1:8162` (`java -Dquarkus.http.port=8162 -jar quarkus-run.jar`), PID 76186, 17:47:46 to 17:58, stopped by its PID |
| ITB's adapter | the container `gazelle-itb-bridge-adapter-bridge-1` on 8161, the build of phase 4 without this change: healthy before and after, not stopped, rebuilt or restarted |
| Simulators that ran already | ch-iua (B) on 8102 with the ch-oidc realm on 8091; Gazelle mCSD on 8648 with the Directory stub on 8649. Read and used, none restarted |
| Started by this change, and stopped by PID at the end | Hello Gazelle on 8081 (an existing build of `ru-simulation-api` at `e48b88f`, the command of `itb/README.md`), the Directory stub without `traceparent` on 8659 (`itb/simulators/mcsd-directory-sut.py 8659 --no-traceparent`), and the Python reference adapter on 8160 (its repository at `4b7b4bb`, unchanged). None of the three was running at 17:40 |

### Preconditions (task 5.1)

| Simulator | `GET /simulation/v1/sequences/checksum` | Sequences that declare `progress_url` |
|---|---|---|
| Hello Gazelle, 8081 | `0x56BCAE53` | none: one sequence, `Hello Gazelle`, with the one parameter `message` and the simulated role `Hello Gazelle simulator` |
| ch-iua (B), 8102 | `0x6F17EA37`, the value design D2 recorded | none of 9 |
| Gazelle mCSD, 8648 | `0x131B29AA` | none of 11 |

The Python adapter answered `GET /getModuleDefinition` with `200`. The design's estimate that Hello Gazelle does
not declare the parameter is hereby verified.

### Stage 1, through the jar (task 5.2)

`itb/run-net.sh progress http://127.0.0.1:8162`, 17:49:11 to 17:50:28: exit `0`, every script exited `0`,
`itb/out/net-progress.txt` has 98 lines, and `diff` against the baselines of 2026-11-28, `net-bridge.txt` and
`net-python.txt`, prints nothing. Run again as `progress-b`, 17:56:29 to 17:57:46: the same.

The jar's log for the first run: 14 `sequence lookup` lines for 14 `send setup` lines and 4 resumes, so one lookup
per setup and none for a resume; each lookup answered `200`; the decision per sequence was *does not declare
progress_url* (Hello Gazelle once, (B)'s *HCP Token Request* four times, eight mCSD sequences) or *not listed*
(`No Such Sequence`, the setup the simulator then refuses with `500`, as before); `progress offered`: 0 lines; no
`/log` was sent.

### Through the Python adapter (task 5.3)

Three runs, because the first two failed, and not in the same place:

| Run | Time | Result |
|---|---|---|
| `itb/run-net.sh python` | 17:50:35 to 17:52:02 | exit `1`: `run-timeout.sh`, session `289292ba-ea19-4fad-8b36-fa756e1e6acd`, UNDEFINED after 15 s. The adapter's log has the session's `initiate` at the start and its `finalize` 15 s later and no `send` between them: ITB did not send the setup |
| `run-timeout.sh` alone, three times | after it | `ok` each time, the session ended after about 7 s |
| `itb/run-net.sh python2 python` | 17:52:50 to 17:54:41 | exit `1`: `run-mcsd.sh` printed `curl: (52) Empty reply from server` and *ITB did not start a session*: ITB's REST API closed the connection of `POST /tests/start`. Every other script exited `0` |
| `itb/run-net.sh python3 python` | 17:54:54 to 17:56:11 | exit `0`, 98 lines, identical to the baseline `net-python.txt` and to `net-progress.txt` |

Both failures are between ITB and its caller or its adapter; the bridge under test was not part of these runs and
the Python adapter is unchanged. They are recorded because they happened: the running ITB was not steady in these
minutes, and a failed run of the driver's is worth one repetition before it is read as a finding. The first of the
runs overwrote the baseline `itb/out/net-python.txt`; it was put back from a copy taken before, and the two failed
summaries are `net-python-rerun1.txt` and `net-python2.txt` (`itb/out/` is not tracked).

### The person's run can require progress (task 5.5, the part without (B)'s change)

Through the jar, `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162`, ITB's parameter at 8162:

- **`EXPECT_PROGRESS=1 itb/run-iua-person.sh` against today's (B)**, which sends no event: the test case ended
  `ok … SUCCESS, expected SUCCESS` (`aaa64521-d342-465a-a5c5-011be81adae8`), then `progress entries in the session
  log: 0`, *NOT as expected: the session log has no progress entry*, exit `1`. That is the scenario "Through an
  adapter that forwards none", reached here with a simulator that sends none.
- **The same, with three events posted by hand** with `curl` to the session's progress URL while (B) waited for
  the client (the bridge session id taken from the jar's log; this stands in for a simulator and is not (B)): the
  posts were answered `204 204 204`, a fourth with the level `DEBUG` `400`. The test case ended SUCCESS
  (`11a8388a-ce26-4e02-83c3-011a0e4838b5`), although the events had the levels `WARNING` and `ERROR` and the result
  `FAIL`; the script exited `0` and printed what ITB's session log holds, read back over ITB's REST API:

  ```
  progress entries in the session log: 3
    progress: [simulator] step one - posted by hand: first
    progress: [simulator] step one - r-1 FAIL - posted by hand: second with a line break
    progress: [simulator] step two - posted by hand: third
  ```

  The jar's log has the same three, in the same order: `progress 3ceb702a-… #1 INFO -> HTTP 204`, `#2 WARNING ->
  HTTP 204`, `#3 ERROR -> HTTP 204`. The second message was posted with a line feed in it and is one line in ITB.
  The label is `simulator` because (B)'s sequence did not declare the parameter, so no label was taken from it. A
  post after the session had ended was answered `404`.
- Without the variable the script is the one of the net, which ran it four times in the two runs above.

So ITB 1.30.0 takes `/log` with the bridge's own session id and shows the entry in the session's log, which is
what design D5 found with a throwaway service and is now seen with the bridge itself.

### What was not run

- Nothing against a (B) that declares `progress_url`: the label from (B)'s role, (B)'s own events, their number
  against the jar's `progress … #<n>` lines, and stage 2 of the net (tasks 5.4 to 5.6).
- `ITB_UI_PROGRESS=1 node itb/ui/iua-person.mjs` (task 5.7): no vendor password was in the environment. The check
  is written against ITB 1.30.0's frontend as served by the running instance (the button *View log*, the dialog
  `app-session-log-modal`, whose text is read from its editor) and has **not been run once**: `node --check` passes,
  and that is all that is known of it. Without `ITB_UI_PROGRESS` the script takes the path it took before.
- The container image was not built from this change, and ITB's adapter on 8161 was not updated.

### Tests without ITB

`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`: exit `0`, **422 tests** (345
before this change), none failed or skipped. The 345 of before pass unchanged: the stub simulator answers the new
lookup apart from the requests it records, so no existing assertion was touched. New: `ProgressOptInTest` (13),
`ProgressDisabledTest` (3), `ProgressEndpointTest` (13), `ProgressForwardingTest` (12), `ProgressCapTest` (2), the
unit tests `ProgressEventTest` (9), `ProgressLookupDecideTest` (8), `ProgressForwarderTest` (9) and `StubItbTest`
(2), and additions to `StoreOnDiskTest` (1), `AuthenticationTest` (2) and `LoopbackHostTest` (3).

"Byte for byte" (requirement *A setup without progress is the setup of before*) is shown by two test classes that
compare the body the stub simulator received with one constant: `ProgressOptInTest`, progress enabled and a
sequence list without the parameter, and `ProgressDisabledTest`, `bridge.progress.enabled=false`.

### The state everything was left in

- `GazelleSimAdapter` of the running ITB: `http://host.docker.internal:8161`, set with `itb/use-adapter.sh bridge`
  at 17:58 and read from the table; `iuaHcpTokenSelfTest` then ran through the container, SUCCESS
  (`8e9d78cd-097c-4d6d-ac2e-dfb7e0115497`).
- The container on 8161, ITB, (B), the realm, mCSD and the stub on 8649: running as before.
- 8162, 8081, 8160 and 8659 are free again: the jar (PID 76186), Hello Gazelle (76306), the Python adapter (76308)
  and the second Directory stub (76408) were stopped by their PIDs. **The net needs the last three**, so the driver
  starts them again for stage 2.
- One request of this session that was not meant: a `POST /api/rest/configure/domain` without a key and without a
  body, at about 17:48. The parameter read `http://host.docker.internal:8161` before and after it.
- The change is not archived, and nothing was pushed.

### The driver steps (tasks 5.4 to 5.8)

After ch-iua's change is applied and (B) restarted, with Hello Gazelle, the Python adapter and the stub on 8659
started, from this repository's directory:

```bash
# task 5.4: (B)'s checksum next to 0x6F17EA37, and which sequences declare the parameter
curl -s http://127.0.0.1:8102/simulation/v1/sequences/checksum
curl -s http://127.0.0.1:8102/simulation/v1/sequences | python3 -c '
import sys, json
for s in json.load(sys.stdin):
    print(s["id"], [p["type"] for p in s.get("supportedParameters", []) if p["name"] == "progress_url"])'

# the bridge under test: the jar of this change on 8162; note its PID
mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install
(cd target/quarkus-app && java -Dquarkus.http.port=8162 -jar quarkus-run.jar > ../../itb/out/jar-8162.log 2>&1 &)

# task 5.5: SUCCESS, at least one [ch-iua-authorization-server] entry, as many as the jar's "progress ... #<n>" lines
itb/use-adapter.sh http://127.0.0.1:8162
GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162 EXPECT_PROGRESS=1 itb/run-iua-person.sh
grep -c ' progress .* -> HTTP 204' itb/out/jar-8162.log

# task 5.6: stage 2 of the net; all three diffs print nothing
itb/run-net.sh progress2 http://127.0.0.1:8162
itb/run-net.sh python
diff itb/out/net-progress2.txt itb/out/net-python.txt
diff itb/out/net-progress2.txt itb/out/net-progress.txt

# task 5.7: the walkthrough with the log open; the step names are (B)'s, in the client's order
itb/use-adapter.sh http://127.0.0.1:8162
ITB_VENDOR_PASSWORD=... ITB_UI_PROGRESS=1 ITB_UI_PROGRESS_STEPS="<step>,<step>" node itb/ui/iua-person.mjs

# task 5.8: stop the jar by its PID, then
itb/use-adapter.sh bridge
```

A summary line that differs between `net-progress2.txt` and `net-python.txt` is a finding about (B), whose report
would then depend on `progress_url`; it is not to be filtered away. In the count of task 5.5, an event that (B)
posts after ITB's `finalize` is answered `404` by the bridge and is in neither number, and one that the bridge
forwards after ITB ended the session is answered `403` by ITB: it is a `WARN` line of the jar and not an entry.

Docs outside this repository that this change makes out of date are listed in
[proposal.md](openspec/changes/archive/2026-12-01-add-progress-events/proposal.md), *Impact*: the workspace's `AGENTS.md`,
`gazelle-itb-bridge-plan.md` and `DEVELOPING.md` (the interface now has its durable home in the capability
`progress-events`, requirement *The interface a simulator implements*), and the private tutorial repository.


### Driver steps (tasks 5.4 to 5.8), 2026-12-01

Run by the driver on this repository at `f5c58d3` plus the fix below, with ch-iua-simulator at `1cccbf5`.

- **Builds.** ch-iua: `as-core` installed, `authorization-server-simulator` 411 tests (6 skipped), the catalogue check
  green. This repository: 422 tests, none failed or skipped.
- **(B) restarted (5.4).** The (B) the driver had started that morning was stopped by its PID and started again from
  the new build. Its checksum is `0x9F6B7B48` (was `0x6F17EA37`), and all nine sequences declare `progress_url`. The
  container `gazelle-itb-bridge-adapter-bridge-1` was rebuilt from this change (`docker compose -f
  itb/docker-compose.bridge.yml up -d --build`) and holds 8161; `GazelleSimAdapter` stayed
  `http://host.docker.internal:8161`.
- **5.5** `EXPECT_PROGRESS=1 itb/run-iua-person.sh` through the container: SUCCESS, 21 PASSED, and nine progress
  entries in the session log in the order of the client's steps: the wait, metadata, the basic token request, the
  JWK Set, the extended token request, "grading in 2 s", the JWK Set, "Run ended: completed", and "Graded 21 checks:
  21 PASS, 0 FAIL". The grading entry arrived before ITB's `finalize` with (B)'s `progress.flush` at `0s`.
- **5.6** Stage 2 of the net, with Hello Gazelle on 8081, the stub on 8659 and the Python adapter on 8160 started by
  the driver for it and stopped by their PIDs afterwards: `itb/run-net.sh progress-bridge bridge` and
  `itb/run-net.sh progress-python python` both exit `0`; the two summaries (98 lines) are identical to each other
  and to `net-bridge.txt` of 2026-11-28.
- **5.7** `ITB_UI_PROGRESS=1 ITB_UI_PROGRESS_STEPS="metadata request,basic token request,extended token
  request,grading" node itb/ui/iua-person.mjs`, the vendor's password in the command's environment only: with *View
  log* open, the entries grew from 1 to 7 to 9 while the session ran; the four steps came in the order given;
  SUCCESS. The first run found a bug: `closeLog` clicked the last button of the dialog's footer, which is
  *Download*, so the dialog stayed open and the next click timed out. Fixed (the button named *Close*); the second
  run passed.
- **5.8** 8081, 8659 and 8160 free again; (B), the realm, mCSD and its stub on 8649, ITB and the container running.

## add-test-cases-more-simulators, 2026-12-01

Four more simulators as ITB test cases (change `add-test-cases-more-simulators`,
[design.md](openspec/changes/add-test-cases-more-simulators/design.md)). Times are local (UTC+1); ITB's own log is in
UTC. Baseline next to each result: `itb/out/net-progress-bridge.txt` of 2026-12-01 (98 lines, five scripts). No
password and no token is in this section. The realm's synthetic test password was given as `OIDC_TEST_PASSWORD` in
the environment of single commands.

**What is the driver's, and not ticked in `tasks.md`:** the facade part (tasks 4.3 to 4.5: the realm stayed in the
default mode throughout), the UI walkthrough in a browser (5.1 to 5.4: no vendor password at apply),
`EXPECT_PROGRESS=1` and 5.3 against simulators that declare `progress_url` (none of the four did), and the decision
on the one difference between the adapters (3.8). The commands are [below](#driver-steps).

### What ran

| Service | Port | Started by | State afterwards |
|---|---|---|---|
| ITB 1.30.0, the bridge's container, ch-iua (B), the ch-oidc realm (default mode), mCSD, the Directory stub | 9000, 8161, 8102/8112, 8091, 8648, 8649 | not this apply | running as before; the container's start time is `2026-12-01T17:06:58Z` before and after |
| ch-iua client simulator (C), build of 13 November, checksum `0x2531DD5C` | 8103 | this apply, 18:59, `java -jar client-simulator/target/quarkus-app/quarkus-run.jar` | stopped by PID 1349 |
| ch-iua reference Authorization Server (A) | 8101 | this apply, `reference-as/start.sh --self-test` | stopped by PID 1364 |
| ch-iua resource-server checker (D), build of 14 November | 8104 | this apply, the jar from the repository's root | stopped by PID 1365 |
| ch-iua reference Resource Server | 8105 | this apply, `reference-rs/start.sh` | stopped by PID 1367 |
| ch-oidc RP simulator | 8092 | this apply, the jar | stopped by PID 1369 |
| Hello Gazelle | 8081 | this apply, the README's command | stopped by PID 7926 |
| the second Directory stub (`--no-traceparent`) | 8659 | this apply | stopped by PID 7927 |
| the Python reference adapter | 8160 | this apply, `gazelle-sim-adapter.py --port 8160` | stopped by PID 10365 |

All simulators ran from the builds that were there; nothing was built in their repositories. Two things this apply
did to shared services, both to be known:

- **(A)'s documented start updates a client of the shared realm.** `reference-as/start.sh` runs
  `realm-client.sh`, which answered `realm client ch-iua-reference-as updated` (Keycloak Admin API, no restart, no
  mode change). The realm's issuer read `http://127.0.0.1:8091/realms/ch-openid-connect` before and after.
- **A system property without a value blocked the shared system's sessions for about a minute** (task 6.1, about
  19:18): see [System properties](#system-properties-task-61).

### The sequences, read from the simulators (tasks 2.x)

`GET <simulator>/simulation/v1/sequences`, 2026-12-01 19:00:

| Simulator | Sequence | Parameters it lists | First simulated role | `progress_url` |
|---|---|---|---|---|
| (C), 19 sequences | *HCP Basic Token* | `metadata_url` (required), `self_test` (BOOLEAN), `resource` (required), `client_id`, `idp_issuer`, `idp_client_id`, `idp_redirect_uri`, `username`, `password`, `scope`, `gln`, `groups` | `ch-iua-authorization-client` | not declared |
| (D), 5 sequences | *Accepts Valid Tokens* | `base_url`, `issuer_name`, `fixture_loaded` (BOOLEAN), `key_wait_seconds`, `self_test` (BOOLEAN), `self_test_defects` | `ch-iua-authorization-client` (then `ch-iua-authorization-server`) | not declared |
| ch-oidc RP simulator, 3 sequences | *Authorization Code Flow* | `discovery_url`, `client_id`, `redirect_uri`, `username` (all required), `password`, `gln`, `self_test` (BOOLEAN), `login`, `hand_on_id_token` (BOOLEAN) | `ch-oidc-relying-party` | not declared |
| ch-oidc IdP simulator | *Authorization Code Flow* | not read: it was not started (facade part) | not read | not read |

Read again at 23:21: still not declared by any of the three; (B) declares it.

**Finding, task 2.1:** (C) refuses a setup of *HCP Basic Token* without `resource`: `setup: HTTP 400 Missing required
parameter : resource`, although its list shows a default for it. The design had it as a simulator default. The test
case now asks for it (default `http://127.0.0.1:8104/fhir`, which (A) accepts); spec delta, design D3 and task 2.1
say so. Two more things the first runs showed: a `request` with `required="true"` fails a REST session that gives
no input for it (`Required request elements were found that were not provided with corresponding inputs`), so no
request is marked required and the scripts give every asked value; and the booleans default to `false`, the
simulators' own default, not to the reference systems' `true`.

First runs over the REST API, each SUCCESS with five steps (the dialog, setup, resume, the report, the check):

| Test case | Session | Report items |
|---|---|---|
| `iuaAsHcpBasicToken` (`self_test` true; (C) logged `RunRequest[sequence=HCP Basic Token, selfTest=true, …]`) | `48fea833-2a32-4348-8b64-b7b0c1db9fa1` | `ch-iua HCP Basic Token - PASSED - coverage 152: graded 25, SKIPPED 0, MANUAL 9, owned by other sequences 118`; `validation ch-iua-authorization-server@477fa9f: PASSED` |
| `iuaRsAcceptsValidTokens` (8105, `reference`, fixture loaded) | `5ef117a8-a372-4f3e-bf81-9189008d4c48` | `ch-iua Accepts Valid Tokens - PASSED - coverage 52: graded 13, SKIPPED 0, MANUAL 11, owned by other sequences 28`; `validation ch-iua-resource-server@477fa9f: PASSED` |
| `oidcIdpCodeFlow` (the realm, `self_test` true) | `f8ab4a6d-fe5b-4fa4-9a12-64ee475856e9` | `ch-openid-connect Authorization Code Flow - PASSED - coverage 61: graded 35, SKIPPED 0, MANUAL 7, owned by other sequences 19`; `validation ch-oidc-identity-provider@477fa9f: PASSED` |

### Where the password is afterwards (task 2.4)

`oidcIdpCodeFlow` was run once with a random marker as the password (session
`59f46ea3-b849-4a34-af70-c85358c5bedc`; FAILURE, as a wrong password must), and the marker searched for:

| Place | Found |
|---|---|
| ITB `POST /tests/status` with logs and reports (the dialog step's report has a date and a result only) | no |
| the logs of `itb-srv` and `itb-ui` since the run | no |
| the bridge container's log since the run (it logs the setup's URL and answer, not its parameters) | no |
| the bridge's session store `/var/lib/gazelle-itb-bridge` (empty after the session; a session record holds no parameter) | no |
| the RP simulator's log | no |
| `itb/out/` and the output of `run-oidc-idp.sh` (a second marker run) | no |

Not searched: ITB's database, ITB's PDF or XML report export, and what ITB's user interface shows of the dialog
step (the request has `report="false"`; to be looked at with 5.2). The script gives the password to the start call
through the environment (`password@OIDC_TEST_PASSWORD`), so it is on no command line.

### What ITB reports when a system could not be graded (task 3.1)

Through the bridge, against `http://127.0.0.1:8109`, the same for both simulators: the session is **FAILURE**; the
dialog, setup and resume are SUCCESS; the report step is **UNDEFINED** with three items (the transaction
`… - UNDEFINED - coverage …` as WARNING, the validation FAILED as ERROR, `unexpected error: {"name":"NotGraded",…}`
as ERROR); the first failed step is the check, *Check that (C) reported PASSED* or *Check that (D) reported
PASSED*. Sessions `bc50eaea-c9c3-4b61-a0aa-c1a86d46eb5d` and `6784208d-47bd-4cb2-97a5-0ea662adb90e`. The scripts
expect exactly that.

### The scripts (tasks 3.2 to 3.6)

| Command | Exit | |
|---|---|---|
| `itb/run-iua-as.sh`, `itb/run-iua-rs.sh`, `OIDC_TEST_PASSWORD=… itb/run-oidc-idp.sh` | 0 | each result as expected |
| `EXPECT="iuaAsHcpBasicToken=FAILURE" NEGATIVE=0 itb/run-iua-as.sh`, the same for `run-iua-rs.sh` | 1 | `!!  … SUCCESS, expected FAILURE` |
| `itb/run-iua-as.sh` with (A) stopped, and with `IUA_AS_METADATA_URL` on 8109 | 2 | names the address and `IUA_AS_METADATA_URL` |
| `IUA_RS_BASE_URL=http://127.0.0.1:8109/fhir itb/run-iua-rs.sh` | 2 | names the address and `IUA_RS_BASE_URL` |
| `IUA_RS_CHECKER_URL=http://127.0.0.1:9104 itb/deploy-suite.sh`, then `itb/run-iua-rs.sh` with it | 0, 2 | `IuaRsChecker` was `…:9104`; the script checked that address; deployed with the default again |
| `itb/run-oidc-idp.sh` without `OIDC_TEST_PASSWORD` | 2 | names the variable |
| `itb/run-oidc-rp.sh` (the realm in the default mode) | 2 | `… is in the default mode … needs the facade mode`, with the command |
| `SKIP_IUA=1` / `SKIP_OIDC=1` on each new script | 0 | one `skipped` line per run |
| each of `run-iua-person.sh`, `run-timeout.sh`, `TEST_CASES=iuaHcpTokenSelfTest run-gazelle-sim.sh` with `OIDC_REALM_URL` on 8109 | 2 | names the realm's address; with `SKIP_IUA=1` none checks the realm |
| `EXPECT_PROGRESS=1` on `run-iua-as.sh`, `run-iua-rs.sh`, `run-oidc-idp.sh` | 1 | SUCCESS, then `progress entries in the session log: 0` and the message: none of the three simulators declares `progress_url` on 2026-12-01 |
| `EXPECT_PROGRESS=1 itb/run-iua-person.sh`, before and after `expect_progress` moved to `env.sh` | 0, 0 | the same 36 lines, ids and times aside; without the variable the same 26 |
| `REALM=both itb/run-net.sh x` | 2 | nothing ran |
| `SUMMARY_ONLY=1 itb/run-net.sh progress-bridge` | 0 | the summary of the old log is unchanged |
| `SKIP_IUA=1 SKIP_OIDC=1 itb/run-net.sh skipboth` | 0 | nine `skipped` lines, the Hello Gazelle and mCSD runs ran |
| `itb/deploy-suite.sh`, twice | 0 | eight parameter lines with 2xx each time; `ITB_SPECIFICATION=nope`: exit 1, nothing set |

### The default part through the bridge, twice, and through Python (tasks 3.7, 3.8)

| Run | When | Exit | Summary |
|---|---|---|---|
| `itb/run-net.sh bridge` | 19:10 | 0 | 143 lines |
| `itb/run-net.sh bridge-2 bridge` | 19:12 | 0 | identical to the first: `diff` prints nothing |
| `itb/run-net.sh python` | 19:15 | 0 | 141 of 143 lines identical |
| `itb/run-net.sh bridge`, `itb/run-net.sh python` again at the end (after the `options` attribute of the dialogs was corrected) | 23:25, 23:27 | 0, 0 | the bridge's identical to 19:10; the same two lines differ |

The first 97 lines of the bridge's summary, the five scripts of before, are those of
`itb/out/net-progress-bridge.txt`. No line of a new run carries a port, key id or other value of the run.

**The two adapters differ in two lines, both the same item** (lines 114 and 132, the `unexpected error` of the two
"nothing listens" runs):

```
bridge:  ERROR   unexpected error: {"name":"NotGraded","message":"not graded: …
python:  ERROR   unexpected error: {"name": "NotGraded", "message": "not graded: …
```

The bridge serialises the error without spaces, the Python adapter with `json.dumps`' separators; both cut after
300 characters. No earlier run of the net had an unexpected error in a report (Hello Gazelle's unknown sequence
fails at setup), so this difference is older than this change and was found by it. `simulation-messaging` only
requires that the item starts with `unexpected error:` and carries the error, which both do. Nothing was changed
for it: not `src/main` (out of this change's scope), not the Python adapter, not the summary filter (task 3.7:
never for a result). **Task 3.8 is open.** The choices: make the bridge write the JSON as the reference does (one
line in `ReportMapper`, a change of its own), or name the difference as deliberate in `itb/README.md`.

After each `python` run `itb/use-adapter.sh bridge` answered `GazelleSimAdapter = http://host.docker.internal:8161`.

### The facade part (tasks 4.1 to 4.5)

`oidcRpCodeFlowPerson` is in the suite and deployed, and `TestSuiteTest` checks it (its three ways to run, its
three parameters, `timeoutSeconds` 420). `run-oidc-rp.sh` was run in the default mode (exit 2) and with
`SKIP_OIDC=1`. **Nothing of it ran against the IdP simulator:** the realm's mode is the driver's to switch, so
4.3 is open, with it D6's inference that the discovery on 8091 names the facade's issuer, the sequence's
parameters and first simulated role, and the comparison of the two adapters for this part. 4.5's text is in
`itb/README.md`, marked as not run.

### The walkthrough's third part (tasks 5.1 to 5.4)

`itb/ui/alone.mjs` and `fillDialog` in `lib.mjs` are written against the dialog markup of ITB 1.30.0, read from
its public bundle (`/assets/build/main.js`): each request is a `label[for="input-<n>"]` with its field; a
`SELECT_SINGLE` is a `select`; a `SECRET` is **a text field that shows a bullet per character** and builds its
value from the keystrokes, not a field of type `password`. So the helper types a secret key by key and fails if
the field shows it, and task 5.2's "type is `password`" will not hold as written. `iua-person.mjs` uses the helper
for its onboarding dialog. What ran: `node --check` on the three files; `node itb/ui/alone.mjs mcsdDirectory`
(exit 2, usage), `… oidcIdpCodeFlow` without `OIDC_TEST_PASSWORD` (exit 2), `… iuaAsHcpBasicToken` without
`ITB_VENDOR_PASSWORD` (exit 2); no file was written. **No browser run**: no vendor password at apply. Open with
it: whether a value chosen in a `SELECT_SINGLE` reaches a `boolean` variable as a boolean (over the REST API the
inputs are typed), and whether the dialog's defaults show.

### System properties (task 6.1)

On the running ITB, with a throwaway suite `zzPropertyProbe` (one test case that logs `$SYSTEM{zzProbeAddress}`)
and a property created with `PUT /api/rest/configure/system` (`inTests: true`, `required: false`):

- **(a) No value:** ITB refuses to start a session, `513 Missing required system parameter [zzProbeAddress]`, also
  with `required: false` sent on create and on update, and **for every test case of the system**, not only for the
  one that reads the property: `helloGazelle` was refused too. A test case never sees an empty property over the
  REST API.
- **(b) Precedence:** an input of the start call with the property's name changes nothing. A test case can give
  an input precedence itself: `assign` the variable, and `$SYSTEM{…}` only if the variable is empty. Run with a
  value set: no input gives the property's value, an input gives the input.
- **(c) Secrets:** the REST API's `SystemPropertyInfo` has no kind, so a secret property cannot be created with
  it; that needs the administrator's user interface. Not examined.

**Recommendation: keep the dialogs.** A property is defined for the whole community, and one without a value stops
every session of a system, so each property a simulator needs would have to be given a value for every system
before any test case runs. The pattern of (b) would let a later change offer "set once, override per run", after
(c) has been looked at in the user interface.

**What went wrong on the way:** the first attempt defined the property for the community without a value. For
about a minute (about 19:18) every session start of the shared system `gzl-system` was refused with 513; a session
someone else started in that minute failed at once. The property was deleted, and `helloGazelle` ran again. The
second attempt used a system of its own (`zz-probe-system`) and gave `gzl-system` a value in the same call.
Afterwards: the suite undeployed, the property deleted, the statement and the system deleted;
`GET /organisation/gzl-org/systems` lists `gzl-system` only, and the deploy of `gazelleSim` that followed answered
with the nine test cases. (`GET /specification/gzl-spec` does not list test cases, so that check of the task was
made on the deploy's answer.)

### Tests without ITB

`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`: 427 tests, 0 failures, 0 skipped
(422 before; `TestSuiteTest` has 11, five of them new: one simulator parameter per new test case, the parameters
each setup sends, the dialog first, the three that run alone, no key and only the one password). With the
simulator of `iuaRsAcceptsValidTokens` changed to an address, two of them fail. The five test case files of before
are unchanged (`git diff HEAD`). `openspec validate add-test-cases-more-simulators --strict` and
`itb/check-public.sh` pass.

### The state everything was left in

- `GazelleSimAdapter`: `http://host.docker.internal:8161`; `iuaHcpTokenSelfTest` ran through the container
  afterwards, SUCCESS (`f899305b-0f68-46cd-a790-f439a49b119b`).
- ITB's specification `gzl-spec` has the nine test cases and eight domain parameters with their defaults.
- Listening as before: 9000, 8161, 8091 (default mode), 8102/8112, 8648, 8649. Free again: 8081, 8092, 8101, 8103,
  8104, 8105, 8160, 8659.
- The change is not archived, and nothing was pushed.

### Driver steps

```bash
# 3.8: decide on the unexpected-error item (above); then the default part, with everything of it running
OIDC_TEST_PASSWORD=... itb/run-net.sh bridge && OIDC_TEST_PASSWORD=... itb/run-net.sh python
diff itb/out/net-bridge.txt itb/out/net-python.txt; itb/use-adapter.sh bridge

# 4.3: the realm in the facade mode, the IdP simulator, the stand-in with defects=NONE,NONE (itb/README.md)
curl -s http://127.0.0.1:8091/realms/ch-openid-connect/.well-known/openid-configuration   # the issuer: the facade's?
curl -s http://127.0.0.1:8093/simulation/v1/sequences                                     # parameters, role, progress_url
REALM=facade itb/run-net.sh bridge-facade bridge && REALM=facade itb/run-net.sh python-facade python
diff itb/out/net-bridge-facade.txt itb/out/net-python-facade.txt
itb/run-iua-as.sh                      # exit 2 in this mode
itb/use-adapter.sh bridge              # then the realm back to the default mode

# 5.1 to 5.3: the walkthrough, with the default part's services
ITB_VENDOR_PASSWORD=... node itb/ui/iua-person.mjs
ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaAsHcpBasicToken
ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaRsAcceptsValidTokens
ITB_VENDOR_PASSWORD=... OIDC_TEST_PASSWORD=... node itb/ui/alone.mjs oidcIdpCodeFlow
grep -rF "<the password>" itb/out/ui/      # nothing

# after the simulators' own progress changes: per script and per test case
EXPECT_PROGRESS=1 itb/run-iua-as.sh; EXPECT_PROGRESS=1 itb/run-iua-rs.sh; EXPECT_PROGRESS=1 OIDC_TEST_PASSWORD=... itb/run-oidc-idp.sh
ITB_UI_PROGRESS=1 ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaAsHcpBasicToken
```
