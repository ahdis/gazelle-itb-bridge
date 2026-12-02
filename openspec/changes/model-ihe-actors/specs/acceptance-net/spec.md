# Spec Delta: acceptance-net

## MODIFIED Requirements

### Requirement: The test suite gazelleSim

The repository SHALL hold the test suite `gazelleSim` with the test cases `helloGazelle`,
`helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest`, `iuaHcpTokenPerson`, `mcsdDirectory`, `iuaAsHcpBasicToken`,
`iuaRsAcceptsValidTokens`, `oidcIdpCodeFlow` and `oidcRpCodeFlowPerson`. Every file SHALL be valid against
`schema/gitb_tdl.xsd` (elements `testsuite` and `testcase`). Every messaging step and every delegated `interact`
SHALL address its handler as `$DOMAIN{GazelleSimAdapter}` with `handlerApiType="REST"`, and a simulator as a
`$DOMAIN{…}` parameter. The suite SHALL declare the actors of the table below (`gitb_core.xsd`, `Actor`), and each
test case SHALL take exactly one of them as its SUT actor (`TestRole`, `role="SUT"`) and the simulator as its one
simulated actor:

| Actor id | Name | SUT actor of |
|---|---|---|
| `MaestroSUT` | Demo (no system under test) | `helloGazelle`, `helloGazelleUnknownSequence`, `iuaHcpTokenSelfTest` |
| `IuaAuthorizationClient` | CH:IUA Authorization Client | `iuaHcpTokenPerson` |
| `IuaAuthorizationServer` | CH:IUA Authorization Server | `iuaAsHcpBasicToken` |
| `IuaResourceServer` | CH:IUA Resource Server | `iuaRsAcceptsValidTokens` |
| `OidcIdentityProvider` | ch-oidc Identity Provider | `oidcIdpCodeFlow` |
| `OidcRelyingParty` | ch-oidc Relying Party | `oidcRpCodeFlowPerson` |
| `McsdDirectory` | mCSD Directory | `mcsdDirectory` |
| `GazelleSimulator` | Gazelle simulator | none (simulated actor of every test case) |

#### Scenario: The suite is checked without ITB

- **WHEN** the repository's tests run
- **THEN** each of the ten files validates against the schema, the suite lists exactly the nine test cases that
  have a file, no file contains an adapter or simulator address, and each test case's SUT actor is the one of the
  table

#### Scenario: The inputs are the bridge's

- **WHEN** a `send` step of the suite names the inputs `simulator`, `operation`, `sequenceId`, `simulationId` or
  `timeoutSeconds`
- **THEN** each of them is an input of the bridge's module definition (`GET /getModuleDefinition`), and the outputs
  the test cases read (`outcome`, `simulationId`, `instruction`, `result`, `completed`) are outputs it declares

#### Scenario: One simulator parameter per test case

- **WHEN** the test cases are read
- **THEN** `iuaAsHcpBasicToken` addresses `$DOMAIN{IuaClientSimulator}`, `iuaRsAcceptsValidTokens`
  `$DOMAIN{IuaRsChecker}`, `oidcIdpCodeFlow` `$DOMAIN{OidcRpSimulator}`, `oidcRpCodeFlowPerson`
  `$DOMAIN{OidcIdpSimulator}`, `iuaHcpTokenPerson` and `iuaHcpTokenSelfTest` `$DOMAIN{IuaAsSimulator}`,
  `mcsdDirectory` `$DOMAIN{McsdSimulator}`, and the two Hello Gazelle test cases `$DOMAIN{HelloGazelleSimulator}`

#### Scenario: The sequences are unchanged

- **WHEN** a test case is compared with its version before this change
- **THEN** its sequence, its inputs to the bridge, its variables and its dialogs' fields are the same; only actors,
  names, the `from`/`to` of its steps and its step descriptions differ

### Requirement: Deploying the suite to an existing ITB

`deploy-suite.sh` SHALL deploy the suite as it is in the working tree to the specification given by its API key
(`POST /api/rest/testsuite/deploy`) and set the domain parameters `GazelleSimAdapter`, `HelloGazelleSimulator`,
`IuaAsSimulator`, `McsdSimulator`, `IuaClientSimulator`, `IuaRsChecker`, `OidcRpSimulator` and `OidcIdpSimulator`,
creating one that is missing and updating one that exists (`PUT` and `POST /api/rest/configure/domain`). Before the
deploy it SHALL make sure each SUT actor of the suite exists in the specification with its identifier, name and
the API key of `env.sh`, creating one that is missing and leaving one that exists. After the deploy it SHALL make
sure the system of `env.sh` has a conformance statement for each of them. It SHALL first check that the
specification exists (`GET /api/rest/specification/{specification}`) and change nothing if it does not.

#### Scenario: The default adapter address

- **WHEN** `deploy-suite.sh` runs with no adapter address given
- **THEN** `GazelleSimAdapter` is `http://host.docker.internal:8161` afterwards

#### Scenario: The default simulator addresses

- **WHEN** `deploy-suite.sh` runs with no simulator address given
- **THEN** `IuaClientSimulator` is `http://127.0.0.1:8103`, `IuaRsChecker` `http://127.0.0.1:8104`,
  `OidcRpSimulator` `http://127.0.0.1:8092` and `OidcIdpSimulator` `http://127.0.0.1:8093` afterwards, and the
  three other simulator parameters have the values of before

#### Scenario: An ITB set up before this change

- **WHEN** `deploy-suite.sh` runs against an ITB whose specification has only the actor `MaestroSUT` and whose
  system has only its statement
- **THEN** afterwards the specification has the seven SUT actors of the suite, each with the key of `env.sh` and
  none twice, the system has a statement for each, and the sessions of before are still listed

#### Scenario: A parameter that exists already

- **WHEN** `deploy-suite.sh` runs a second time against the same instance
- **THEN** it succeeds, the suite is deployed again under the same ids, the eight parameters have the values of
  the second run, and no actor or statement is created twice

#### Scenario: An unknown specification

- **WHEN** the specification key is not known to the ITB
- **THEN** the script exits non-zero and has deployed nothing, created no actor and set no parameter

### Requirement: Setting up a fresh ITB

`docker-compose.yml` and `setup-itb.sh` SHALL bring a fresh ITB 1.30.0 to the state the run scripts expect: a
domain, a community with the automation API enabled, a specification, the seven SUT actors of the suite, an
organisation, a system with a conformance statement for each actor, with the API keys the run scripts use by
default, and the suite and parameters as `deploy-suite.sh` sets them. The ports of the instance SHALL be
configurable, and the ports SHALL be published on loopback only.

#### Scenario: From nothing to a passing run

- **WHEN** a reader starts ITB from the repository's compose file, runs `setup-itb.sh`, starts the bridge and the
  Hello Gazelle simulator, and runs `TEST_CASES=helloGazelle itb/run-gazelle-sim.sh`
- **THEN** the test case ends with SUCCESS

#### Scenario: Next to another ITB

- **WHEN** the instance is started with other ports while another ITB holds 9000 and 8080
- **THEN** both run, and the other instance's containers and data are untouched

## ADDED Requirements

### Requirement: Each test case names the actors it shows

Each test case SHALL show its simulated actor under the simulator's name and role (`TestRole`, attribute `name`).
Each `interact` SHALL be bound to the test case's SUT actor (`UserInteraction`, attribute `with`), and a test case
with an `interact` SHALL name the person's lane *Person at the &lt;SUT actor's name&gt;* (`Roles`, attribute
`userName`). ITB's diagram then names the system under test, the person acting for it and the simulator:

| Test case | Simulated actor shown as |
|---|---|
| `helloGazelle`, `helloGazelleUnknownSequence` | Hello Gazelle simulator |
| `iuaHcpTokenPerson`, `iuaHcpTokenSelfTest` | Authorization Server simulator (B) |
| `iuaAsHcpBasicToken` | Client simulator (C) |
| `iuaRsAcceptsValidTokens` | Resource Server checker (D) |
| `oidcIdpCodeFlow` | ch-oidc Relying Party simulator |
| `oidcRpCodeFlowPerson` | ch-oidc Identity Provider simulator |
| `mcsdDirectory` | mCSD Data Source simulator |

No lane of any test case SHALL be named *System under test* or *Gazelle simulator*.

#### Scenario: The person's test case in the user interface

- **WHEN** a vendor opens `iuaHcpTokenPerson` in ITB's user interface
- **THEN** the diagram's lanes read *Authorization Server simulator (B)*, *SUT* with *CH:IUA Authorization Client*,
  *USER* with *Person at the CH:IUA Authorization Client*, and *Test Engine*

#### Scenario: A test case without a person

- **WHEN** a vendor opens `iuaAsHcpBasicToken`
- **THEN** the diagram has a lane *Client simulator (C)* and a SUT lane *CH:IUA Authorization Server*, and its
  dialog *Name the Authorization Server under test* is drawn in a USER lane *Person at the CH:IUA Authorization
  Server*

#### Scenario: A test case without a dialog

- **WHEN** a vendor opens `mcsdDirectory`
- **THEN** the diagram has no USER lane

### Requirement: The diagram follows the real traffic

In every test case, the steps that set up and resume a simulation SHALL NOT be drawn as messages to the SUT actor.
They SHALL be drawn on the simulator's lane, as calls the test bed makes to the simulator. The step that waits for
the simulator's report SHALL be drawn as the exchange the report grades, from the side that sends the graded
requests to the side that answers them, and its description SHALL name that exchange and the simulator that grades
it:

| Test case | Report's step drawn from → to |
|---|---|
| `iuaHcpTokenPerson` | CH:IUA Authorization Client → Authorization Server simulator (B) |
| `oidcRpCodeFlowPerson` | ch-oidc Relying Party → ch-oidc Identity Provider simulator |
| `iuaAsHcpBasicToken` | Client simulator (C) → CH:IUA Authorization Server |
| `iuaRsAcceptsValidTokens` | Resource Server checker (D) → CH:IUA Resource Server |
| `oidcIdpCodeFlow` | ch-oidc Relying Party simulator → ch-oidc Identity Provider |
| `mcsdDirectory` | mCSD Data Source simulator → mCSD Directory |
| `helloGazelle`, `iuaHcpTokenSelfTest` | on the simulator's lane (no vendor system takes part) |

#### Scenario: The person's test case

- **WHEN** `iuaHcpTokenPerson` is opened in ITB's user interface
- **THEN** *Set up* and *Resume* are on (B)'s lane, no arrow before the report's step points at the Authorization
  Client, and the report's step is an arrow from the Authorization Client to (B) whose label names ITI-71 and (B)

#### Scenario: A simulator that sends the requests

- **WHEN** `iuaRsAcceptsValidTokens` is opened
- **THEN** the report's step is an arrow from (D) to the Resource Server whose label names ITI-67 and (D)

### Requirement: A failed grade shows on the exchange it grades

When a simulator reports FAILED, the report's step SHALL end with FAILURE and list the simulator's error items, as
the bridge gives them (capability `simulation-messaging`, requirements *Result of the report* and *Items of the
report*). The verify step after it SHALL fail as before. The step that fails first SHALL be the arrow of the
graded exchange, not a step of the test bed.

#### Scenario: A failing Resource Server

- **WHEN** `iuaRsAcceptsValidTokens` runs against the reference Resource Server with a defect switched on
  (`EXPECT="iuaRsAcceptsValidTokens=FAILURE"` of `run-iua-rs.sh`)
- **THEN** the session ends with FAILURE, the arrow from (D) to the Resource Server is the first step with
  FAILURE, and its report has an error item for the failed transaction

#### Scenario: A setup the simulator refuses

- **WHEN** `helloGazelleUnknownSequence` runs
- **THEN** it fails at its set-up step on the simulator's lane, as before

### Requirement: A test case starts under its actor

Each run script SHALL start a test case with the API key of the test case's SUT actor (`POST /api/rest/tests/start`,
field `actor`), taken from `env.sh` and overridable there. A test case started under another actor SHALL not be
started by any script.

#### Scenario: The default part

- **WHEN** `itb/run-net.sh bridge` runs
- **THEN** every session it starts belongs to the conformance statement of the test case's own actor, and the
  summary is the one of before this change

#### Scenario: The two adapters

- **WHEN** `itb/run-net.sh bridge` and `itb/run-net.sh python` run one after the other
- **THEN** their summaries are identical

### Requirement: The walkthrough opens the statement of the test case's actor

The UI walkthrough (`itb/ui/`) SHALL open, for each test case it runs, the conformance statement of the test
case's SUT actor in the vendor's system, found by the actor's name.

#### Scenario: The person's test case

- **WHEN** `node itb/ui/iua-person.mjs` runs
- **THEN** it opens the statement *CH:IUA Authorization Client*, finds `iuaHcpTokenPerson` there, and ends with
  SUCCESS as before

#### Scenario: A test case under another actor

- **WHEN** `node itb/ui/alone.mjs iuaRsAcceptsValidTokens` runs
- **THEN** it opens the statement *CH:IUA Resource Server*, not the Demo statement
