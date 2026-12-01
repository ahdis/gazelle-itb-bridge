# Spec Delta: api-authentication

## MODIFIED Requirements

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
