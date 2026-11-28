# simulation-messaging Specification

## Purpose

Lets an ITB test case drive a Gazelle Simulation Service API simulator: the bridge is a GITB REST messaging service
towards ITB and a Simulation Service API client towards the simulator, and returns the simulator's SimulationReport
to ITB as a GITB TAR.

Sources cited below: `rest/gitb_ms.json` and `rest/gitb_client.json` are the OpenAPI documents in
`eu.europa.ec.itb:gitb-types-specs` 1.30.0; the Java classes are in `net.ihe.gazelle:simulation-jaxrs-api`,
`simulation-api` and `simulation` 0.3.0 (`../core/simulation-service-api`).

## Requirements

### Requirement: Module definition

The bridge SHALL answer `GET /getModuleDefinition` with `200` and a `GetModuleDefinitionResponse`
(`rest/gitb_ms.json`, schema `MessagingModule`) whose inputs are `simulator`, `operation`, `sequenceId`,
`simulationId`, `timeoutSeconds`, `interaction`, `itbSession` and `instruction`, and whose outputs are `httpStatus`,
`outcome`, `simulationId`, `instruction`, `result`, `report` and `completed`. Every input SHALL be declared optional
(`use` = `O`, schema `UsageEnumeration`).

#### Scenario: The definition is served

- **WHEN** a client sends `GET /getModuleDefinition`
- **THEN** the answer is `200` with content type `application/json` and a `module` with the eight inputs and seven
  outputs named above

#### Scenario: No input is required

- **WHEN** the module definition is read
- **THEN** every entry of `module.inputs` has `use` equal to `O`, so that ITB, which checks the inputs of every step
  against this list, accepts a `receive` step that has none of them

### Requirement: Session initiation

The bridge SHALL answer `POST /initiate` (`rest/gitb_ms.json`, schemas `InitiateRequest` and `InitiateResponse`)
with `200` and a new, unique `sessionId`, and SHALL keep for that session the Test Bed callback address from the
request header `Gitb-Reply-To` (parameter `GitbReplyTo`).

#### Scenario: A session is created

- **WHEN** ITB sends `POST /initiate` with the header `Gitb-Reply-To: http://itb/callback`
- **THEN** the answer is `200` with a `sessionId` not used by any other session, and a later report for that session
  is sent to `http://itb/callback/notifyForMessage`

### Requirement: Transactions and end of session

The bridge SHALL answer `POST /beginTransaction`, `POST /endTransaction` and `POST /finalize` with `204`
(`rest/gitb_ms.json`). After `finalize` the session named in `FinalizeRequest.sessionId` SHALL no longer exist: its
waiting `receive` calls and buffered reports are dropped.

#### Scenario: Transaction calls are accepted

- **WHEN** ITB sends `POST /beginTransaction` or `POST /endTransaction` for a session
- **THEN** the answer is `204` with no body

#### Scenario: A report after finalize is refused

- **WHEN** ITB sends `POST /finalize` for a session and the simulator then posts a report for it
- **THEN** `finalize` is answered `204`, the report is answered `404`, and nothing is sent to ITB

### Requirement: Simulation setup

On `POST /send` (`rest/gitb_ms.json`, schema `SendRequest`) whose input `operation` is absent or `setup`, the bridge
SHALL send `POST {simulator}/simulation/v1/simulations?callback=<callback URL>` (`SimulationAPI.setup`) with a
`SimulationRequestDTO` body: `sequenceId` from the input of that name, `timeoutSeconds`, and the simulation
parameters.

#### Scenario: Setup reaches the simulator

- **WHEN** ITB sends `send` with the inputs `simulator` = `http://127.0.0.1:8081`, `sequenceId` = `Hello Gazelle`
  and `message` = `Hello`
- **THEN** the simulator receives `POST /simulation/v1/simulations` with a `callback` query parameter and the body
  `sequenceId` = `Hello Gazelle`, `timeoutSeconds` = `120`, `simulationParameters` =
  `[{"name": "message", "value": "Hello", "type": "TEXT"}]`

#### Scenario: A trailing slash on the simulator address

- **WHEN** the input `simulator` is `http://127.0.0.1:8081/`
- **THEN** the request goes to `http://127.0.0.1:8081/simulation/v1/simulations`

### Requirement: Simulation parameters from the inputs

Every input of a setup `send` other than the control inputs `simulator`, `operation`, `sequenceId`, `simulationId`
and `timeoutSeconds` SHALL become one simulation parameter of the same name (`SimulationRequestDTO`,
`simulationParameters`), in the order of the inputs. An input of `type` `map` (`rest/gitb_ms.json`, schema
`AnyContent`) SHALL contribute its items instead of itself.

#### Scenario: Control inputs are not parameters

- **WHEN** a setup has the inputs `simulator`, `sequenceId`, `timeoutSeconds` and `message`
- **THEN** `simulationParameters` has the one entry `message`

#### Scenario: A map input contributes its items

- **WHEN** an input has `type` = `map` and the items `a` and `b`
- **THEN** `a` and `b` are treated as if they were inputs of the `send` themselves, and the map's own name is not a
  simulation parameter

### Requirement: Typed simulation parameters

Every simulation parameter the bridge sends SHALL carry a `type` of `TEXT`, `FILE` or `BOOLEAN` (`ParameterDTO`,
`ParameterType`), derived from the GITB input (`rest/gitb_ms.json`, schema `AnyContent`): `FILE` when
`embeddingMethod` is `BASE_64` or `type` is `binary`, with the value passed on base64 encoded as received;
`BOOLEAN` when `type` is `boolean`; `TEXT` otherwise.

#### Scenario: A string input

- **WHEN** an input has `type` = `string` or no type
- **THEN** the simulation parameter has `type` = `TEXT`

#### Scenario: A binary input

- **WHEN** an input has `embeddingMethod` = `BASE_64` and the value `QUJD`
- **THEN** the simulation parameter has `type` = `FILE` and `value` = `QUJD`

#### Scenario: A boolean input

- **WHEN** an input `self_test` has `type` = `boolean` and the value `true`
- **THEN** the simulation parameter is `{"name": "self_test", "value": "true", "type": "BOOLEAN"}`

### Requirement: Simulation timeout always sent

A setup request SHALL always carry `timeoutSeconds` (`SimulationRequestDTO`): the whole number of the input
`timeoutSeconds` when it is given, `120` otherwise. A simulator built on `net.ihe.gazelle:simulation` takes a missing
value as 0 and reports a timeout at once.

#### Scenario: The default

- **WHEN** a setup has no input `timeoutSeconds`
- **THEN** the request body has `timeoutSeconds` = `120`

#### Scenario: A timeout from the test case

- **WHEN** a setup has the input `timeoutSeconds` = `300` or `300.0`
- **THEN** the request body has `timeoutSeconds` = `300`

#### Scenario: A timeout that is not a positive number

- **WHEN** a setup has the input `timeoutSeconds` = `soon` or `0`
- **THEN** no request is sent to the simulator and the `send` is answered with a TAR of result `FAILURE` and an
  `ERROR` item naming the input

### Requirement: Callback URL shape

The `callback` query parameter of a setup SHALL be exactly
`<public base URL>/simulation/v1/report?session=<sessionId>`, URL-encoded as one query parameter value, where
`<sessionId>` is the bridge session of the `send` and `/simulation/v1/report` is `SimulationCallbackAPI.PATH`.
`SimulationCallbackImpl` takes what precedes that path as the base URL and what follows `?session=` as the session,
and fails the setup for any other shape.

#### Scenario: The callback of a setup

- **WHEN** the public base URL is `http://127.0.0.1:8161` and the session is `s1`
- **THEN** the decoded `callback` parameter is `http://127.0.0.1:8161/simulation/v1/report?session=s1`

### Requirement: Simulation resume

On `POST /send` whose input `operation` is `resume`, the bridge SHALL send
`POST {simulator}/simulation/v1/simulations/{simulationId}/resume` (`SimulationAPI.resume`) with the input
`simulationId`, and no simulation request.

#### Scenario: Resume reaches the simulator

- **WHEN** ITB sends `send` with `simulator`, `operation` = `resume` and `simulationId` = `abc`
- **THEN** the simulator receives `POST /simulation/v1/simulations/abc/resume`

### Requirement: Report of a send step

The bridge SHALL answer a `send` that reached the simulator with `200` and a `SendResponse` whose TAR
(`rest/gitb_ms.json`, schema `TAR`) has the context items `httpStatus`, `outcome`, `simulationId` and
`instruction`, and the result `SUCCESS` for a 2xx answer of the simulator. `outcome` is `SwitchToExecution` for
`201` and `AdditionalInstructions` for `202` (`SimulationAPI`); for another 2xx it is `AdditionalInstructions` when
the answer has an `instruction`, `SwitchToExecution` otherwise.

#### Scenario: The simulator returns additional instructions

- **WHEN** the simulator answers a setup with `202` and
  `{"outcome": "additional-instructions", "simulationId": "abc", "instruction": "Do this"}`
- **THEN** the TAR has result `SUCCESS` and the context `httpStatus` = `202`, `outcome` =
  `AdditionalInstructions`, `simulationId` = `abc`, `instruction` = `Do this`

#### Scenario: The simulator switches to execution

- **WHEN** the simulator answers a setup with `201` and `{"outcome": "switch-to-execution"}`
- **THEN** the TAR has result `SUCCESS` and the context `httpStatus` = `201`, `outcome` = `SwitchToExecution`,
  `simulationId` and `instruction` empty

#### Scenario: A resume keeps the simulation id

- **WHEN** the simulator answers a resume of simulation `abc` with `201` and a body without `simulationId`
- **THEN** the context has `simulationId` = `abc` and `outcome` = `SwitchToExecution`

### Requirement: A send that fails

The bridge SHALL answer a `send` that cannot succeed with `200` and a TAR of result `FAILURE` that has the same
four context items and at least one item of level `ERROR` saying why: the simulator's status and the start of its
answer when it answers outside 2xx, the cause when it cannot be reached, the name of the input when `simulator`,
`sequenceId` (setup) or `simulationId` (resume) is missing, the value when `operation` is neither `setup` nor
`resume`, the session when `sessionId` is unknown.

#### Scenario: The simulator refuses the setup

- **WHEN** the simulator answers a setup with `404` and a message that the sequence is unknown
- **THEN** the TAR has result `FAILURE`, `httpStatus` = `404`, an empty `outcome`, and an `ERROR` item that
  contains `404` and the message

#### Scenario: The simulator is unreachable

- **WHEN** nothing listens at the address in `simulator`
- **THEN** the TAR has result `FAILURE`, an empty `httpStatus`, and an `ERROR` item that says the simulator is
  unreachable

#### Scenario: The simulator input is missing

- **WHEN** a `send` has no input `simulator`
- **THEN** no request is sent and the TAR has result `FAILURE` with an `ERROR` item that names `simulator`

### Requirement: Waiting for the report

The bridge SHALL answer `POST /receive` (`rest/gitb_ms.json`, schema `ReceiveRequest`) with `204` at once and
remember the request's `callId` as waiting for the session's next simulation report. A `receive` that carries an
input `interaction` is a delegated `interact` step and SHALL NOT wait for a simulation report.

#### Scenario: A receive is registered

- **WHEN** ITB sends `receive` with `sessionId` and `callId` = `c1` and no report has arrived
- **THEN** the answer is `204`, and nothing is sent to ITB until a report arrives

#### Scenario: A receive of a delegated interaction

- **WHEN** ITB sends `receive` with an input `interaction` and a report for the session is buffered or arrives
- **THEN** the answer is `204` and the report is not delivered for that `callId`

### Requirement: Simulator callback

The bridge SHALL accept the simulator's report at `POST /simulation/v1/report?session=<sessionId>`
(`SimulationCallbackAPI`, body `SimulationReportDTO`), answering `404` for a session it does not know and, for a
session it knows, `200` when the body is a JSON object and `400` when it is not.

#### Scenario: A report for a known session

- **WHEN** the simulator posts a report with `session` equal to a session created by `initiate`
- **THEN** the answer is `200`

#### Scenario: A report for an unknown session

- **WHEN** the simulator posts a report with a `session` the bridge never created
- **THEN** the answer is `404` and nothing is sent to ITB

#### Scenario: A report the Gazelle model refuses

- **WHEN** the simulator posts `{"result": "WEIRD"}` or a report with `"initiator": null` for a known session
- **THEN** the answer is `200`

### Requirement: Delivery of the report to ITB

For each pair of a waiting `receive` and a report of the same session, in order of arrival on each side, the bridge
SHALL send `POST {Gitb-Reply-To}/notifyForMessage` (`rest/gitb_client.json`, schema `NotifyForMessageRequest`) with
the session's `sessionId`, the `callId` of the `receive` and the report as a TAR. The notification SHALL be sent
only after that `receive` has been answered. A report that arrives before its `receive` SHALL be kept and
delivered once the `receive` is in.

#### Scenario: The report arrives after the receive

- **WHEN** ITB sends `receive` with `callId` = `c1` and the simulator then posts a report
- **THEN** ITB's callback receives one `notifyForMessage` with that `sessionId`, `callId` = `c1` and a `report`

#### Scenario: The report arrives before the receive

- **WHEN** the simulator posts its report while the `send` that resumed the simulation is still open, and ITB sends
  `receive` with `callId` = `c1` afterwards
- **THEN** the report is answered `200`, nothing is sent to ITB before the `receive`, and after the `receive` was
  answered `204` ITB's callback receives one `notifyForMessage` with `callId` = `c1`

#### Scenario: The callback address ends with a slash

- **WHEN** the session's `Gitb-Reply-To` was `http://itb/callback/`
- **THEN** the notification goes to `http://itb/callback/notifyForMessage`

### Requirement: Result of the report

The TAR of a report SHALL have the result `SUCCESS` when the SimulationReport's `result` (`SimulationReportDTO`,
enum `Result`) is `PASSED` or `DONE`, `FAILURE` when it is `FAILED`, and `UNDEFINED` otherwise
(`rest/gitb_client.json`, schema `TestResultType`). Its context SHALL have the items `result` (as the simulator
reported it), `sequenceId`, and `report`: the SimulationReport as JSON text, with `mimeType` `application/json`.

#### Scenario: A passed simulation

- **WHEN** the report has `result` = `PASSED` and `sequenceId` = `Hello Gazelle`
- **THEN** the TAR has result `SUCCESS` and the context `result` = `PASSED`, `sequenceId` = `Hello Gazelle`, and a
  `report` item whose value parses to the JSON the simulator sent

#### Scenario: A completed simulation without a verdict

- **WHEN** the report has `result` = `DONE`
- **THEN** the TAR has result `SUCCESS` and the context `result` = `DONE`

#### Scenario: A failed simulation

- **WHEN** the report has `result` = `FAILED`
- **THEN** the TAR has result `FAILURE` and the context `result` = `FAILED`

#### Scenario: An undefined simulation

- **WHEN** the report has `result` = `UNDEFINED` or no `result`
- **THEN** the TAR has result `UNDEFINED` and the context `result` = `UNDEFINED`

### Requirement: Items of the report

The TAR of a report SHALL have, in the report's order, one item per transaction report (`TransactionReportDTO`):
its `transaction`, `result` and `note` joined by ` - `, at level `INFO` for `PASSED` or `DONE`, `ERROR` for
`FAILED`, `WARNING` otherwise. Each is followed by one item `validation <validationProfileId>: <validationResult>`
per validation report (`ValidationReportDTO`): `INFO` for `PASSED`, `ERROR` for `FAILED`, `WARNING` otherwise. The
TAR's counters SHALL count the items by level.

#### Scenario: A transaction with a validation

- **WHEN** the report has one transaction report `transaction` = `ITI-130`, `result` = `PASSED`, `note` = `ok` with
  one validation report `validationProfileId` = `p1`, `validationResult` = `PASSED`
- **THEN** the TAR's items are `ITI-130 - PASSED - ok` and `validation p1: PASSED`, both `INFO`, and the counters
  are 2 assertions, 0 warnings, 0 errors

#### Scenario: A failed transaction

- **WHEN** a transaction report has `transaction` = `ITI-130`, `result` = `FAILED` and
  `note` = `Invalid traceparent`
- **THEN** its item is `ITI-130 - FAILED - Invalid traceparent` at level `ERROR` and the counters have 1 error

#### Scenario: The validation content stays out of the items

- **WHEN** a validation report carries a `content` of many kilobytes
- **THEN** its item is the one line `validation <validationProfileId>: <validationResult>`, and the content is only
  in the context item `report`

### Requirement: Unexpected errors of the report

The TAR of a report SHALL have one item of level `ERROR` per entry of `unexpectedErrors`, of each transaction
report (`TransactionReportDTO`, after that transaction's items) and of the report itself (`SimulationReportDTO`,
last), with a description that starts with `unexpected error:` and carries the error.

#### Scenario: An unexpected error

- **WHEN** the report has an entry in `unexpectedErrors` with the message `boom`
- **THEN** the TAR has an `ERROR` item that starts with `unexpected error:` and contains `boom`, and the counters
  count it as an error

### Requirement: A report the Gazelle model refuses

A JSON object that `SimulationReportDTO` cannot read (for example a `result` outside the enum `Result`, or an
explicit `"initiator": null`) SHALL be mapped to a TAR by the same rules as any report, read from its JSON
properties of the same names. The TAR SHALL have in addition one item of level `WARNING` that says the report
did not conform to the model and why.

#### Scenario: A result outside the enum

- **WHEN** the simulator posts `{"result": "WEIRD", "sequenceId": "s"}` and a `receive` waits
- **THEN** ITB's callback receives a `notifyForMessage` whose TAR has result `UNDEFINED`, the context `result` =
  `WEIRD` and `sequenceId` = `s`, the context item `report` with the JSON as sent, and one `WARNING` item that
  names the reason

#### Scenario: A passed report with a null initiator

- **WHEN** the simulator posts a report with `result` = `PASSED` and one transaction report `transaction` =
  `ITI-130`, `result` = `PASSED`, `note` = `ok`, `"initiator": null`, with a validation report `p1` / `PASSED`
- **THEN** the TAR has result `SUCCESS`, the items `ITI-130 - PASSED - ok` and `validation p1: PASSED` at level
  `INFO`, and one `WARNING` item; the counters are 2 assertions, 1 warning, 0 errors

#### Scenario: Unexpected errors in such a report

- **WHEN** the simulator posts `{"result": "WEIRD", "unexpectedErrors": [{"message": "boom"}]}`
- **THEN** the TAR has an `ERROR` item that starts with `unexpected error:` and contains `boom`

### Requirement: A callback body that is not a JSON object

When the body posted to the callback of a known session is not a JSON object (not JSON, empty, an array or a
scalar), the bridge SHALL answer `400` and SHALL still deliver a report to ITB for the next waiting `receive`: a TAR
of result `UNDEFINED` with an `ERROR` item that says the body is not a SimulationReport, and a context item
`report` with the body as received.

#### Scenario: A body that is not JSON

- **WHEN** the simulator posts the text `oops` for a known session with a waiting `receive`
- **THEN** the simulator is answered `400`, and ITB's callback receives a `notifyForMessage` whose TAR has result
  `UNDEFINED`, an `ERROR` item, and the context item `report` = `oops`

#### Scenario: A JSON array

- **WHEN** the simulator posts `[]` for a known session
- **THEN** the simulator is answered `400` and the report delivered for the next `receive` has result `UNDEFINED`

### Requirement: Addresses

The bridge SHALL listen on `127.0.0.1` port `8161` unless configured otherwise; bind address and port SHALL be
configurable. The public base URL used in the callback URL SHALL be configurable and default to
`http://127.0.0.1:<port>`.

#### Scenario: The defaults

- **WHEN** the bridge is started without configuration
- **THEN** it answers on `127.0.0.1:8161` only, and a setup's callback URL starts with `http://127.0.0.1:8161`

#### Scenario: A public URL

- **WHEN** the public base URL is configured as `https://bridge.example.org/` and a setup is sent for session `s1`
- **THEN** the callback URL is `https://bridge.example.org/simulation/v1/report?session=s1`
