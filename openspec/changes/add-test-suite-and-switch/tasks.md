# Tasks: add-test-suite-and-switch

Build and test with JDK 25 and system `mvn`:
`mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install`. Decisions D1–D10 are in
design.md; requirement names are those of `specs/acceptance-net/spec.md`.

Standing rules for every task: read from `maestro-tutorial` and the driver's scratch directory, never write there;
never open or copy the password file in the scratch directory; do not stop or restart ITB (compose project `itb`),
the Python adapter on 8160 or a simulator; stop a bridge you started by its PID only; commit on `main`, do not
push; run `itb/check-public.sh` before every commit once it exists (2.1).

## 1. The test suite and its test

- [x] 1.1 Copy the six files of `gazelleSim` to `itb/testsuite/gazelle-sim/` and reword the description and
  comments named in D3; nothing else. Verify: `diff -r` against the source shows only those lines, and a search of
  the copies for home paths, `/tmp`, keys and hosts other than loopback and `host.docker.internal` finds nothing.
- [x] 1.2 Add `TestSuiteTest`: every file validates against `schema/gitb_tdl.xsd` from `gitb-types-specs`; the
  suite lists exactly the test cases that have a file; every handler is `$DOMAIN{GazelleSimAdapter}` with
  `handlerApiType="REST"`; no file holds an adapter or simulator address; control inputs and read outputs are in
  `ModuleDefinition`; `iuaHcpTokenPerson` has the three variables with their defaults and the acknowledgement
  takes `skipped`, `handlerEnabled` and `timeout` from them. Verify: `mvn install` is green with the new tests, and
  one of them fails when a handler in a copy is changed by hand (then change it back).

## 2. Publication check and ignore rules

- [x] 2.1 Add `itb/check-public.sh` (D8) and the `.gitignore` entries `itb/out/` and `itb/ui/node_modules/`.
  Verify: it exits `0` on the tree; with a scratch tracked file holding a home path, then a PEM key block, then a
  Markdown link out of the repository, then `maestro-tutorial` in a file under `itb/`, it exits non-zero and names
  file and line each time; the scratch file is removed and never committed.
- [x] 2.2 Check the commits `origin/main` does not have, with the same script. Verify: exit `0`, and the output
  lists the commits it looked at.

## 3. ITB setup from this repository

- [x] 3.1 Add `itb/env.sh` and `itb/deploy-suite.sh` (requirement *Deploying the suite to an existing ITB*):
  the specification check, the zip into `itb/out/`, the deploy, the four parameters by `PUT` and, when that is
  refused for an existing one, `POST`. Verify: against the running ITB with `GAZELLE_SIM_ADAPTER_URL` set to the
  current value `http://host.docker.internal:8160`, it succeeds twice in a row; the parameter table read by
  `SELECT` is unchanged; `TEST_CASES=helloGazelle` through the Python adapter still gives SUCCESS (run with
  `maestro-tutorial`'s script, read-only use); with `ITB_SPECIFICATION=nope` it exits non-zero and the table and
  the suite are unchanged. Record the status codes of `PUT` for an existing parameter.
- [x] 3.2 Add `itb/use-adapter.sh` (requirement *Choosing the adapter*). Verify: `python` sets and prints
  `http://host.docker.internal:8160` (answer `200`, read back by `SELECT`); an unknown word that is not a URL is
  refused without a call. `bridge` is exercised in group 6.
- [x] 3.3 Add `itb/docker-compose.yml` and `itb/setup-itb.sh` (D2, requirement *Setting up a fresh ITB*). Verify:
  `docker compose -f itb/docker-compose.yml config` shows the project name `gazelle-itb-bridge`, no
  `container_name`, both ports on `127.0.0.1`; `setup-itb.sh` against the running ITB refuses, because the
  specification exists, and changes nothing.
- [x] 3.4 The fresh path, on a throwaway instance: `ITB_UI_PORT=9100 ITB_SRV_PORT=8180` (check both are free
  first), `up -d`, `ITB_URL=http://localhost:9100 itb/setup-itb.sh`, then with a bridge started for it and the
  parameter of that instance at the bridge, `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh` and one mCSD sequence
  (needs group 4; do this task after 4.2). Then `down -v` for this project only. Verify: both SUCCESS;
  `docker ps` afterwards shows the four `itb-*` containers and the other project's with unchanged start times and
  none of this project. If the instance cannot start, record that and why; do not mark the path verified.
- [x] 3.5 Write the setup part of `itb/README.md`: what runs where (ports), the three compose settings and why, a
  fresh instance, an existing instance with its own keys, the first-start wizard and the vendor account, the
  fixed master key and `gzl-*` keys and that they are for a loopback instance only. Verify: every command in it
  was run in 3.1–3.4 as written, or is marked as not run with the reason.

## 4. The run scripts

- [x] 4.1 Add `itb/simulators/mcsd-directory-sut.py` and the trimmed `itb/simulators/start-mcsd-simulator.sh`
  (D4). Verify: `python3 itb/simulators/mcsd-directory-sut.py 8669` answers a create with `201` and a `Location`
  and is stopped again by its PID; `bash -n` on the start script, and with `MCSD_HOME` unset it stops with the
  clone and build commands; `check-public.sh` is green. The running stubs on 8649 and 8659 are not touched.
- [x] 4.2 Add `itb/run-gazelle-sim.sh` and `itb/run-mcsd.sh` with expected results, exit codes, the adapter check
  and `SKIP_IUA` (requirements *A script states and checks its expected results*, *The scripts default to the
  bridge…*, *Simulators that are not available…*). Verify without a bridge: both exit non-zero before any call to
  ITB and print the start commands. Verify with `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8160` and the parameter at
  `:8160`: both exit `0` with the baseline results; `TEST_CASES=helloGazelleUnknownSequence` with the expectation
  overridden to SUCCESS for the test exits non-zero.
- [x] 4.3 Add `itb/run-iua-person.sh` (D3: `CH_IUA_SIMULATOR`, `IUA_AS_SIM_WORK`, the client log in `itb/out/`).
  Verify against the Python adapter: delegated and `SKIP=1` both SUCCESS and exit `0`; with `CH_IUA_SIMULATOR`
  pointing nowhere it exits non-zero before a session starts; with `SKIP_IUA=1` it prints the skip and exits `0`.
- [x] 4.4 Add `itb/run-timeout.sh`. Verify against the Python adapter: exit `0`, FAILURE within fifteen seconds,
  no resume step, the pending list empty afterwards; with `ACK_TIMEOUT_MS=600000` and the session stopped by the
  script's own time limit it exits non-zero (stop that session with `POST /api/rest/tests/stop`).
- [x] 4.5 Add `itb/run-net.sh <label>` and the summary filter (D6). Verify: two runs against the Python adapter
  (`python`, `python2`) give summaries whose `diff` is empty; if not, extend the filter by the value that changed
  and note it in the README. `SKIP_IUA=1 itb/run-net.sh x` lists the four skipped runs.
- [x] 4.6 Write the run part of `itb/README.md`: prerequisites per test case with their start commands (Hello
  Gazelle, mCSD and the Directory stubs, and for the ch-iua test cases what the private simulator must provide and
  `SKIP_IUA=1`), every script with its expected results and variables, the comparison of two adapters and what
  counts as diverged. Verify: each command was run as written in 4.1–4.5, or is marked as not run.

## 5. The UI walkthrough

- [x] 5.1 Add `itb/ui/package.json` with `playwright` pinned and the lock file; `npm ci` and
  `npx playwright install chromium`. Verify: `node -e "import('playwright')"` in `itb/ui` succeeds and
  `git status` shows no `node_modules`.
- [x] 5.2 Add `itb/ui/lib.mjs`, `mcsd.mjs` and `iua-person.mjs` (D7, requirement *The UI walkthrough takes its
  credentials from the environment*). Verify: without `ITB_VENDOR_PASSWORD` each exits non-zero and writes
  nothing; a search of `itb/ui` finds no password, no storage-state file and no absolute path; `check-public.sh`
  is green.
- [x] 5.3 Add the walkthrough to `itb/README.md`: the vendor account it needs, the two variables, the commands,
  where the screenshots go. Verify: the commands are the ones group 6 runs.

## 6. The switch and the acceptance runs

The password for 6.4 comes from the driver at apply time, in an environment variable of the shell that runs it. It
is not written to any file, task note or acceptance record.

- [x] 6.1 Record the state before: the parameter table (`SELECT`), the listening ports, the line counts of the
  Python adapter's log, the commits of this repository, `maestro-tutorial` and `ch-iua-simulator`. Build the
  bridge and start it on 8161 with the report bodies at DEBUG; note its PID. Verify: `mvn install` green with the
  test count, `GET http://127.0.0.1:8161/getModuleDefinition` `200`.
- [x] 6.2 `itb/deploy-suite.sh` with its defaults (the parameter becomes `:8161`), then `itb/run-net.sh bridge`.
  Verify: every script exits `0`; results equal the baseline (table in proposal.md): `run-gazelle-sim` SUCCESS /
  FAILURE / SUCCESS with 21 PASSED, `run-mcsd` 7 × SUCCESS and the FAILURE, `run-iua-person` SUCCESS delegated and
  with `SKIP=1`, `run-timeout` FAILURE after about 5 s with nothing resumed and nothing pending; the Python
  adapter's log did not grow.
- [x] 6.3 If a result differs from the baseline: find the cause, fix it in this repository, name it in
  `acceptance.md`, and rerun the script. Verify: 6.2 holds. If nothing differed, say so.
- [x] 6.4 The walkthrough as the vendor user, through the bridge: `node itb/ui/mcsd.mjs`, then
  `node itb/ui/iua-person.mjs`. Verify: both exit `0`, mCSD Directory SUCCESS, *ch-iua HCP Token Request, run by
  a person* SUCCESS with 21 graded PASSED; the bridge's log shows the messaging steps and no pending interaction;
  `git status` is clean.
- [x] 6.5 Not diverged: `itb/run-net.sh python` (it sets the parameter to `:8160` and the scripts to
  `http://127.0.0.1:8160`), then `diff itb/out/net-bridge.txt itb/out/net-python.txt`. Verify: every script exits
  `0`, the bridge's log did not grow during it, and the diff is empty. A non-empty diff is recorded line by line
  as diverged and handled as in 6.3.
- [x] 6.6 Leave the switch in place: `itb/use-adapter.sh bridge`, one `TEST_CASES=helloGazelle
  itb/run-gazelle-sim.sh` through the bridge as the last run, then stop the bridge by its PID. Verify: the
  parameter reads `http://host.docker.internal:8161` (`SELECT`), 8161 is free, 8160, ITB and every simulator
  listen as in 6.1.
- [x] 6.7 Do task 3.4 now if it is still open (the throwaway instance), with its own bridge start and stop.
- [x] 6.8 Add the section *add-test-suite-and-switch (phase 3)* to `acceptance.md`: what ran (commits, ports, who
  was started and stopped), the results through the bridge next to the baseline with ITB session ids, the
  walkthrough, the results through the Python adapter, the diff and the filter, the fresh instance, the
  parameter's value at each change and at the end, what the design marked as estimate and the runs settled, the
  test count. Replace the section's *There is no script for it yet* note for the timeout run by a pointer to
  `itb/run-timeout.sh`. Verify: every number and id in it is from this change's output; no password, token or key.

## 7. The repository says where it stands

- [x] 7.1 Update `README.md`: status (phase 3, the bridge is ITB's default, the Python adapter the reference), a
  section pointing to `itb/README.md`, the sentences that send the reader to `maestro-tutorial/itb` for the
  parameter and for `run-iua-person.sh`. Verify: no sentence says the Python adapter is the default;
  `check-public.sh` is green.
- [x] 7.2 Update `openspec/config.yaml`: the context (the net and the ITB setup are in `itb/`, the Python adapter
  is the reference on 8160) and the apply guidance (the parameter is left at `http://host.docker.internal:8161`;
  use `itb/use-adapter.sh`). Verify: `openspec validate --strict` is green and the file parses.
- [x] 7.3 Final checks and commit: `mvn install` green, `openspec validate add-test-suite-and-switch --strict`,
  `itb/check-public.sh` on the tree and on the commits not pushed, `git status` clean. Report to the driver: the
  commits, the parameter's value, that the bridge is stopped and what that means for ITB until one is started,
  whether the stub was published, and the two lists of design.md (*What maestro-tutorial needs afterwards*,
  *Documents outside this repository*) with anything the runs added to them.

## Workflow follow-up

- The driver reviews, makes the changes in `maestro-tutorial` and the workspace documents from the two lists, and
  confirms or reverses the parameter's value.
- Archive the change after the review (`/opsx:archive add-test-suite-and-switch`).
- Push is the driver's.
