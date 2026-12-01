# Spec Delta: acceptance-net

## MODIFIED Requirements

### Requirement: The test suite gazelleSim

The repository SHALL hold the test suite `gazelleSim` with the test cases `helloGazelle`,
`helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest`, `iuaHcpTokenPerson`, `mcsdDirectory`, `iuaAsHcpBasicToken`,
`iuaRsAcceptsValidTokens`, `oidcIdpCodeFlow` and `oidcRpCodeFlowPerson`. Every file SHALL be valid against
`schema/gitb_tdl.xsd` (elements `testsuite` and `testcase`). Every messaging step and every delegated `interact`
SHALL address its handler as `$DOMAIN{GazelleSimAdapter}` with `handlerApiType="REST"`, and a simulator as a
`$DOMAIN{…}` parameter.

#### Scenario: The suite is checked without ITB

- **WHEN** the repository's tests run
- **THEN** each of the ten files validates against the schema, the suite lists exactly the nine test cases that
  have a file, and no file contains an adapter or simulator address

#### Scenario: The inputs are the bridge's

- **WHEN** a `send` step of the suite names the inputs `simulator`, `operation`, `sequenceId`, `simulationId` or
  `timeoutSeconds`
- **THEN** each of them is an input of the bridge's module definition (`GET /getModuleDefinition`), and the outputs
  the test cases read (`outcome`, `simulationId`, `instruction`, `result`, `completed`) are outputs it declares

#### Scenario: One simulator parameter per new test case

- **WHEN** the four new test cases are read
- **THEN** `iuaAsHcpBasicToken` addresses `$DOMAIN{IuaClientSimulator}`, `iuaRsAcceptsValidTokens`
  `$DOMAIN{IuaRsChecker}`, `oidcIdpCodeFlow` `$DOMAIN{OidcRpSimulator}` and `oidcRpCodeFlowPerson`
  `$DOMAIN{OidcIdpSimulator}`, and the five existing test cases are unchanged byte for byte

### Requirement: Simulators that are not available can be left out explicitly

A test case whose simulator is not public SHALL be run by default. `SKIP_IUA=1` SHALL leave out the test cases that
need a ch-iua simulator, `SKIP_OIDC=1` those that need a ch-oidc simulator, and the output SHALL name each one left
out as skipped. Without them, a missing simulator, a missing reference system under test or a missing checkout of a
client SHALL be an error that names what is missing, not a silent omission.

#### Scenario: A reader without the private simulator

- **WHEN** `SKIP_IUA=1 SKIP_OIDC=1 itb/run-net.sh` runs
- **THEN** `helloGazelle`, `helloGazelleUnknownSequence` and the mCSD runs are run, and `iuaHcpTokenSelfTest`,
  both runs of `iuaHcpTokenPerson`, the timeout run, both runs of `iuaAsHcpBasicToken`, both runs of
  `iuaRsAcceptsValidTokens` and `oidcIdpCodeFlow` are listed as skipped

#### Scenario: The simulator is expected and missing

- **WHEN** `itb/run-iua-person.sh` runs without `SKIP_IUA` and no checkout of the ch-iua simulator is found
- **THEN** it exits non-zero before starting a session and names the variable `CH_IUA_SIMULATOR`

#### Scenario: The reference system under test is missing

- **WHEN** `itb/run-iua-rs.sh` runs without `SKIP_IUA`, the checker answers and nothing listens at the reference
  Resource Server's address
- **THEN** it exits `2` before starting a session and names the address and the variable that sets it

#### Scenario: Only ch-oidc is left out

- **WHEN** `SKIP_OIDC=1 itb/run-net.sh` runs with the ch-iua simulators available
- **THEN** every ch-iua run is run and `oidcIdpCodeFlow` is listed as skipped

### Requirement: Deploying the suite to an existing ITB

`deploy-suite.sh` SHALL deploy the suite as it is in the working tree to the specification given by its API key
(`POST /api/rest/testsuite/deploy`) and set the domain parameters `GazelleSimAdapter`, `HelloGazelleSimulator`,
`IuaAsSimulator`, `McsdSimulator`, `IuaClientSimulator`, `IuaRsChecker`, `OidcRpSimulator` and `OidcIdpSimulator`,
creating one that is missing and updating one that exists (`PUT` and `POST /api/rest/configure/domain`). It SHALL
first check that the specification exists (`GET /api/rest/specification/{specification}`) and change nothing if it
does not.

#### Scenario: The default adapter address

- **WHEN** `deploy-suite.sh` runs with no adapter address given
- **THEN** `GazelleSimAdapter` is `http://host.docker.internal:8161` afterwards

#### Scenario: The default simulator addresses

- **WHEN** `deploy-suite.sh` runs with no simulator address given
- **THEN** `IuaClientSimulator` is `http://127.0.0.1:8103`, `IuaRsChecker` `http://127.0.0.1:8104`,
  `OidcRpSimulator` `http://127.0.0.1:8092` and `OidcIdpSimulator` `http://127.0.0.1:8093` afterwards, and the
  three existing simulator parameters have the values of before

#### Scenario: Another simulator address

- **WHEN** `IUA_RS_CHECKER_URL=http://127.0.0.1:9104 itb/deploy-suite.sh` runs
- **THEN** `IuaRsChecker` is `http://127.0.0.1:9104` afterwards and `itb/run-iua-rs.sh`, started with the same
  variable, checks that address before it starts a session

#### Scenario: A parameter that exists already

- **WHEN** `deploy-suite.sh` runs a second time against the same instance
- **THEN** it succeeds, the suite is deployed again under the same ids, and the eight parameters have the values of
  the second run

#### Scenario: An unknown specification

- **WHEN** the specification key is not known to the ITB
- **THEN** the script exits non-zero and has deployed nothing and set no parameter

### Requirement: Showing that two adapters have not diverged

`run-net.sh <label>` SHALL run every script of one part of the net and write a summary named after the label: per
run the test case, its result, each step's description and result, and each report item's level and description,
with session ids, other generated identifiers, times and sizes removed. Two adapters have not diverged when their
summaries of the same part are identical. Any differing line SHALL count as diverged, unless the repository's
documentation names it as a deliberate difference.

#### Scenario: The same behaviour

- **WHEN** `run-net.sh bridge` ran against the bridge and `run-net.sh python` against the Python adapter, with the
  same ITB and simulators
- **THEN** `diff` of the two summaries prints nothing

#### Scenario: A difference

- **WHEN** one adapter reports a step or a report item that the other does not, or with another result or text
- **THEN** the summaries differ in that line, and the comparison is recorded as diverged with the line

#### Scenario: The same summary twice

- **WHEN** `run-net.sh` runs twice through the same adapter with the same simulators and reference systems
- **THEN** `diff` of the two summaries prints nothing: no line of a new run carries a port, a key id, an issuer or
  another value that changes from run to run

## ADDED Requirements

### Requirement: A test case asks for the system under test

Each of the four new test cases SHALL begin with an `interact` step (`schema/gitb_tdl.xsd`, complex type
`UserInteraction`) whose `request`s ask for the system under test's values, each bound to a test case variable that
a start call can set with `inputMapping`. Its setup `send` SHALL pass exactly those values and the test case's
fixed ones as inputs. A variable's default SHALL be the value of the reference system under test, or empty.

#### Scenario: A boolean's default

- **WHEN** a vendor starts a new test case and changes nothing in its dialog
- **THEN** `self_test` and `fixture_loaded` are sent as `false`, the simulator's own default: a self-test, which
  excuses the reference system's recorded deviations, is never the default

#### Scenario: The Authorization Server's values

- **WHEN** `iuaAsHcpBasicToken` is started
- **THEN** it asks for the metadata URL of the Authorization Server, the resource the token is requested for and
  whether this is a self-test, and its setup for the sequence `HCP Basic Token` carries `metadata_url`, `resource`
  and `self_test` (a boolean) and no other simulation parameter

#### Scenario: The Resource Server's values

- **WHEN** `iuaRsAcceptsValidTokens` is started
- **THEN** it asks for the FHIR base URL, the issuer name and whether the reference fixture is loaded, and its
  setup for `Accepts Valid Tokens` carries `base_url`, `issuer_name`, `fixture_loaded` (a boolean) and
  `key_wait_seconds`

#### Scenario: The identity provider's values

- **WHEN** `oidcIdpCodeFlow` is started
- **THEN** it asks for the discovery URL, the client id, the redirect URI, the test user, its password, the user's
  GLN and whether this is a self-test, and its setup for `Authorization Code Flow` carries `discovery_url`,
  `client_id`, `redirect_uri`, `username`, `password`, `gln` and `self_test` (a boolean)

#### Scenario: Started over the REST API

- **WHEN** a start call gives every asked value in `inputMapping`
- **THEN** the session runs to its end without anyone at ITB's user interface, as `iuaHcpTokenPerson` does with
  its onboarding values

### Requirement: Test cases that run alone resume without a person

`iuaAsHcpBasicToken`, `iuaRsAcceptsValidTokens` and `oidcIdpCodeFlow` SHALL, after the setup, write the
simulator's instruction to the session log, resume the simulation, wait for the report and succeed only when the
simulator reported `PASSED`. They SHALL have no acknowledgement step.

#### Scenario: Against a conformant system

- **WHEN** the simulator reports `PASSED`
- **THEN** the session ends with SUCCESS, and its report has the steps setup, resume, the wait for the report and
  the check, in that order after the dialog

#### Scenario: The system could not be graded

- **WHEN** the simulator reports `UNDEFINED` because the system under test did not answer
- **THEN** the session does not end with SUCCESS

### Requirement: The relying party's test case keeps the three ways to run

`oidcRpCodeFlowPerson` SHALL ask for the relying party's values, set up `Authorization Code Flow`, show the
simulator's instruction in an acknowledgement `interact`, then resume and wait for the report. It SHALL have the
variables `skipInteractions`, `delegateInteractions` and `acknowledgeTimeout` with the meaning and defaults they
have in `iuaHcpTokenPerson`.

#### Scenario: The relying party's values

- **WHEN** it is started
- **THEN** it asks for the `client_id`, the redirect URI and the JWKS URL, and its setup carries `client_id`,
  `redirect_uri` and `client_jwks_uri`

#### Scenario: Delegated and nobody acknowledges

- **WHEN** it is started with `delegateInteractions` = `true` and nobody completes the pending interaction within
  `acknowledgeTimeout`
- **THEN** the session ends with FAILURE and its report has no resume step

#### Scenario: Started in the user interface

- **WHEN** a person starts it in ITB's user interface, fills the dialog, reads the instruction, logs in at the
  relying party and closes the dialog
- **THEN** the simulation is resumed and the session ends with the simulator's verdict

#### Scenario: Started over the REST API with the acknowledgement skipped

- **WHEN** it is started with `skipInteractions` = `true` and a relying party logs in once its client exists in
  the realm
- **THEN** the session ends with SUCCESS and its report has no acknowledgement step

### Requirement: No key and no vendor password passes through the suite

No test case SHALL ask for or send a private key. The only password a test case sends SHALL be the test user's in
`oidcIdpCodeFlow`, which its simulator requires for a form login: its `request` SHALL have `inputType="SECRET"`
(`schema/gitb_core.xsd`, `InputRequestInputType`), the variable SHALL have no default, and no tracked file SHALL
hold a value for it. A run script SHALL take it from `OIDC_TEST_PASSWORD` and SHALL NOT print it or write it to
`itb/out/`.

#### Scenario: The password is not given

- **WHEN** `itb/run-oidc-idp.sh` runs without `OIDC_TEST_PASSWORD` and without `SKIP_OIDC`
- **THEN** it exits `2` before it starts a session and names the variable

#### Scenario: After a run

- **WHEN** `itb/run-oidc-idp.sh` has run with the password in its environment
- **THEN** neither its output nor a file in `itb/out/` contains the password

#### Scenario: The other test cases

- **WHEN** the three other new test cases are read
- **THEN** none has a variable, a `request` or an input named `password` or holding a key

### Requirement: A script checks the realm's mode

The mode of the ch-oidc realm on 8091 is *default* when the `issuer` of its discovery document is the realm's own
address, *facade* otherwise. A run script that needs the realm SHALL read the mode before it starts a session and,
when it is not the one it needs, SHALL start nothing, exit `2` and name the mode found, the mode needed and the
command that switches it. A script SHALL NOT switch the mode.

#### Scenario: Which script needs which mode

- **WHEN** the run scripts are read
- **THEN** `run-oidc-rp.sh` checks for the facade mode, and `run-iua-as.sh`, `run-oidc-idp.sh`,
  `run-iua-person.sh`, `run-timeout.sh` and, for `iuaHcpTokenSelfTest`, `run-gazelle-sim.sh` check for the
  default mode

#### Scenario: The realm is in the default mode

- **WHEN** `itb/run-oidc-rp.sh` runs while the realm's issuer is its own address
- **THEN** it exits `2` without a call to ITB and says that the realm is in the default mode and it needs the
  facade

#### Scenario: The realm is in the facade mode

- **WHEN** `itb/run-iua-as.sh` runs while the realm's issuer is the IdP simulator's address
- **THEN** it exits `2` without a call to ITB and says so

#### Scenario: The realm does not answer

- **WHEN** nothing listens at the realm's address and a script that needs the realm runs without its skip variable
- **THEN** it exits `2` and names the realm's address

### Requirement: The Authorization Server run

`itb/run-iua-as.sh` SHALL run `iuaAsHcpBasicToken` against the reference Authorization Server with `self_test`,
expecting SUCCESS, and once against an address where nothing listens, expecting that the session does not succeed
and fails at the step that checks the simulator's result. It SHALL exit `0` only if both results are the expected
ones. `SKIP_IUA=1` SHALL leave both out and list them as skipped.

#### Scenario: Against the reference Authorization Server

- **WHEN** the client simulator, the reference Authorization Server started for a self-test and the realm in the
  default mode run, and `itb/run-iua-as.sh` is started
- **THEN** the first session ends with SUCCESS with a report item of the transaction `ch-iua HCP Basic Token` and
  one `validation ch-iua-authorization-server@…: PASSED`, the second does not succeed, and the script exits `0`

#### Scenario: Another Authorization Server

- **WHEN** `IUA_AS_METADATA_URL` names another metadata URL and `IUA_AS_SELF_TEST=false` is set
- **THEN** the first run goes against that address without `self_test`

### Requirement: The Resource Server run

`itb/run-iua-rs.sh` SHALL run `iuaRsAcceptsValidTokens` against the reference Resource Server (by default
`http://127.0.0.1:8105/fhir`, issuer name `reference`, fixture loaded), expecting SUCCESS, and once against an
address where nothing listens with `key_wait_seconds` = `5`, expecting that the session does not succeed. It SHALL
exit `0` only if both results are the expected ones. `SKIP_IUA=1` SHALL leave both out and list them as skipped.

#### Scenario: Against the reference Resource Server

- **WHEN** the checker and the reference Resource Server run and `itb/run-iua-rs.sh` is started
- **THEN** the first session ends with SUCCESS with a report item of the transaction `ch-iua Accepts Valid Tokens`
  and one `validation ch-iua-resource-server@…: PASSED`, the second does not succeed, and the script exits `0`

#### Scenario: One run after the other

- **WHEN** the script starts its second run
- **THEN** the first session has ended: the checker allows one live session per issuer name

### Requirement: The identity provider run

`itb/run-oidc-idp.sh` SHALL run `oidcIdpCodeFlow` against the realm with `self_test` and the form login, expecting
SUCCESS, and SHALL exit `0` only then. `SKIP_OIDC=1` SHALL leave it out and list it as skipped.

#### Scenario: Against the realm

- **WHEN** the ch-oidc RP simulator and the realm in the default mode run, and `itb/run-oidc-idp.sh` is started
  with `OIDC_TEST_PASSWORD` set
- **THEN** the session ends with SUCCESS with a report item of the transaction
  `ch-openid-connect Authorization Code Flow` and one `validation ch-oidc-identity-provider@…: PASSED`, and the
  script exits `0`

### Requirement: The relying party run

`itb/run-oidc-rp.sh` SHALL run `oidcRpCodeFlowPerson` with the acknowledgement skipped, for the relying party
named by `OIDC_RP_CLIENT_ID`, `OIDC_RP_REDIRECT_URI` and `OIDC_RP_JWKS_URI` (by default the stand-in relying party
of ch-oidc-simulator), expecting SUCCESS, and SHALL exit `0` only then. It SHALL NOT start a relying party: it
checks that the JWKS URL answers from this machine and exits `2` otherwise. `SKIP_OIDC=1` SHALL leave it out and
list it as skipped.

#### Scenario: The stand-in logs in

- **WHEN** the realm is in the facade mode, the ch-oidc IdP simulator and the stand-in relying party run, and
  `itb/run-oidc-rp.sh` is started
- **THEN** the session ends with SUCCESS with a report item of the transaction
  `ch-openid-connect Authorization Code Flow` and one validation item that is `PASSED`, and the script exits `0`

#### Scenario: No relying party

- **WHEN** nothing answers at the JWKS URL
- **THEN** the script exits `2` before starting a session and says how the stand-in is started

### Requirement: The net has a default part and a facade part

`run-net.sh` SHALL run, without `REALM` or with `REALM=default`, the scripts that need the realm in the default
mode or no realm: the five of before, then `run-iua-as.sh`, `run-iua-rs.sh` and `run-oidc-idp.sh`. With
`REALM=facade` it SHALL run `run-oidc-rp.sh` only. Each part writes the summary of its label and exits `0` only if
each of its scripts did. Any other value of `REALM` SHALL be refused before anything runs.

#### Scenario: The default part

- **WHEN** `itb/run-net.sh bridge` runs with everything the default part needs
- **THEN** it exits `0`, and the summary's lines for the five scripts of before are those of the summary before
  this change, followed by the sections of the three new scripts

#### Scenario: The facade part

- **WHEN** `REALM=facade itb/run-net.sh bridge-facade bridge` runs with the realm in the facade mode
- **THEN** it exits `0` and `itb/out/net-bridge-facade.txt` has the one section of `run-oidc-rp.sh`

#### Scenario: The default part in the wrong mode

- **WHEN** `itb/run-net.sh bridge` runs while the realm is in the facade mode
- **THEN** it exits `2` before it runs a script and says that the default part needs the default mode

#### Scenario: An unknown part

- **WHEN** `REALM=both itb/run-net.sh x` runs
- **THEN** it exits `2` and has run nothing

### Requirement: The new runs can require progress

With `EXPECT_PROGRESS=1`, each of the four new run scripts SHALL, after a session that was expected to succeed has
ended, count the entries of ITB's session log that begin with a simulator label, print the count, and exit non-zero
when there is none, as `run-iua-person.sh` does. Without the variable a script's output and exit status SHALL NOT
depend on progress.

#### Scenario: A simulator that reports progress

- **WHEN** `EXPECT_PROGRESS=1 itb/run-iua-rs.sh` runs through the bridge against a checker that declares
  `progress_url`
- **THEN** the script prints the number of progress entries of the successful session, at least one, and exits `0`

#### Scenario: A simulator that does not yet

- **WHEN** the same runs against a checker that does not declare `progress_url`
- **THEN** the test case ends with SUCCESS and the script exits non-zero, saying that the session log has no
  progress entry

#### Scenario: Not asked for

- **WHEN** a new script runs without `EXPECT_PROGRESS` through the Python reference adapter
- **THEN** its summary lines are those of the same run through the bridge

### Requirement: The walkthrough has a third part for test cases that run alone

`itb/ui/` SHALL have one script that runs a named test case of `iuaAsHcpBasicToken`, `iuaRsAcceptsValidTokens` and
`oidcIdpCodeFlow` as the vendor user: it fills the dialog with the values of the matching run script, the password
from `OIDC_TEST_PASSWORD`, and exits `0` only when the test case ends with SUCCESS.

#### Scenario: Progress in the open log

- **WHEN** the script runs with `ITB_UI_PROGRESS=1` against a simulator that reports progress
- **THEN** it opens *View log* once the session has started, leaves it open, and exits non-zero unless progress
  entries appear in it before the session ends

#### Scenario: The three test cases

- **WHEN** the script runs once per test case with the bridge as the adapter and the services of the default part
- **THEN** each run ends with SUCCESS, shows the report item of the simulator's transaction, and writes its
  screenshots to the ignored directory

#### Scenario: The password field

- **WHEN** the script fills the dialog of `oidcIdpCodeFlow`
- **THEN** the password's field is one that does not show what is typed, and no screenshot or log of the script
  holds the password

#### Scenario: A test case it does not know

- **WHEN** the script is started with another test case's name
- **THEN** it exits `2` before it opens a browser
