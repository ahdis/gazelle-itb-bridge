# Tasks: add-interaction-relay

Build and test with JDK 25 and system `mvn`:
`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`. Decisions D1–D10 are in
design.md; requirement names are those of `specs/interaction-relay/spec.md`.

## 1. Pending interactions in the session store

- [x] 1.1 Add the pending interaction (id, session, `callId`, reply-to, `since`, ordered inputs) and the operations
  `addInteraction`, `interactions(itbSession)` and `takeInteraction(id)` to `SessionStore` and
  `InMemorySessionStore`, under the per-session lock (D2); `remove` drops them with the entry. Verify: a unit test
  on the store covers add, list in order of arrival, filter, take, take of an unknown id, an unknown session, and
  `remove`.
- [x] 1.2 Unit test for atomicity (D7): many threads call `takeInteraction` for one id, exactly one gets it; a
  `remove` racing a `takeInteraction` ends with the interaction taken once or not at all. Verify: the test is green
  in 20 repetitions (`@RepeatedTest`).

## 2. The receive side

- [x] 2.1 In `MessagingResource.receive`, replace the phase 1 branch for a delegated step by `addInteraction` with
  the `callId`, the `receive`'s `Gitb-Reply-To` or else the session's, and every flattened input (D3); log id,
  interaction name, bridge session and ITB session, not the instruction; an unknown session is logged at WARN and
  not held. Verify: `InteractionRelayTest` covers the scenarios of *A delegated interaction is held* (with and
  without `instruction`, a map input, an unknown session), asserting through the store until 3.1 exists.
- [x] 2.2 Tests for *An interaction next to a simulation wait*, both scenarios, with the stub ITB. Verify: green,
  and `DeliveryTest`'s phase 1 test of a delegated `receive` is still green unchanged.

## 3. `GET /interactions`

- [x] 3.1 Add `InteractionsResource` with `GET /interactions[?itbSession=]`: `200`, `application/json`, objects
  with `id`, `since` and the inputs, in that order; inputs named `id` or `since` left out (D4). Add `Itb` test
  helpers for listing. Verify: tests for every scenario of *Listing the pending interactions* and *Listing by ITB
  session*, including an empty `itbSession=` and an input named `id`.
- [x] 3.2 Check that the listing is what `run-iua-person.sh` parses: a test feeds an instruction containing
  `(issuer http://127.0.0.1:8102/s/abc; take every other URL from the metadata)` through `receive` and extracts the
  issuer from the `GET` answer with the script's expression `\(issuer (\S+);`. Verify: the test is green.

## 4. `POST /interactions/{id}`

- [x] 4.1 Add `POST /interactions/{id}` consuming any content type, the body read as text and parsed as JSON:
  empty is `{}`, not a JSON object is `400` with an `error` and the interaction kept; unknown id `404` with
  `{"error": "no such pending interaction"}`; otherwise `200` with `{}` (D5). Verify: tests for *The body of a
  completion* (the header `application/x-www-form-urlencoded` with body `{}`, no body, `oops`, `[]`) and *An
  interaction that is not pending* (unknown id).
- [x] 4.2 Build the completion's TAR with `Tars` (result `SUCCESS`, the posted properties in order, `completed` =
  `true` last, one `INFO` item naming the interaction; value rules of D5; a posted `completed` left out) and send it
  with `Notifier.notify` to the held reply-to with the bridge session and the held `callId`. Verify: tests for
  *Completing an interaction*, *The reply address of a completion* (both) and *The TAR of a completed interaction* (all three) read the
  notification from the stub ITB.
- [x] 4.3 Tests for the double `POST`, in sequence and from two threads at once: one `200`, one `404`, exactly one
  notification after waiting past the notify delay. Verify: green in 20 repetitions.
- [x] 4.4 Extend `ContractTest`: the `notifyForMessage` body of a completion validates against
  `NotifyForMessageRequest` of `rest/gitb_client.json`. Verify: green.

## 5. The end of the session

- [x] 5.1 Tests for *The end of the session drops its interactions*: `finalize` with a pending interaction (not
  listed, nothing sent to ITB), a `POST` after `finalize` (`404`), another session's interaction stays and can be
  completed. No production code is expected (D6); if a test fails, fix the store. Verify: green.
- [x] 5.2 An end-to-end test of the test case's sequence with the stub simulator and the stub ITB: `initiate`,
  setup `send`, delegated `receive`, `GET`, `POST {}`, notification with `completed` = `true`, resume `send`, plain
  `receive`, report, notification with the report, `finalize`. And the timeout variant: delegated `receive`, no
  `POST`, `finalize`, `GET` empty, no resume reached the stub simulator. Verify: both green; `mvn … install` green
  with all tests, the count recorded for 7.6.

## 6. Documentation in this repository

- [x] 6.1 `README.md`: status (phase 2), a section for the two operations with a `curl` example, the body rules and
  the `400`, the differences from the Python adapter that a caller can meet (D8.4–D8.6), and the security note of
  D9 next to them. Verify: the `curl` lines in the README were run against the started bridge in 7.1 and give what
  the README says.

## 7. Acceptance runs against ITB

Do not stop or restart anything you did not start: ITB, the simulators and the Python adapter on 8160 stay up.
Stop the bridge by the PID you started it with, never with a `pkill` pattern. Run each script once; if a result
differs from the baseline, stop and report it with the output before changing anything.

- [x] 7.1 Check the preconditions and record them: ITB answers on 9000; (B) on 8102, the ch-oidc realm on 8091,
  Hello Gazelle on 8081, mCSD on 8648 with the stubs on 8649 and 8659, the Python adapter on 8160 are listening;
  `/tmp/ch-iua-as-sim/ch-iua-reference-client-jwks.json` exists; 8161 is free. Start the bridge from the build
  (`java -jar target/quarkus-app/quarkus-run.jar`, report bodies at DEBUG), note its PID. Verify:
  `GET http://127.0.0.1:8161/interactions` answers `200` with `[]`.
- [x] 7.2 Read the domain parameter `GazelleSimAdapter` (table `gitb.domainparameters` in `itb-mysql`, as phase 1
  did), set it to `http://host.docker.internal:8161` with `POST /api/rest/configure/domain` (community key; `PUT`
  creates and answers 523 for an existing one), read it again. Verify: the value read back is the bridge's.
- [x] 7.3 `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8161 ../maestro-tutorial/itb/run-iua-person.sh` (the variable is
  `GAZELLE_SIM_ADAPTER`, not `ADAPTER`). Verify: `iuaHcpTokenPerson: SUCCESS`, the acknowledgement step completed
  (not skipped), 21 checks PASSED in (B)'s report; the bridge's log shows the pending interaction, its completion
  and `notifyForMessage … -> HTTP 204`; the Python adapter's log did not grow.
- [x] 7.4 The same with `SKIP=1`. Verify: SUCCESS; the bridge's log shows no delegated `receive` for that session
  (the step is skipped; the script reads the issuer from ITB's session log).
- [x] 7.5 The timeout run: start `iuaHcpTokenPerson` over `POST /api/rest/tests/start` with the script's
  `inputMapping` plus `acknowledgeTimeout` = `5000` (type `number`) and `delegateInteractions` = `true`, and do not
  acknowledge. While it waits, `GET /interactions?itbSession=<session>` lists the acknowledgement. Verify: the
  session ends FAILURE about 5 s after the step started, its log has *The acknowledgement timed out after 5000 ms;
  (B) is not resumed.*, its report has no resume step, the bridge's log shows `finalize` and no resume `send`, and
  `GET /interactions` answers `[]` afterwards. Record the start call word for word in `acceptance.md`, without the
  JWK Set's content.
- [x] 7.6 Regression: `../maestro-tutorial/itb/run-gazelle-sim.sh` and `../maestro-tutorial/itb/run-mcsd.sh`.
  Verify: SUCCESS / FAILURE as expected / SUCCESS with 21 PASSED, and 7 × SUCCESS plus the expected FAILURE, as in
  `acceptance.md`'s phase 1 section.
- [x] 7.7 Set `GazelleSimAdapter` back to `http://host.docker.internal:8160`, read it back, run
  `TEST_CASES=helloGazelle ../maestro-tutorial/itb/run-gazelle-sim.sh` once (it goes through the Python adapter:
  its log grows, the bridge's does not), then stop the bridge by its PID. Verify: the parameter reads `:8160`, 8161
  is free, 8160 and the simulators still listen.
- [x] 7.8 Add the section `add-interaction-relay (phase 2)` to `acceptance.md`: what ran (versions, commits,
  times), a table of the five runs next to the Python baseline with the ITB session ids, the steps and items, what
  the runs settled of the design's unverified items (the timeout sequence of D6, anything seen of the open
  questions), and the test count. No keys, tokens or passwords. Verify: every row of the proposal's acceptance
  table except the UI walkthrough has a result; the walkthrough is listed as a driver step, not run.
- [x] 7.9 `openspec validate add-interaction-relay --strict`, then commit on `main` (code, tests, README,
  `acceptance.md`, the checked-off tasks). Verify: validation passes, `git status` is clean, nothing under `/tmp`
  or with a key in it is in the commit.

## Workflow follow-up

- Driver: the ITB UI walkthrough (the Playwright scripts in the driver's scratchpad) with `GazelleSimAdapter` at
  the bridge, result added to `acceptance.md`. In the UI `delegateInteractions` is false, so the bridge sees the
  messaging steps only.
- Driver: the documents outside this repository listed in proposal.md, *Impact*.
- Driver: review, then `/opsx:archive add-interaction-relay`.
