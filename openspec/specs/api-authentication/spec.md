# api-authentication Specification

## Purpose

Lets the bridge be reached from more than loopback: an optional bearer token for the interaction relay and one for
the GITB messaging operations, both off by default, and a clear statement of what stays open.

Sources cited below: `rest/gitb_ms.json` is the messaging OpenAPI in `eu.europa.ec.itb:gitb-types-specs` 1.30.0
(its seven operations `getModuleDefinition`, `initiate`, `beginTransaction`, `send`, `receive`, `endTransaction`,
`finalize`); `SimulationCallbackAPI` is the Gazelle callback interface in `net.ihe.gazelle:simulation-jaxrs-api`.
ITB sends a configured HTTP header to a messaging service that is registered as a *test service* of its domain
(`TestServiceCreationInfo.authHttpHeaderName` and `authHttpHeaderValue` in the OpenAPI of ITB 1.30.0's REST API).

## Requirements

### Requirement: No authentication by default

Without `bridge.interactions.token` and `bridge.messaging.token`, or with empty values, the bridge SHALL answer
every request as it does without this capability, whatever `Authorization` header it carries.

#### Scenario: The local setup

- **WHEN** neither token is configured and `GET /interactions` is sent without a header
- **THEN** the answer is `200`

#### Scenario: An empty variable

- **WHEN** the bridge is started with `BRIDGE_INTERACTIONS_TOKEN` set to the empty string
- **THEN** `GET /interactions` without a header answers `200`

### Requirement: The token of the interaction relay

With `bridge.interactions.token` set, `GET /interactions` and `POST /interactions/{id}` SHALL be answered only for
a request with the header `Authorization: Bearer <token>`. Any other request SHALL be answered `401` with the
header `WWW-Authenticate: Bearer` and a JSON object that has an `error`, and SHALL have no effect: nothing is
listed, nothing completed, nothing sent to ITB.

#### Scenario: The right token

- **WHEN** the token is `t1` and `GET /interactions` is sent with `Authorization: Bearer t1`
- **THEN** the answer is `200` with the pending interactions

#### Scenario: No header

- **WHEN** the token is `t1` and `GET /interactions` is sent without an `Authorization` header
- **THEN** the answer is `401` with `WWW-Authenticate: Bearer` and no interaction in the body

#### Scenario: A wrong token on a completion

- **WHEN** the token is `t1`, an interaction is pending, and `POST /interactions/<id>` is sent with
  `Authorization: Bearer t2`
- **THEN** the answer is `401`, ITB's callback receives nothing, and the interaction is still pending

### Requirement: The token of the messaging API

With `bridge.messaging.token` set, the seven operations of `rest/gitb_ms.json` SHALL be answered only for a request
with the header `Authorization: Bearer <token>`; any other request SHALL be answered `401` with
`WWW-Authenticate: Bearer` and SHALL have no effect: no session is created, no simulator is called.

#### Scenario: ITB with the token

- **WHEN** the token is `m1` and `POST /initiate` is sent with `Authorization: Bearer m1`
- **THEN** the answer is `200` with a `sessionId`

#### Scenario: A send without the token

- **WHEN** the token is `m1` and `POST /send` is sent for an existing session without an `Authorization` header
- **THEN** the answer is `401` and the simulator receives nothing

#### Scenario: The module definition

- **WHEN** the token is `m1` and `GET /getModuleDefinition` is sent without a header
- **THEN** the answer is `401`

### Requirement: The two tokens are separate

Each token SHALL open its own API only: the interactions token SHALL NOT be accepted on a messaging operation, nor
the messaging token on `/interactions`. Either can be set without the other.

#### Scenario: The interactions token on initiate

- **WHEN** the tokens are `t1` and `m1` and `POST /initiate` is sent with `Authorization: Bearer t1`
- **THEN** the answer is `401`

#### Scenario: Only the interactions token is set

- **WHEN** only `bridge.interactions.token` is set and `POST /initiate` is sent without a header
- **THEN** the answer is `200`

### Requirement: What stays open

The simulator callback `POST /simulation/v1/report?session=<id>` (`SimulationCallbackAPI`), the progress endpoint
`POST /simulation/v1/progress?session=<id>` (capability `progress-events`) and the health endpoints SHALL be
answered without a token, whatever is configured: a simulator sends no header, and the session id in the two URLs
is random and known only to the simulator the bridge gave it to.

#### Scenario: A report with both tokens set

- **WHEN** both tokens are set and a simulator posts its report for a known session without an `Authorization`
  header
- **THEN** the answer is `200` and the report is delivered

#### Scenario: A progress event with both tokens set

- **WHEN** both tokens are set and a simulator posts an event for a known session without an `Authorization`
  header
- **THEN** the answer is `204` and the event is forwarded to ITB's log

#### Scenario: A progress event without the session

- **WHEN** both tokens are set and an event is posted with an unknown `session`, with or without a valid token
- **THEN** the answer is `404` and nothing is forwarded

#### Scenario: Health with both tokens set

- **WHEN** both tokens are set and `GET /q/health/ready` is sent without a header
- **THEN** the answer is `200`

### Requirement: Tokens come from the environment and are not disclosed

A token SHALL be read from the bridge's configuration at start (`BRIDGE_INTERACTIONS_TOKEN`,
`BRIDGE_MESSAGING_TOKEN`) and SHALL NOT appear in a log line, in an answer, or in a file of the repository or of
the image.

#### Scenario: A refused request in the log

- **WHEN** the token is `t1` and a request with `Authorization: Bearer t2` is refused
- **THEN** the log has a line that names the path and that it was refused, and contains neither `t1` nor `t2`
