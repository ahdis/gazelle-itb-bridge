# Spec Delta: acceptance-net

## ADDED Requirements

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
