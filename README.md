# gazelle-itb-bridge

Gazelle simulators as test services of the EU Interoperability Test Bed (ITB). An ITB test case sets up, resumes
and waits for a Gazelle Simulation Service API simulator through the bridge, and can delegate an `interact` step to
it, so that a script can complete over HTTP what ITB's REST API cannot. Later, possibly, Gazelle validators as ITB
validation services.

Quarkus 3.31.4, JDK 25. Status: the messaging half works (phase 1, change `add-simulation-messaging`, archived):
setup, resume, the wait for the report, and the SimulationReport as a GITB TAR. What it does is specified in
[openspec/specs/simulation-messaging/spec.md](openspec/specs/simulation-messaging/spec.md), why it is built this way
in the change's [design.md](openspec/changes/archive/2026-11-28-add-simulation-messaging/design.md) (decisions D1–D10, which the code comments cite), and how it did against
ITB in [acceptance.md](acceptance.md). A delegated `interact` step is acknowledged and not
completed yet (phase 2); for that the Python adapter `maestro-tutorial/itb/gazelle-sim-adapter.py` is still the
reference. Plan and phases: `../gazelle-itb-bridge-plan.md` in the ahdis/gazelle workspace.

An ahdis learning project, not agreed with the ITB team or Kereval.

## Build and start

System `mvn` and JDK 25. The artifacts resolve from Maven Central (`eu.europa.ec.itb:gitb-types-model` 1.30.0) and
the public Gazelle Nexus (`net.ihe.gazelle:simulation-jaxrs-api` 0.3.0), without credentials.

```bash
export JAVA_HOME=/opt/homebrew/Cellar/openjdk/25/libexec/openjdk.jdk/Contents/Home
mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install   # with the tests
$JAVA_HOME/bin/java -jar target/quarkus-app/quarkus-run.jar                      # http://127.0.0.1:8161
curl -s http://127.0.0.1:8161/getModuleDefinition
```

The tests need neither ITB nor a simulator: they play ITB against the bridge, with a stub simulator and a stub of
ITB's callback, and check the bridge's JSON against ITB's OpenAPI documents (`gitb-types-specs`).

## Who reaches what

```
ITB (gitb-srv) --GITB REST messaging--> bridge --Simulation Service API--> simulator
ITB <--notifyForMessage (TAR)---------- bridge <--SimulationReport-------- simulator
```

- **ITB to the bridge**: the handler address of the test case's `send` and `receive` steps, the bare address of
  the bridge (the operations are served at the root path). From ITB in Docker: `http://host.docker.internal:8161`.
  In `maestro-tutorial/itb` that is the domain parameter `GazelleSimAdapter`.
- **The bridge to ITB**: `POST {Gitb-Reply-To}/notifyForMessage`, the address ITB sent with `initiate`.
- **The bridge to a simulator**: the input `simulator` of the `send` step, e.g. `http://127.0.0.1:8081`.
- **A simulator to the bridge**: the callback `<bridge.public-url>/simulation/v1/report?session=<id>` the bridge
  hands it with the setup. `bridge.public-url` must be an address the simulator can reach.

Inputs of a `send` step: `simulator`, `operation` (`setup`, the default, or `resume`), `sequenceId` (setup),
`simulationId` (resume), `timeoutSeconds` (setup, 120 by default); every other input becomes a simulation parameter,
typed `FILE` (a binary input), `BOOLEAN` or `TEXT`. Its outputs: `httpStatus`, `outcome` (`SwitchToExecution` or
`AdditionalInstructions`), `simulationId`, `instruction`. A `receive` step gets the report: `result` (as the
simulator reported it), `sequenceId` and `report` (the SimulationReport JSON).

## Configuration

`src/main/resources/application.properties`; override with `-D<key>=<value>` or an environment variable.

| Key | Default | |
|---|---|---|
| `quarkus.http.host` | `127.0.0.1` | bind address; there is no authentication on either API, so loopback by default |
| `quarkus.http.port` | `8161` | |
| `bridge.public-url` | `http://127.0.0.1:${quarkus.http.port}` | how a simulator reaches the bridge for its callback; a trailing `/` is removed |
| `bridge.default-timeout-seconds` | `120` | `timeoutSeconds` of a setup whose step gives none |
| `bridge.simulator.request-timeout` | `30s` | how long a simulator may take to answer setup or resume |
| `bridge.notify-delay` | `500ms` | `notifyForMessage` is sent this long after a receive and a report were paired |

`-Dquarkus.log.category.\"ch.ahdis.gazelle.itbbridge.reports\".level=DEBUG` logs every report body as it arrives.
Sessions are in memory.

## Working with OpenSpec

Changes are specified before they are built, with [OpenSpec](https://openspec.dev): `openspec/config.yaml` holds the
project context and rules, `openspec/specs/` the current capabilities, `openspec/changes/` the work in progress.

```
/opsx:propose <change-name>   # proposal, design, delta specs, tasks
/opsx:apply <change-name>     # implement the tasks
/opsx:archive <change-name>   # merge the delta specs into openspec/specs/
```

`openspec validate --strict` checks a change. The commands are in `.claude/commands/opsx/` and are picked up by
Claude Code started in this directory.

## License

Apache License 2.0, see [LICENSE](LICENSE).
