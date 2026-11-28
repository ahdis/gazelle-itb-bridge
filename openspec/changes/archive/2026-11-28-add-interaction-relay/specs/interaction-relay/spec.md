# Spec Delta: interaction-relay

## Purpose

Lets someone other than a person at ITB's user interface complete an ITB `interact` step: a step delegated to the
bridge is held as a pending interaction, offered over the bridge's own HTTP API, and completed there, which ITB's
REST API cannot do.

Sources cited below: `rest/gitb_ms.json` and `rest/gitb_client.json` are the OpenAPI documents and
`schema/gitb_tdl.xsd` the TDL schema in `eu.europa.ec.itb:gitb-types-specs` 1.30.0. A delegated step is a TDL
`interact` (complex type `UserInteraction`) with `handlerEnabled` true and a `handler`; ITB sends it to the handler
as a `receive` whose inputs are the step's `handlerConfig` (complex type `HandlerConfiguration`).

## ADDED Requirements

### Requirement: A delegated interaction is held

On `POST /receive` (`rest/gitb_ms.json`, schema `ReceiveRequest`) with an input `interaction`, for a session
created by `initiate`, the bridge SHALL answer `204` at once and keep a pending interaction: a new unique id, the
session, the request's `callId`, the time, and every input by name and value. An input of `type` `map` (schema
`AnyContent`) SHALL contribute its items instead of itself. Nothing SHALL be sent to ITB until the interaction is
completed.

#### Scenario: The acknowledgement of iuaHcpTokenPerson

- **WHEN** ITB sends `receive` with `callId` = `c2` and the inputs `interaction` = `acknowledge`, `itbSession` =
  `itb-1` and `instruction` = `Run your client`
- **THEN** the answer is `204`, one interaction is pending with those three inputs, and ITB's callback receives
  nothing

#### Scenario: Without an instruction

- **WHEN** ITB sends `receive` with the inputs `interaction` = `acknowledge` and `itbSession` = `itb-1` only
- **THEN** the answer is `204` and the interaction is pending with those two inputs

#### Scenario: A session the bridge does not know

- **WHEN** ITB sends `receive` with an input `interaction` and a `sessionId` no `initiate` returned
- **THEN** the answer is `204` and no interaction is pending

### Requirement: An interaction next to a simulation wait

A session SHALL be able to hold pending interactions and `receive` calls that wait for a simulation report at the
same time, independently: a simulation report is delivered to a `receive` without the input `interaction` only, and
completing an interaction notifies the `callId` of that interaction only.

#### Scenario: A report while an interaction is pending

- **WHEN** a session has a pending interaction with `callId` = `c2`, ITB sends a plain `receive` with `callId` =
  `c3`, and the simulator posts its report
- **THEN** ITB's callback receives one `notifyForMessage` with `callId` = `c3` and the report, and the interaction
  is still pending

#### Scenario: A completion while a receive waits

- **WHEN** a session has a plain `receive` with `callId` = `c3` waiting and a pending interaction with `callId` =
  `c2`, and the interaction is completed
- **THEN** ITB's callback receives one `notifyForMessage` with `callId` = `c2`, and a report that arrives later is
  delivered with `callId` = `c3`

### Requirement: Listing the pending interactions

The bridge SHALL answer `GET /interactions` with `200` and a JSON array, content type `application/json`, of the
pending interactions of all sessions in order of arrival. Each is a JSON object with `id`, `since` (the time it
arrived, ISO 8601 with offset) and one string property per input of the held `receive`, named as the input:
`interaction`, `itbSession`, `instruction` and any other. An input named `id` or `since` SHALL NOT replace those
two properties.

#### Scenario: One pending interaction

- **WHEN** an interaction is pending with the inputs `interaction` = `acknowledge`, `itbSession` = `itb-1`,
  `instruction` = `Run your client (issuer http://x/iua/abc; user …)`
- **THEN** `GET /interactions` answers `200` with an array of one object that has an `id`, a `since`, and
  `interaction`, `itbSession` and `instruction` with those values

#### Scenario: Nothing pending

- **WHEN** no interaction is pending
- **THEN** `GET /interactions` answers `200` with `[]`

#### Scenario: Another handlerConfig input

- **WHEN** the held `receive` also had an input `role` = `HCP`
- **THEN** the listed object also has `role` = `HCP`

### Requirement: Listing by ITB session

With the query parameter `itbSession`, `GET /interactions` SHALL list only the pending interactions whose input
`itbSession` equals the parameter's value. Without the parameter, or with an empty value, it SHALL list all.

#### Scenario: Two ITB sessions

- **WHEN** interactions are pending with `itbSession` = `itb-1` and with `itbSession` = `itb-2`
- **THEN** `GET /interactions?itbSession=itb-1` lists only the first, and `GET /interactions` lists both

#### Scenario: An ITB session without interactions

- **WHEN** `GET /interactions?itbSession=itb-9` is sent and no pending interaction has that value
- **THEN** the answer is `200` with `[]`

### Requirement: Completing an interaction

On `POST /interactions/{id}` for a pending interaction, the bridge SHALL answer `200` with the JSON object `{}`,
remove the interaction from the pending ones, and send one `POST {Gitb-Reply-To}/notifyForMessage`
(`rest/gitb_client.json`, schema `NotifyForMessageRequest`) with the bridge session's `sessionId`, the `callId` of
the held `receive` and a TAR.

#### Scenario: The acknowledgement is completed

- **WHEN** an interaction with `callId` = `c2` is pending in a session whose `Gitb-Reply-To` is
  `http://itb/callback`, and `POST /interactions/<id>` is sent with the body `{}`
- **THEN** the answer is `200` with `{}`, `http://itb/callback/notifyForMessage` receives one request with that
  session's `sessionId`, `callId` = `c2` and a `report`, and `GET /interactions` no longer lists the interaction

### Requirement: The reply address of a completion

The notification of a completion SHALL go to the `Gitb-Reply-To` header of the held `receive`
(`rest/gitb_ms.json`, parameter `GitbReplyTo`), and to the session's address from `initiate` when that `receive`
had none.

#### Scenario: The receive had no reply address

- **WHEN** the held `receive` carried no `Gitb-Reply-To` and the session's `initiate` carried
  `http://itb/callback`
- **THEN** the notification goes to `http://itb/callback/notifyForMessage`

#### Scenario: The reply address of the receive

- **WHEN** the held `receive` carried `Gitb-Reply-To: http://itb2/callback` and the session's `initiate` another
  address
- **THEN** the notification goes to `http://itb2/callback/notifyForMessage`

### Requirement: The TAR of a completed interaction

The TAR of a completion (`rest/gitb_client.json`, schema `TAR`) SHALL have the result `SUCCESS`, one context item
per property of the posted JSON object, in its order, followed by `completed` = `true`, and one item of level
`INFO` that names the interaction. A string value SHALL be passed as it is, `null` as the empty string, any other
value as its JSON text. A posted property `completed` SHALL be left out: the bridge's own is the only one.

#### Scenario: No answers

- **WHEN** the posted body is `{}`
- **THEN** the TAR has result `SUCCESS`, the one context item `completed` = `true`, one `INFO` item that contains
  `acknowledge`, and the counters 1 assertion, 0 warnings, 0 errors

#### Scenario: Answers for the step's requests

- **WHEN** the posted body is `{"comment": "done", "count": 2, "ok": true, "note": null}`
- **THEN** the context items are `comment` = `done`, `count` = `2`, `ok` = `true`, `note` = the empty string, and
  `completed` = `true`, in that order

#### Scenario: A posted completed

- **WHEN** the posted body is `{"completed": "false"}`
- **THEN** the context has exactly one item `completed`, with the value `true`

### Requirement: The body of a completion

`POST /interactions/{id}` SHALL accept its body with any `Content-Type` or none and read it as JSON. An empty body
SHALL count as `{}`. For a body that is not empty and not a JSON object the bridge SHALL answer `400` with a JSON
object that has an `error`, send nothing to ITB, and keep the interaction pending.

#### Scenario: curl without a content type header

- **WHEN** `POST /interactions/<id>` is sent with `Content-Type: application/x-www-form-urlencoded` and the body
  `{}`, as `curl -d '{}'` does
- **THEN** the answer is `200` and the interaction is completed

#### Scenario: An empty body

- **WHEN** `POST /interactions/<id>` is sent without a body
- **THEN** the answer is `200` and the TAR's context has the one item `completed` = `true`

#### Scenario: A body that is not a JSON object

- **WHEN** `POST /interactions/<id>` is sent with the body `oops` or `[]`
- **THEN** the answer is `400` with an `error`, ITB's callback receives nothing, and `GET /interactions` still
  lists the interaction

### Requirement: An interaction that is not pending

For an id that is not the id of a pending interaction, `POST /interactions/{id}` SHALL answer `404` with a JSON
object that has an `error`, and send nothing to ITB. An interaction SHALL be completed at most once: of several
requests for the same id, one is answered `200` and ITB is notified once.

#### Scenario: An unknown id

- **WHEN** `POST /interactions/nope` is sent with the body `{}`
- **THEN** the answer is `404` with `{"error": "no such pending interaction"}` and ITB's callback receives nothing

#### Scenario: Completed twice

- **WHEN** `POST /interactions/<id>` is sent twice, one after the other or at the same time
- **THEN** one answer is `200`, the other `404`, and ITB's callback receives exactly one `notifyForMessage`

### Requirement: The end of the session drops its interactions

After `POST /finalize` (`rest/gitb_ms.json`, schema `FinalizeRequest`) for a session, the pending interactions of
that session SHALL no longer exist: they are not listed, cannot be completed, and nothing is sent to ITB for them.
ITB ends an `interact` step on the step's `timeout` (`schema/gitb_tdl.xsd`, `UserInteraction`) without calling the
handler, so the end of the session is the only notice the bridge gets.

#### Scenario: The acknowledgement times out

- **WHEN** an interaction is pending, nobody completes it, and ITB sends `finalize` for its session
- **THEN** `finalize` is answered `204`, `GET /interactions` no longer lists the interaction, and ITB's callback
  receives nothing

#### Scenario: A completion after the end of the session

- **WHEN** ITB sends `finalize` for a session and `POST /interactions/<id>` is then sent for an interaction that
  was pending in it
- **THEN** the answer is `404` and ITB's callback receives nothing

#### Scenario: Another session's interaction stays

- **WHEN** interactions are pending in two sessions and ITB sends `finalize` for one of them
- **THEN** the other session's interaction is still listed and can be completed
