# acceptance-net Specification

## Purpose

Lets anyone with this repository test the bridge, or another adapter with the same two APIs, against a running
ITB: the test suite `gazelleSim`, the scripts that run it and state the expected results, the ITB setup that
deploys it, and the comparison that shows two adapters have not diverged.

Sources cited below: `schema/gitb_tdl.xsd` is the TDL schema in `eu.europa.ec.itb:gitb-types-specs` 1.30.0. The
ITB operations are those of ITB 1.30.0's REST API, as its own description at `GET /api/rest` lists them
(`/testsuite/deploy`, `/configure/domain`, `/specification/{specification}`, `/tests/start`, `/tests/status`). The
bridge's operations are those of the capabilities `simulation-messaging` and `interaction-relay`.

## Requirements

### Requirement: The test suite gazelleSim

The repository SHALL hold the test suite `gazelleSim` with the test cases `helloGazelle`,
`helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest`, `iuaHcpTokenPerson` and `mcsdDirectory`. Every file SHALL be
valid against `schema/gitb_tdl.xsd` (elements `testsuite` and `testcase`). Every messaging step and every delegated
`interact` SHALL address its handler as `$DOMAIN{GazelleSimAdapter}` with `handlerApiType="REST"`, and a simulator
as a `$DOMAIN{…}` parameter.

#### Scenario: The suite is checked without ITB

- **WHEN** the repository's tests run
- **THEN** each of the six files validates against the schema, the suite lists exactly the five test cases that
  have a file, and no file contains an adapter or simulator address

#### Scenario: The inputs are the bridge's

- **WHEN** a `send` step of the suite names the inputs `simulator`, `operation`, `sequenceId`, `simulationId` or
  `timeoutSeconds`
- **THEN** each of them is an input of the bridge's module definition (`GET /getModuleDefinition`), and the outputs
  the test cases read (`outcome`, `simulationId`, `instruction`, `result`, `completed`) are outputs it declares

### Requirement: The person's test case keeps its three ways to run

`iuaHcpTokenPerson` SHALL keep the variables `skipInteractions` (boolean, false), `delegateInteractions` (boolean,
false) and `acknowledgeTimeout` (number, 600000 ms), settable with the start call's `inputMapping`. The
acknowledgement `interact` (`schema/gitb_tdl.xsd`, complex type `UserInteraction`) SHALL take `skipped`,
`handlerEnabled` and `timeout` from them, and the test case SHALL exit with failure, without a resume, when a
delegated acknowledgement did not answer `completed` = `true`.

#### Scenario: Started in the user interface

- **WHEN** a person starts the test case in ITB's user interface and sets no variable
- **THEN** ITB shows the onboarding dialog and the instructions dialog, and the adapter receives the messaging
  steps only

#### Scenario: Delegated and nobody acknowledges

- **WHEN** the test case is started with `delegateInteractions` = `true` and `acknowledgeTimeout` = `5000`, and
  nobody completes the pending interaction
- **THEN** the session ends with FAILURE after about five seconds, its report has no resume step, and the session
  log has a line saying the acknowledgement timed out

### Requirement: A script states and checks its expected results

Each run script SHALL start its test cases over ITB's REST API (`POST /api/rest/tests/start`), print for each
session the result with its steps and report items, and compare the result with the expected one. It SHALL exit
`0` only if every result is the expected one, and non-zero otherwise, naming the test case that differed.

#### Scenario: The expected failure is a pass

- **WHEN** `run-gazelle-sim.sh` runs and `helloGazelleUnknownSequence` ends with FAILURE at its setup step, the two
  other test cases with SUCCESS
- **THEN** the script exits `0`

#### Scenario: An unexpected result

- **WHEN** `run-mcsd.sh` runs and one of the seven Directory sequences ends with FAILURE
- **THEN** the script marks that line, runs the remaining sequences, and exits non-zero

#### Scenario: The timeout run

- **WHEN** `run-timeout.sh` runs and the session ends with FAILURE within fifteen seconds, without a resume step,
  and `GET /interactions?itbSession=<session>` at the adapter answers `[]` afterwards
- **THEN** the script exits `0`; if the session succeeded, took longer, resumed, or left an interaction pending, it
  exits non-zero and says which

### Requirement: The scripts default to the bridge and accept another adapter

The scripts SHALL address the adapter at `http://127.0.0.1:8161` unless `GAZELLE_SIM_ADAPTER` names another base
URL, and ITB at `http://localhost:9000` unless `ITB_URL` does. Before starting a session a script SHALL check that
the adapter answers `GET /getModuleDefinition` with `200`; if not, it SHALL start nothing, exit non-zero and print
how to start the bridge. A script SHALL NOT start or stop an adapter, ITB or a simulator.

#### Scenario: The bridge is not running

- **WHEN** a run script is started and nothing listens on 8161
- **THEN** it exits non-zero before any call to ITB, with the build and start commands of the bridge in its message

#### Scenario: Against the Python adapter

- **WHEN** `GAZELLE_SIM_ADAPTER=http://127.0.0.1:8160 itb/run-iua-person.sh` runs while ITB's parameter
  `GazelleSimAdapter` points at that adapter
- **THEN** the script reads and completes the pending interaction at `http://127.0.0.1:8160/interactions`

### Requirement: Simulators that are not available can be left out explicitly

A test case whose simulator is not public SHALL be run by default. `SKIP_IUA=1` SHALL leave out the test cases that
need the ch-iua simulator, and the output SHALL name each one left out as skipped. Without it, a missing simulator
or a missing checkout of its client SHALL be an error that names what is missing, not a silent omission.

#### Scenario: A reader without the private simulator

- **WHEN** `SKIP_IUA=1 itb/run-net.sh` runs
- **THEN** `helloGazelle`, `helloGazelleUnknownSequence` and the mCSD runs are run, and `iuaHcpTokenSelfTest`,
  both runs of `iuaHcpTokenPerson` and the timeout run are listed as skipped

#### Scenario: The simulator is expected and missing

- **WHEN** `itb/run-iua-person.sh` runs without `SKIP_IUA` and no checkout of the ch-iua simulator is found
- **THEN** it exits non-zero before starting a session and names the variable `CH_IUA_SIMULATOR`

### Requirement: Deploying the suite to an existing ITB

`deploy-suite.sh` SHALL deploy the suite as it is in the working tree to the specification given by its API key
(`POST /api/rest/testsuite/deploy`) and set the domain parameters `GazelleSimAdapter`, `HelloGazelleSimulator`,
`IuaAsSimulator` and `McsdSimulator`, creating one that is missing and updating one that exists
(`PUT` and `POST /api/rest/configure/domain`). It SHALL first check that the specification exists
(`GET /api/rest/specification/{specification}`) and change nothing if it does not.

#### Scenario: The default adapter address

- **WHEN** `deploy-suite.sh` runs with no adapter address given
- **THEN** `GazelleSimAdapter` is `http://host.docker.internal:8161` afterwards

#### Scenario: A parameter that exists already

- **WHEN** `deploy-suite.sh` runs a second time against the same instance
- **THEN** it succeeds, the suite is deployed again under the same ids, and the four parameters have the values of
  the second run

#### Scenario: An unknown specification

- **WHEN** the specification key is not known to the ITB
- **THEN** the script exits non-zero and has deployed nothing and set no parameter

### Requirement: Setting up a fresh ITB

`docker-compose.yml` and `setup-itb.sh` SHALL bring a fresh ITB 1.30.0 to the state the run scripts expect: a
domain, a community with the automation API enabled, a specification, the actor of the system under test, an
organisation, a system and its conformance statement, with the API keys the run scripts use by default, and the
suite and parameters as `deploy-suite.sh` sets them. The ports of the instance SHALL be configurable, and the ports
SHALL be published on loopback only.

#### Scenario: From nothing to a passing run

- **WHEN** a reader starts ITB from the repository's compose file, runs `setup-itb.sh`, starts the bridge and the
  Hello Gazelle simulator, and runs `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh`
- **THEN** the test case ends with SUCCESS

#### Scenario: Next to another ITB

- **WHEN** the instance is started with other ports while another ITB holds 9000 and 8080
- **THEN** both run, and the other instance's containers and data are untouched

### Requirement: Choosing the adapter

`use-adapter.sh` SHALL set the domain parameter `GazelleSimAdapter` to the address of the bridge (`bridge`,
`http://host.docker.internal:8161`), of the Python adapter (`python`, `http://host.docker.internal:8160`) or to a
given URL, and print the value it set. It SHALL change nothing else.

#### Scenario: Switching to the Python adapter and back

- **WHEN** `itb/use-adapter.sh python` runs, then `itb/use-adapter.sh bridge`
- **THEN** the next session after the first call reaches the adapter on 8160, the next one after the second call
  the bridge on 8161, without a restart of ITB

### Requirement: Showing that two adapters have not diverged

`run-net.sh <label>` SHALL run every script of the net and write a summary named after the label: per run the test
case, its result, each step's description and result, and each report item's level and description, with session
ids, other generated identifiers, times and sizes removed. Two adapters have not diverged when their summaries are
identical. Any differing line SHALL count as diverged, unless the repository's documentation names it as a
deliberate difference.

#### Scenario: The same behaviour

- **WHEN** `run-net.sh bridge` ran against the bridge and `run-net.sh python` against the Python adapter, with the
  same ITB and simulators
- **THEN** `diff` of the two summaries prints nothing

#### Scenario: A difference

- **WHEN** one adapter reports a step or a report item that the other does not, or with another result or text
- **THEN** the summaries differ in that line, and the comparison is recorded as diverged with the line

### Requirement: The UI walkthrough takes its credentials from the environment

The walkthrough SHALL log in to ITB's user interface with the user name in `ITB_VENDOR_USER` (default
`vendor@example.org`) and the password in `ITB_VENDOR_PASSWORD`. It SHALL NOT read a password from a file, print
it, or write it or the browser's session to disk. Without `ITB_VENDOR_PASSWORD` it SHALL exit non-zero before
opening a browser. Screenshots and logs SHALL go to a directory that the repository ignores.

#### Scenario: The two parts

- **WHEN** the walkthrough runs as the vendor user with the bridge as the adapter
- **THEN** *mCSD ITI-130 Directory* ends with SUCCESS without an interaction, *ch-iua HCP Token Request, run by a
  person* ends with SUCCESS after the script filled the onboarding dialog, read the instructions, closed the dialog
  and ran the client, and each script exits `0`

#### Scenario: No password given

- **WHEN** a walkthrough script is started without `ITB_VENDOR_PASSWORD`
- **THEN** it exits non-zero with a message naming the variable, and no file was written

### Requirement: The published files carry no secrets

No tracked file SHALL contain a private key, a token, a password or a path in a user's home directory. Keys that a
simulator generates SHALL be read from that simulator's work directory at run time, named by an environment
variable. `check-public.sh` SHALL exit non-zero if a tracked file or a commit not yet pushed breaks this rule.

#### Scenario: A clean tree

- **WHEN** `itb/check-public.sh` runs on the repository after this change
- **THEN** it exits `0`

#### Scenario: A home path slips in

- **WHEN** a tracked script contains an absolute path in a user's home directory
- **THEN** `itb/check-public.sh` exits non-zero and names the file and line

#### Scenario: Run output stays out

- **WHEN** the net and the walkthrough have run
- **THEN** `git status` shows no new file: summaries, client logs and screenshots are in an ignored directory

### Requirement: The published files do not depend on a private repository

No script, test suite file or compose file SHALL read from, write to or call into the repository
`maestro-tutorial`, and no tracked Markdown file SHALL link to a target outside the repository's directory.
`check-public.sh` SHALL exit non-zero if a tracked file breaks this rule. Naming a private repository in prose, as
the home of the reference adapter or of a simulator a test case needs, is allowed.

#### Scenario: A script reaches into the private repository

- **WHEN** a script under `itb/` uses a path that contains `maestro-tutorial`
- **THEN** `itb/check-public.sh` exits non-zero and names the file and line

#### Scenario: A prerequisite named in prose

- **WHEN** `itb/README.md` says that three test cases need the private ch-iua simulator and how to skip them
- **THEN** `itb/check-public.sh` exits `0`

### Requirement: The scripts send the tokens when they are set

With `BRIDGE_INTERACTIONS_TOKEN` set in a script's environment, every request of the scripts to the adapter's
`/interactions` SHALL carry `Authorization: Bearer <token>`; with `BRIDGE_MESSAGING_TOKEN` set, the scripts' check
of the adapter (`GET /getModuleDefinition`) SHALL carry that token. Without the variables the requests SHALL be as
before. A token SHALL NOT be printed or written to `itb/out/`.

#### Scenario: The person's run against a bridge with a token

- **WHEN** the bridge runs with an interactions token and `itb/run-iua-person.sh` is started with the same value in
  `BRIDGE_INTERACTIONS_TOKEN`
- **THEN** the run ends with SUCCESS, and neither its output nor a file in `itb/out/` contains the token

#### Scenario: The token is missing in the script's environment

- **WHEN** the bridge runs with an interactions token and `itb/run-iua-person.sh` is started without the variable
- **THEN** the script exits non-zero and says that the adapter refused the request (`401`)

#### Scenario: The Python reference adapter

- **WHEN** the variables are set and the net runs through the Python reference adapter, which knows no token
- **THEN** the results are those without the variables

### Requirement: The net runs against a bridge in a container

`itb/run-net.sh <label> <url>` SHALL run the whole net through a bridge in a container, on whatever host port it
is published, without a change to the test suite or to ITB's simulator parameters, and the summary SHALL be
identical to that of the bridge started as a jar and to that of the Python reference adapter.

#### Scenario: The container on another port

- **WHEN** the bridge's container is published on `127.0.0.1:8162` and `itb/run-net.sh container
  http://127.0.0.1:8162` runs
- **THEN** it exits `0`, ITB's parameter `GazelleSimAdapter` is `http://host.docker.internal:8162` during the run,
  and `diff itb/out/net-container.txt itb/out/net-bridge.txt` prints nothing

### Requirement: The restart run

`itb/run-restart.sh` SHALL show that a pending interaction survives a restart of the bridge's container: it starts
`iuaHcpTokenPerson` with the acknowledgement delegated, waits for the pending interaction, restarts the container
named in `BRIDGE_CONTAINER`, waits until the bridge is ready, checks that the interaction is listed with the same
id, completes it and runs the client. Expected: SUCCESS. It SHALL exit `0` only then.

#### Scenario: A restart before the acknowledgement

- **WHEN** `BRIDGE_CONTAINER=<name> itb/run-restart.sh` runs against a bridge in a container with a store on disk
- **THEN** the interaction listed after the restart has the id listed before it, the test session ends with
  SUCCESS, and the script exits `0`

#### Scenario: A bridge without a store

- **WHEN** the same run is made against a container whose sessions are in memory only
- **THEN** no interaction is listed after the restart and the script exits non-zero, saying so

#### Scenario: No container named

- **WHEN** `itb/run-restart.sh` is started without `BRIDGE_CONTAINER`
- **THEN** it exits `2` before it starts a test session, and restarts nothing

### Requirement: The restart run restarts only what it is told

`itb/run-restart.sh` SHALL restart the one container named in `BRIDGE_CONTAINER`, by that name, and nothing else:
no other container, no process by pattern, no compose project.

#### Scenario: Other containers

- **WHEN** the restart run has finished
- **THEN** every other container on the host has the start time it had before

### Requirement: The person's run can require progress

With `EXPECT_PROGRESS=1`, `run-iua-person.sh` SHALL, after the session has ended, count the entries of ITB's
session log that begin with a simulator label (`[…] ` after ITB's time and level), print the count, and exit
non-zero when there is none, even if the test case ended as expected. Without the variable the script SHALL behave
as before: the Python reference adapter forwards no progress.

#### Scenario: Through the bridge, against a simulator that reports progress

- **WHEN** `EXPECT_PROGRESS=1 itb/run-iua-person.sh` runs through the bridge against a ch-iua (B) that declares
  `progress_url`
- **THEN** the test case ends with SUCCESS, the script prints the number of progress entries, at least one, and
  exits `0`

#### Scenario: Through an adapter that forwards none

- **WHEN** `EXPECT_PROGRESS=1 itb/run-iua-person.sh` runs through the Python reference adapter
- **THEN** the script exits non-zero and says that the session log has no progress entry

#### Scenario: Not asked for

- **WHEN** `itb/run-iua-person.sh` runs without `EXPECT_PROGRESS`
- **THEN** its output and its exit status are those of before this capability

### Requirement: The walkthrough can check progress live

With `ITB_UI_PROGRESS=1`, the walkthrough of *ch-iua HCP Token Request, run by a person* SHALL open ITB's session
log ("View log") before it runs the client, leave it open, and exit non-zero unless progress entries appear in it
while the client runs and before the session ends, in the order of the client's steps given in
`ITB_UI_PROGRESS_STEPS`. Without `ITB_UI_PROGRESS` the walkthrough SHALL be the one of before.

#### Scenario: Entries arrive while the log is open

- **WHEN** the walkthrough runs with `ITB_UI_PROGRESS=1` through the bridge against a (B) that reports progress
- **THEN** the number of progress entries in the open log grows without the script touching the page, the first
  entry of each named step comes in the order given, the test case ends with SUCCESS and the script exits `0`

#### Scenario: No entry arrives

- **WHEN** the walkthrough runs with `ITB_UI_PROGRESS=1` and the open log shows no progress entry before the
  session ends
- **THEN** the script exits non-zero and says so

### Requirement: Progress does not make two adapters diverge

The summary of `run-net.sh` SHALL NOT contain entries of ITB's session log, so that an adapter that forwards
progress and one that does not have identical summaries. The repository's documentation SHALL name this as the one
deliberate difference between the bridge and the Python reference adapter.

#### Scenario: The net through both adapters, with a simulator that reports progress

- **WHEN** `run-net.sh` ran through the bridge and through the Python adapter against a (B) that declares
  `progress_url`
- **THEN** `diff` of the two summaries prints nothing, and neither summary has a line of the session log
