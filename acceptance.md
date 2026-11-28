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
