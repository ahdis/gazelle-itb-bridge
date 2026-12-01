# Tasks: add-test-cases-more-simulators

Decisions D1–D10 and the table *Services* are in design.md; requirement names are those of
`specs/acceptance-net/spec.md`. Build and test with JDK 25 and system `mvn`:
`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`.

Standing rules for every task: never commit a key, token or password, and never write `OIDC_TEST_PASSWORD`,
`ITB_VENDOR_PASSWORD` or a token to a file in the repository or to `itb/out/`; do not edit `ch-iua-simulator`,
`ch-oidc-simulator` or the private tutorial repository; do not stop, rebuild or restart the container
`gazelle-itb-bridge-adapter-bridge-1` on 8161 (ITB's adapter), ITB, the realm or any service you did not start;
a service you start is started by its repository's documented command and stopped by its PID, not by a pattern;
**the realm's mode is switched by the driver only**: ask, do not run `realm/start.sh`; ITB's parameter
`GazelleSimAdapter` is changed with `itb/use-adapter.sh` only and is `http://host.docker.internal:8161` again at
the end; no change to `src/main`: a simulator that needs one stops the apply with a report; commit on `main`, do
not push, run `itb/check-public.sh` before every commit.

## 1. Addresses and shared helpers

- [x] 1.1 `env.sh`: the four simulator variables and the reference values of D5, each with a comment saying what
  it is and which repository provides it; `deploy-suite.sh`: the four parameters with descriptions that tell (B)
  from (C), its header and its closing summary. Verify: `itb/deploy-suite.sh` against the running ITB prints
  eight parameter lines with 2xx, and a second run does too (requirement "Deploying the suite to an existing
  ITB", all five scenarios; the unknown specification with `ITB_SPECIFICATION=nope`).
- [x] 1.2 `env.sh`: `require_url`, `require_realm default|facade` and `itb_start_with` (D6, D7). Verify
  `require_realm` live: `default` passes now, `facade` exits `2` naming both modes and the command, and with
  `OIDC_REALM_URL=http://127.0.0.1:8109/x` it exits `2` naming the address. Verify `itb_start_with` by starting
  `helloGazelle` through it if Hello Gazelle runs, else by printing the JSON it builds for a value with a quote
  and a `true`.
- [x] 1.3 `env.sh`: `expect_progress <session>`, moved from `run-iua-person.sh`, which calls it. Verify:
  `EXPECT_PROGRESS=1 itb/run-iua-person.sh` prints the same lines as before the move (diff against a run of the
  previous commit, session ids and counts aside) and `itb/run-iua-person.sh` without it is unchanged.
- [x] 1.4 The realm check in `run-iua-person.sh`, `run-timeout.sh` and, for `iuaHcpTokenSelfTest`,
  `run-gazelle-sim.sh` (D6). Verify: each still passes in the default mode; with `OIDC_REALM_URL` pointed at
  nothing each exits `2` before a session, and with `SKIP_IUA=1` none checks the realm.

## 2. The test cases that run alone

For each: write the file after D1 and D3, add it to `testSuite.xml`, deploy, start its simulator and reference
system if they do not run (design, *Services*, rows 8 to 12; build them first as their READMEs say), read
`GET <simulator>/simulation/v1/sequences` and record in `acceptance.md` the sequence's parameters, its first
simulated role and whether it lists `progress_url`, then run it once over the REST API with a hand-written start
call and record the session's steps and items.

- [x] 2.1 `iuaAsHcpBasicToken.xml`. Verify: SUCCESS against (A) with `self_test` = `true`; the setup the
  simulator received has exactly `metadata_url`, `resource` (required by (C), found at apply) and `self_test`
  (BOOLEAN) and, if declared, `progress_url`
  (requirement "A test case asks for the system under test", first scenario).
- [x] 2.2 `iuaRsAcceptsValidTokens.xml`. Verify: SUCCESS against the reference Resource Server on 8105, tenant
  `reference`, `fixture_loaded` = `true`; a second start while the first runs is not needed.
- [x] 2.3 `oidcIdpCodeFlow.xml`, the password's `request` with `inputType="SECRET"` and a description that says
  it is for a test realm's user only. Verify: SUCCESS against the realm with `self_test` = `true`, the password
  given in the environment of the one command.
- [x] 2.4 Where the password is afterwards (design, *Risks*): search ITB's session report and log
  (`POST /tests/status` with logs and reports), the bridge container's log (`docker logs`, read only) and its
  session volume for the value, and record where it was and was not found, without the value. Found in the
  bridge's output: stop and report; do not go on to 3.x for this test case.
- [x] 2.5 `TestSuiteTest`: the nine test cases; one simulator parameter per new test case; the simulation
  parameters each new setup sends; no variable, request or input named `password` outside `oidcIdpCodeFlow`, and
  no default for it there; the five existing files unchanged (compare with `git show HEAD:<file>` once, by hand,
  and state it in the commit message). Verify: `mvn -Dtest=TestSuiteTest test` passes and fails when a new file's
  simulator parameter is changed to an address.

## 3. The runs of the default part

- [x] 3.1 What ITB reports for a system that could not be graded: start `iuaAsHcpBasicToken` and
  `iuaRsAcceptsValidTokens` against `http://127.0.0.1:8109` (the second with `keyWaitSeconds` = `5`), through
  the bridge. Record the session's result, the first failed step and the items; this fixes the expectation of
  3.2 and 3.3 (design D4, an estimate until now). If the two simulators differ, each script states its own.
- [x] 3.2 `run-iua-as.sh` (requirement "The Authorization Server run"), header in the style of `run-mcsd.sh`.
  Verify: exit `0` with both runs as expected; `EXPECT="iuaAsHcpBasicToken=FAILURE"` makes it exit non-zero;
  with (A) stopped (only if this apply started it) it exits `2` naming `IUA_AS_METADATA_URL`; `SKIP_IUA=1` lists
  both as skipped.
- [x] 3.3 `run-iua-rs.sh` (requirement "The Resource Server run"). Verify as 3.2, with `IUA_RS_BASE_URL`.
- [x] 3.4 `run-oidc-idp.sh` (requirements "The identity provider run" and "No key and no vendor password passes
  through the suite"). Verify: exit `0`; without `OIDC_TEST_PASSWORD` exit `2` naming it;
  `grep -rF` for the value over the script's captured output and `itb/out/` finds nothing; `SKIP_OIDC=1` lists
  it as skipped and needs no password.
- [x] 3.5 `EXPECT_PROGRESS=1` in the three scripts through `expect_progress`, after a session expected to
  succeed (requirement "The new runs can require progress"). Verify per simulator against 2.x's record: where
  `progress_url` is declared the script prints a count of at least one and exits `0`; where it is not, it exits
  non-zero with the message; record which is which, with the date.
- [x] 3.6 `run-net.sh`: `REALM` (default, `facade`, anything else refused), the realm check before the first
  script of the default part, the three new scripts after `run-timeout.sh`, `SKIP_OIDC` in its header
  (requirement "The net has a default part and a facade part"). Verify: `REALM=both` exits `2`;
  `SUMMARY_ONLY=1` still works on an old log.
- [x] 3.7 The default part through the bridge, twice: `itb/run-net.sh bridge` and `itb/run-net.sh bridge-2 bridge`,
  with every service of the default part running (ask the driver for Hello Gazelle, the second Directory stub
  and anything this apply may not start). Verify: both exit `0`; `diff` of the two summaries prints nothing
  (scenario "The same summary twice"); the lines of the five scripts of before equal those of
  `itb/out/net-progress-bridge.txt`. A line that differs between the two runs is a finding: record it and
  extend the summary filter only for an identifier of the run, never for a result.
- [ ] 3.8 The default part through the Python reference adapter (ask the driver to start it on 8160):
  `itb/run-net.sh python`, then `diff itb/out/net-bridge.txt itb/out/net-python.txt`. Verify: exit `0` and an
  empty diff; `itb/use-adapter.sh bridge` afterwards, and say so.
  **Open after the apply (2026-12-01): ran, exit 0, but two summary lines differ, the text of an unexpected-error item (acceptance.md). A decision for the driver; nothing was filtered or changed.**
- [x] 3.9 `itb/README.md`: *What runs where* and *The simulators* (a section *ch-iua client simulator and
  checker (private)* and one *ch-oidc (private)*, each with what a run expects and what a vendor does before a
  run, D3), *The runs* (the three scripts, their variables, `SKIP_OIDC`), *Two adapters* (the two parts), the
  note that the simulators' instructions are in the session log. Verify: every command in the new text was run
  as written; `itb/check-public.sh` passes.

## 4. The relying party's test case and the facade part

- [x] 4.1 `oidcRpCodeFlowPerson.xml` after `iuaHcpTokenPerson` (requirement "The relying party's test case keeps
  the three ways to run"), `timeoutSeconds` = `420`; `testSuite.xml`; `TestSuiteTest` (the three variables with
  their defaults, as `thePersonsTestCaseKeepsItsThreeWaysToRun`). Verify: `mvn -Dtest=TestSuiteTest test`.
- [x] 4.2 `run-oidc-rp.sh` (requirement "The relying party run") and its place in `run-net.sh`'s facade part.
  Verify without the facade mode: in the default mode it exits `2` naming both modes; `SKIP_OIDC=1` lists the
  run as skipped.
- [ ] 4.3 **With the driver:** ask for the realm in the facade mode, the IdP simulator and the stand-in relying
  party with `defects=NONE,NONE` (design, *Services*, rows 13 to 15). Then: check that the discovery on 8091
  names the facade's issuer (D6's inference), record the sequence's parameters, first simulated role and
  `progress_url`; `REALM=facade itb/run-net.sh bridge-facade bridge`, then, with the Python adapter,
  `REALM=facade itb/run-net.sh python-facade python`. Verify: both exit `0`, the diff of the two summaries is
  empty, `itb/run-iua-as.sh` exits `2` in this mode. Tell the driver when the realm can go back, and set
  `GazelleSimAdapter` to the bridge.
  **Driver step: the realm's mode is switched by the driver only. Not run at apply.**
- [x] 4.4 If the driver cannot provide the facade mode in this apply: leave 4.3 open, say so in `acceptance.md`
  and in the final report, and keep 4.1 and 4.2 (the test case stays in the suite, checked by `TestSuiteTest`
  and by the wrong-mode exit only).
- [ ] 4.5 `itb/README.md`: the facade part, its three services and their order, the stand-in's `defects` list
  and why two entries, the relying party variables, putting the realm back. Verify: the commands are those that
  were run in 4.3.
  **Driver step: the text is written and marked as not run; its commands are to be run with 4.3.**

## 5. The walkthrough's third part

- [ ] 5.1 `lib.mjs`: a helper that fills the fields of the open dialog by their labels (text, checkbox or
  switch, secret) and submits it; `iua-person.mjs` uses it for its onboarding dialog. Verify:
  `node itb/ui/iua-person.mjs` still ends with SUCCESS.
  **Driver step for the verification: written, syntax-checked; no vendor password at apply.**
- [ ] 5.2 `itb/ui/alone.mjs <test case>` (requirement "The walkthrough has a third part for test cases that run
  alone"): the values of the matching run script from the same variables, screenshots `<test case>-*.png`,
  `ITB_UI_PROGRESS=1` as in `iua-person.mjs`. Verify: one run per test case ends with SUCCESS and exit `0`; an
  unknown name exits `2` before a browser opens; the password field's `type` is `password`, and no file in
  `itb/out/ui/` contains the value (`grep -rF`).
  **Driver step for the verification: written; the three exits with 2 were run. ITB 1.30.0's secret field is a masked text field, not type password (acceptance.md).**
- [ ] 5.3 `ITB_UI_PROGRESS=1 node itb/ui/alone.mjs <test case>` for each simulator that declares `progress_url`
  (3.5's record). Verify: entries appear in the open log before the session ends; for one that does not
  declare it, the script exits non-zero and says so.
  **Driver step, after the simulators' own progress changes.**
- [ ] 5.4 `itb/README.md`, *The UI walkthrough*: the third part, its variables, and that the fourth part
  (a person at a relying party) is not there yet. Verify: the commands were run as written.
  **Driver step for the verification: the text is written and says that the part was not run in a browser.**

## 6. System properties, the record, and the final checks

- [x] 6.1 Examine ITB system properties on the running ITB (design D3, no change to the suite): with a
  throwaway test case in a throwaway test suite of its own id, and one property created with
  `PUT /api/rest/configure/system`, find out (a) what `$SYSTEM{…}` gives when the property has no value,
  (b) whether a start call's input can take precedence, (c) how a secret property reaches a `send`. Undeploy
  the throwaway suite and delete the property afterwards. Record the three answers and a recommendation in
  `acceptance.md`; verify that `GET /api/rest/specification/gzl-spec` lists the nine test cases and nothing
  else afterwards.
- [x] 6.2 `acceptance.md`, a section for this change: the services that ran and who started them, 2.x's
  records, 3.1's finding, the two default runs and the Python comparison, the facade part (or that it is
  open), progress per simulator with the date, the walkthrough, 2.4 and 6.1, and what was not run. Baseline
  next to each: `itb/out/net-progress-bridge.txt` of 2026-12-01.
- [x] 6.3 `README.md` (*Testing against ITB*: the nine test cases in one table), `openspec/config.yaml`
  (the context's lines on the net: the new scripts, `REALM`, `SKIP_OIDC`, the simulators' ports).
  Verify: `openspec validate add-test-cases-more-simulators --strict` and `itb/check-public.sh` pass.
- [x] 6.4 The whole build and the state left behind: `mvn -B -Dquarkus.container-image.build=false
  -Dmaven.javadoc.skip=true install` passes (the 219 tests of before plus those of 2.5 and 4.1);
  `git status` shows no run output; every service this apply started is stopped, by PID, and listed in the
  final report with the ones left running because someone else started them; the container on 8161 has its
  start time of before; `GazelleSimAdapter` is `http://host.docker.internal:8161`.

## Workflow follow-up

- The driver updates the documents of design D10 outside this repository.
- `EXPECT_PROGRESS=1` and task 5.3 are run again for each simulator once its own progress change is archived;
  the result goes into `acceptance.md` under this change's section.
- Archive after review; the fourth walkthrough part and, if 6.1 recommends it, system properties are changes
  of their own.
