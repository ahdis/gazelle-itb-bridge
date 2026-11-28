# Tasks

Build with system `mvn`, JDK 25, `-Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true`. Requirements are
in `specs/simulation-messaging/spec.md`, decisions (D1–D10) in `design.md`.

## 1. Project scaffold

- [x] 1.1 Create `pom.xml` (`ch.ahdis:gazelle-itb-bridge`, Quarkus 3.31.4 BOM, release 25, `quarkus-rest`, `quarkus-rest-jackson`, `gitb-types-model` 1.30.0, `simulation-jaxrs-api` 0.3.0, `framework-model-marshaller` and `error-handling` 2.2.1; test: `quarkus-junit5`, `rest-assured`, `awaitility`, `gitb-types-specs` 1.30.0; repositories Maven Central and the public Gazelle Nexus); verify `mvn -B -DskipTests install` succeeds and `mvn dependency:tree` shows the versions named
- [x] 1.2 Add `src/main/resources/application.properties` with the keys and defaults of D8; verify the application starts with `java -jar target/quarkus-app/quarkus-run.jar`, listens on `127.0.0.1:8161` only (`lsof`), and stop it again
- [x] 1.3 Add the test resource with the two JDK `HttpServer` stubs of D9 (a programmable stub simulator, a recording stub ITB callback) and a smoke test that starts the application with both; verify `mvn -B test` runs it green

## 2. The GITB messaging service

- [x] 2.1 Implement the resource for the seven operations on `com.gitb.model.ms.MessagingService`, the static module definition and the Jackson mix-ins of D1; verify with tests for the requirements *Module definition* (eight inputs, all `O`, seven outputs) and *Transactions and end of session* (`204`, no body)
- [x] 2.2 Implement `SessionStore` and `initiate` (new session id, `Gitb-Reply-To` and `Gitb-Test-Session-Identifier` kept) and `finalize` (session dropped); verify with tests for *Session initiation* and for a callback after `finalize` answered `404`
- [x] 2.3 Add the contract test against `rest/gitb_ms.json` from `gitb-types-specs`: every path answers with the declared method and success status, and the JSON written for the module definition, `initiate` and a `send` TAR uses only properties the schemas declare, has no empty `item` array, keeps `"value": ""`, writes `BASE_64` by name and `date` as an ISO date-time; verify the test passes

## 3. The Gazelle side

- [x] 3.1 Implement the input handling (map inputs flattened, control inputs separated, parameter typing `TEXT`/`FILE`/`BOOLEAN`, the timeout rule) as pure functions; verify with unit tests for *Typed simulation parameters* and *Simulation timeout always sent*, including `300.0`, `soon` and `0`
- [x] 3.2 Implement the simulation client on `java.net.http` (D3) with `SimulationRequestDTO`, and `send` for setup; verify against the stub simulator with tests for *Simulation setup* (path, body, trailing slash), *Simulation parameters from the inputs* (control inputs, map input) and *Callback URL shape* (the decoded `callback` parameter, with the default and with a configured public URL ending in `/`)
- [x] 3.3 Implement `send` for resume and the TAR of a `send`; verify with tests for *Simulation resume* and *Report of a send step*: `202` with AdditionalInstructions, `201` with SwitchToExecution, a resume that keeps the simulation id, another 2xx with and without `instruction`
- [x] 3.4 Implement the refusals and failures of `send`; verify with tests for *A send that fails*: simulator answers `404`, nothing listening, missing `simulator`, `sequenceId`, `simulationId`, an unknown `operation`, an unknown `sessionId`, each with the four context items and an `ERROR` item, and no request at the stub where the spec says so

## 4. Report, receive and delivery

- [x] 4.1 Implement the report mapping of D7 as pure functions over the report view of D2, with its two implementations (bound `SimulationReportDTO`, JSON tree); verify with unit tests that run each case through both from the same JSON, for *Result of the report* (PASSED, DONE, FAILED, UNDEFINED, no result), *Items of the report* and *Unexpected errors of the report* (levels, the ` - ` join, the validation line, unexpected errors at both levels, counters, a large validation `content` staying out of the items), and tree-only tests for *A report the Gazelle model refuses* (a result outside the enum kept in the context with TAR `UNDEFINED`, `"initiator": null` with a passed transaction, the one `WARNING` item with the reason, list entries that are not objects skipped)
- [x] 4.2 Implement the callback resource at `/simulation/v1/report` (body kept as text; bound to `SimulationReportDTO`, else read as a JSON tree, else neither) and the notifier (D5); verify with tests for *Simulator callback* (`200` for a bound report and for one the model refuses, `404`, `400`), *A report the Gazelle model refuses* (delivered with the simulator's verdict and the `WARNING`) and *A callback body that is not a JSON object* (text and `[]`: `400` and an `UNDEFINED` TAR with an `ERROR` item and the body in `report`)
- [x] 4.3 Implement `receive` and the pairing of D4, with the `interaction` branch of D6; verify with tests for *Waiting for the report* and *Delivery of the report to ITB*: report after the receive, report posted by the stub simulator while the resume is still open (nothing at the stub ITB before the `receive` returned, one notification after), two receives and two reports in order, a reply-to ending in `/`, a `receive` with `interaction` that takes no report
- [x] 4.4 Add two end-to-end tests that play a whole ITB session against the stubs (initiate, setup with AdditionalInstructions, resume, receive, report, finalize; and initiate, setup with SwitchToExecution, receive, report, finalize); verify `mvn -B install` is green and note the test count
- [x] 4.5 Update `README.md`: status, build and start commands, the configuration keys of D8, how ITB and a simulator reach the bridge; verify the documented commands run as written

## 5. Acceptance against the running ITB

Do not stop or restart ITB, the simulators or the Python adapter. The bridge is started for these tasks and stopped
at the end.

- [x] 5.1 Check the preconditions without changing anything: ITB on 9000/8080, Hello Gazelle 8081, (B) 8102 with the realm 8091, mCSD 8648 with the stubs 8649 and 8659, the Python adapter 8160; record the commits of `../maestro-tutorial`, `../ch-iua-simulator` and the ITB version in `acceptance.md`. If one is missing, report it and stop here
- [x] 5.2 Start the bridge on 8161 with its log in the scratchpad; read the current value of `GazelleSimAdapter`, then set it to `http://host.docker.internal:8161` with `POST /api/rest/configure/domain` (community key); verify by reading it back and by `curl` from inside the `itb-srv` container, or an ITB session, reaching `getModuleDefinition`
- [x] 5.3 Run `../maestro-tutorial/itb/run-gazelle-sim.sh` and `../maestro-tutorial/itb/run-mcsd.sh`; verify `helloGazelle` SUCCESS, `helloGazelleUnknownSequence` FAILURE, `iuaHcpTokenSelfTest` SUCCESS with 21 checks PASSED, seven mCSD sequences SUCCESS and the `--no-traceparent` run FAILURE, and that the bridge's log, not the Python adapter's, shows the calls. A difference from the baseline is reported with the output, fixed with a test that reproduces it, and the runs repeated
- [x] 5.4 Save the SimulationReport of each simulator from the bridge's log or the ITB session (Hello Gazelle, (B), one mCSD run passed and the failed one) as test fixtures without secrets, and add one fixture derived from a recorded report whose `result` is set to a value outside the enum; add a test that maps each recorded one (asserting whether it binds, and the same TAR from the tree) and the derived one from the tree (TAR `UNDEFINED`, the value in the context, the `WARNING`); record in `acceptance.md` which simulators' reports bind and the largest report size; verify `mvn -B test` is green
- [x] 5.5 Set `GazelleSimAdapter` back to `http://host.docker.internal:8160`, read it back, run `TEST_CASES=helloGazelle ../maestro-tutorial/itb/run-gazelle-sim.sh` once to see the Python adapter serve it again (SUCCESS, a new line in `gazelle-sim-adapter.log`), and stop the bridge; verify 8161 is free
- [x] 5.6 Write `acceptance.md`: a table with each test case, the Python baseline and the bridge's result with date, ITB session ids and step lines, and what of design.md's "not verified" items the runs settled (the omitted `item`, the `outcome` property of Hello Gazelle and mCSD, whether each simulator's report binds, the notify delay, report sizes); verify every row has both results
- [x] 5.7 Correct `design.md` where the runs showed something else than it states (marking it verified with the date), run `openspec validate add-simulation-messaging --strict`, and commit on `main` with no key, token or password in the diff; verify `git status` is clean

## Workflow follow-up

- The user updates the documents outside this repository listed in `proposal.md`.
- Archive the change (`/opsx:archive add-simulation-messaging`) after the user's review.
- Phase 2 starts from `/opsx:propose add-interaction-relay`.
