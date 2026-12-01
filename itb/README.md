# The acceptance net

What shows that the bridge works against a real ITB: the test suite `gazelleSim`, an ITB to deploy it to, scripts
that run its test cases and know the expected results, a walkthrough of ITB's user interface, and a comparison of
two adapters. Everything here runs on loopback against local test instances.

```
itb/
  docker-compose.yml      ITB 1.30.0
  docker-compose.bridge.yml   the bridge as a container, a compose project of its own
  setup-itb.sh            a fresh ITB: domain, community, specification, actor, organisation, system, the suite
  deploy-suite.sh         the suite and its eight domain parameters, on an ITB that is set up
  use-adapter.sh          point ITB at the bridge, at the Python reference adapter, or at a URL
  run-gazelle-sim.sh  run-mcsd.sh  run-iua-person.sh  run-timeout.sh     the runs
  run-iua-as.sh  run-iua-rs.sh  run-oidc-idp.sh  run-oidc-rp.sh           the runs of four more simulators
  run-net.sh              one part of them (default or facade), and a summary to compare two adapters with
  run-restart.sh          a pending interaction survives a restart of the bridge's container
  check-public.sh         nothing secret, local or private in what is published
  env.sh                  the defaults of all scripts
  testsuite/gazelle-sim/  the test suite (GITB TDL)
  simulators/             what the mCSD runs need: a Directory stub, a start script for the Gazelle mCSD simulator
  ui/                     the walkthrough of ITB's user interface (Playwright)
  out/                    run output, not tracked
```

## What runs where

| Port | What | Started by |
|---|---|---|
| 9000 | ITB's user interface and REST API (`gitb-ui`) | `docker compose up -d` |
| 8080 | ITB's test engine (`gitb-srv`); the adapter answers to `http://localhost:8080/itbsrv` | the same |
| 8161 | the bridge, the adapter ITB uses by default | you: `docker compose -f itb/docker-compose.bridge.yml up -d --build` (the container, the default), or the jar instead; see [The bridge](#the-bridge) |
| 8160 | the Python reference adapter, if you have it (it is in the private repository `maestro-tutorial`) | you |
| 8081 | Hello Gazelle simulator | you, [below](#hello-gazelle) |
| 8648 | Gazelle mCSD simulator | `simulators/start-mcsd-simulator.sh` |
| 8649, 8659 | the Directory under test, and one without `traceparent` | `simulators/mcsd-directory-sut.py` |
| 8102, 8091 | ch-iua Authorization Server simulator (B) and the ch-oidc test realm: **private**, see [ch-iua](#ch-iua-private) | their own repositories |
| 8103, 8101 | ch-iua client simulator (C) and its reference Authorization Server (A): **private**, see [ch-iua client simulator and checker](#ch-iua-client-simulator-and-checker-private) | the same |
| 8104, 8105 | ch-iua resource-server checker (D) and its reference Resource Server: **private** | the same |
| 8092 | ch-oidc RP simulator, with the realm on 8091 in the default mode: **private**, see [ch-oidc](#ch-oidc-private) | the same |
| 8093, 8094 | ch-oidc IdP simulator and the stand-in relying party's JWKS, with the realm on 8091 in the **facade** mode: **private**, the [facade part](#the-facade-part) | the same |

ITB runs in Docker and reaches the adapter as `host.docker.internal:8161`. The simulators run on the host and
reach the adapter on `127.0.0.1`. The adapter reaches them on `127.0.0.1` when it runs on the host (the jar, the
Python adapter) and on `host.docker.internal` when it is the bridge in a container; ITB's parameters name
`127.0.0.1` in both cases, and the container rewrites its own calls ([The bridge](#the-bridge)). The scripts start
none of these and stop none: they check that the adapter and the simulators of a run answer, and say what is
missing. The one exception is `run-restart.sh`, which restarts the one container it is given by name.

## The bridge

Build it with JDK 25, then start it as a container, which is the default, or as a jar where there is no Docker.
Either is the adapter on `127.0.0.1:8161`; only one of them can hold that port, so stop the container before
starting the jar there.

```bash
mvn -B -Dquarkus.container-image.build=false -Dmaven.javadoc.skip=true install     # from the repository's directory

docker compose -f itb/docker-compose.bridge.yml up -d --build      # the container, http://127.0.0.1:8161
docker compose -f itb/docker-compose.bridge.yml ps                 # gazelle-itb-bridge-adapter-bridge-1, healthy
docker compose -f itb/docker-compose.bridge.yml logs -f bridge

java -jar target/quarkus-app/quarkus-run.jar                       # instead of the container: the jar, http://127.0.0.1:8161
```

`docker-compose.bridge.yml` is a compose project of its own, `gazelle-itb-bridge-adapter`: one container, one
volume for the sessions, no network shared with an ITB. It sits next to any ITB on the same Docker host, the one of
`docker-compose.yml` here or another, and none of its commands creates, stops or removes anything of an ITB.

| Direction | Address | |
|---|---|---|
| ITB → the bridge | `http://host.docker.internal:8161` | the parameter `GazelleSimAdapter`, the same as for the jar |
| a simulator → the bridge | `http://127.0.0.1:8161/simulation/v1/report?session=…`, and `…/simulation/v1/progress?session=…` for progress events | `BRIDGE_PUBLIC_URL`; the port is published on the host's loopback only |
| the scripts → the bridge | `http://127.0.0.1:8161` | `GAZELLE_SIM_ADAPTER` |
| the bridge → a simulator | `http://127.0.0.1:8081` as ITB's parameter says, called at `http://host.docker.internal:8081` | `BRIDGE_LOOPBACK_HOST=host.docker.internal`: inside a container `127.0.0.1` is the container |
| the bridge → ITB | `http://localhost:8080/itbsrv/api/gitb` as ITB sent it, called at `http://host.docker.internal:8080/…` | the same setting |

So the test suite, ITB's four parameters, `use-adapter.sh` and `run-net.sh` are the same for the container, the jar
and the Python adapter. The container's log names every address it rewrote.

**Another port**, next to an adapter that holds 8161 (`BRIDGE_PORT`, and a project name of its own):

```bash
COMPOSE_PROJECT_NAME=gazelle-itb-bridge-second BRIDGE_PORT=8162 docker compose -f itb/docker-compose.bridge.yml up -d --build
itb/use-adapter.sh http://127.0.0.1:8162           # GazelleSimAdapter = http://host.docker.internal:8162
itb/run-net.sh container http://127.0.0.1:8162     # the whole net through it, itb/out/net-container.txt
```

**Removing the bridge**: `docker compose -f itb/docker-compose.bridge.yml down`, with `-v` to drop the volume
and the sessions in it (and with the same `COMPOSE_PROJECT_NAME`, if you set one). The container is
`restart: unless-stopped`: after a reboot it is back on its port, and a jar started then cannot bind.

**Linux is not verified.** All of this was run on Docker Desktop for macOS. On Linux `host.docker.internal` is the
Docker bridge's address: a simulator bound to `127.0.0.1` cannot be reached from the container, nor can ITB reach a
port published on `127.0.0.1`. Use the jar there until somebody has tested the container.

## Setting up ITB

### A fresh instance

```bash
docker compose -f itb/docker-compose.yml up -d
itb/setup-itb.sh
```

or, next to another ITB that holds 9000 and 8080:

```bash
ITB_UI_PORT=9100 ITB_SRV_PORT=8180 docker compose -f itb/docker-compose.yml up -d
ITB_UI_PORT=9100 ITB_SRV_PORT=8180 itb/setup-itb.sh
export ITB_URL=http://localhost:9100            # for every script below
```

`docker-compose.yml` is the official ITB compose file with three settings it does not have, each of which stops
you otherwise:

- `AUTOMATION_API_ENABLED=true` on `gitb-ui`: the REST API is opt-in.
- `AUTOMATION_API_MASTER_KEY`: a known master key, with which `setup-itb.sh` creates the domain and the community.
- `extra_hosts: host.docker.internal:host-gateway` on `gitb-srv`: on Linux the test engine does not reach an
  adapter on the host without it.

It also publishes both ports on `127.0.0.1` only, and fixes the compose project name to `gazelle-itb-bridge`
(`COMPOSE_PROJECT_NAME` overrides): a project named after the directory would be `itb`, the name any other ITB
checkout in a directory `itb` has, and the two would share containers and volumes.

`setup-itb.sh` creates a domain, a community, a specification, the actor `MaestroSUT`, an organisation, a system
and the conformance statement, enables the REST API for the community, and calls `deploy-suite.sh`. Starting tests
over the REST API is allowed per community and cannot be switched on over the API: the script writes the flag to
ITB's database and restarts `gitb-ui` (the supported way is the checkbox *Allow automation API usage* in the
community's settings). It stops, and changes nothing, on an instance where the specification exists already.

**The keys are published.** The master key `gazelle-itb-bridge-local-key` and the API keys `gzl-domain`,
`gzl-community`, `gzl-spec`, `gzl-actor`, `gzl-org`, `gzl-system` (in `env.sh`) are fixed so that no script needs
configuration. They are in this repository for everybody to read. That is fine for an instance on loopback and
for nothing else: set `ITB_MASTER_KEY` before the first `up`, and other keys, for anything reachable.

Remove the instance with `docker compose -f itb/docker-compose.yml down -v` (with the same
`COMPOSE_PROJECT_NAME`, if you set one).

### An ITB you have already

Skip the compose file and `setup-itb.sh`. Enable the REST API (`AUTOMATION_API_ENABLED`, and *Allow automation API
usage* in your community's settings), then deploy to your specification with your community's key:

```bash
ITB_URL=http://localhost:9000 ITB_COMMUNITY_KEY=<community key> ITB_SPECIFICATION=<specification key> itb/deploy-suite.sh
```

The runs then need `ITB_ORG_KEY`, `ITB_SYSTEM` and `ITB_ACTOR` of a system with a conformance statement for the
suite's actor `MaestroSUT`.

### deploy-suite.sh and use-adapter.sh

`deploy-suite.sh` zips `testsuite/gazelle-sim/` as it is in the working tree, deploys it, and sets eight domain
parameters. A parameter is created with `PUT /api/rest/configure/domain`; for one that exists ITB answers `400`
with `error_code` 523, and the script updates it with `POST`. The suite keeps its ids, so a second deploy replaces
the test cases by the same ones.

| Parameter | Default | Variable |
|---|---|---|
| `GazelleSimAdapter` | `http://host.docker.internal:8161`, the bridge as ITB reaches it | `GAZELLE_SIM_ADAPTER_URL`, or derived from `GAZELLE_SIM_ADAPTER` |
| `HelloGazelleSimulator` | `http://127.0.0.1:8081` | `HELLO_GAZELLE_URL` |
| `IuaAsSimulator` | `http://127.0.0.1:8102` | `IUA_AS_SIMULATOR_URL` |
| `McsdSimulator` | `http://127.0.0.1:8648/mcsd-simulator` | `MCSD_SIMULATOR_URL` |
| `IuaClientSimulator` | `http://127.0.0.1:8103`, ch-iua (C): grades an Authorization Server | `IUA_CLIENT_SIMULATOR_URL` |
| `IuaRsChecker` | `http://127.0.0.1:8104`, ch-iua (D): grades a Resource Server | `IUA_RS_CHECKER_URL` |
| `OidcRpSimulator` | `http://127.0.0.1:8092`, ch-oidc: grades an identity provider | `OIDC_RP_SIMULATOR_URL` |
| `OidcIdpSimulator` | `http://127.0.0.1:8093`, ch-oidc: grades a relying party | `OIDC_IDP_SIMULATOR_URL` |

The seven simulator addresses are how the *adapter* reaches a simulator, not ITB. `IuaAsSimulator` is (B), which
*plays* an Authorization Server and grades a client; `IuaClientSimulator` is (C), which grades one. The
descriptions the script writes into ITB say which is which.

```bash
itb/use-adapter.sh bridge      # GazelleSimAdapter = http://host.docker.internal:8161
itb/use-adapter.sh python      # GazelleSimAdapter = http://host.docker.internal:8160
itb/use-adapter.sh http://127.0.0.1:8170       # any adapter; loopback becomes host.docker.internal
```

The next test session uses the new value; ITB needs no restart. ITB's REST API has no operation that reads a
domain parameter, so the script prints what it set.

### The administrator and a vendor account (for the walkthrough)

`setup-itb.sh` creates no user. For the [walkthrough](#the-ui-walkthrough), once, on a fresh instance:

1. Open http://localhost:9000 and log in as `admin@itb` with the one-time password from the log of `gitb-ui`
   (`docker compose -f itb/docker-compose.yml logs gitb-ui | grep -A2 one-time`). Set a new password.
2. In the *Startup configuration wizard* choose **Skip the samples** and **Enable the REST API**, then **Apply
   configuration**.
3. *Community management* → *Gazelle* → *Gazelle test organisation* → tab *Users* → **Create user**: a name, the
   username `vendor@example.org`, role **User**, a one-time password.
4. Log out, log in as `vendor@example.org`, set a new password. That password is what the walkthrough takes from
   `ITB_VENDOR_PASSWORD`. It belongs in no file of this repository.

## The simulators

### Hello Gazelle

Public, in [ehealthsuisse/ru-simulation-api](https://github.com/ehealthsuisse/ru-simulation-api), subproject
`hello-gazelle-simulator`. JDK 25.

```bash
git clone https://github.com/ehealthsuisse/ru-simulation-api
cd ru-simulation-api/hello-gazelle-simulator
mvn -B -DskipTests -Dmaven.javadoc.skip=true -Dquarkus.container-image.build=false package
cd target/quarkus-app
java -Dquarkus.http.port=8081 -Dwebsocket.url.base=ws://127.0.0.1:9/service-registration -jar quarkus-run.jar
```

Two settings: the port, and a `websocket.url.base` where nothing listens, because the simulator otherwise tries to
register itself with a service registry (the failed connection is logged every 30 s and does no harm). Start it
from the jar's directory: Quarkus reads `./config/application.properties` from the working directory.

### mCSD

Public, [mcsd-fhir-simulators](https://gitlab.inria.fr/gazelle/public/simulation/mcsd-fhir-simulators) on GitLab
Inria. JDK 21. `simulators/start-mcsd-simulator.sh` has the clone and build commands in its header, and explains
the four settings it overrides for a local run.

```bash
MCSD_HOME=/path/to/mcsd-fhir-simulators JAVA_HOME=<jdk21> itb/simulators/start-mcsd-simulator.sh   # 8648
itb/simulators/mcsd-directory-sut.py &                         # 8649, the Directory under test
itb/simulators/mcsd-directory-sut.py 8659 --no-traceparent &   # 8659, for the run that must fail
```

`mcsd-directory-sut.py` is a stub in Python's standard library, not an mCSD Directory: it answers ITI-130 creates,
updates, deletes and transactions with the envelope the simulator grades (status, `Location`, `ETag`,
`Last-Modified`, and a `traceparent` response header), keeps resources in memory, and validates nothing. It also
answers the simulator's IUA token request with a fixed placeholder string, so that a run stays local.

### ch-iua (private)

`iuaHcpTokenSelfTest`, both runs of `iuaHcpTokenPerson` and the timeout run need the ch-iua Authorization Server
simulator (B) of `ahdis/ch-iua-simulator`, which is not public, with the ch-oidc test realm of
`ahdis/ch-oidc-simulator` behind it. They stay in the suite because they are the only test cases that exercise a
BOOLEAN simulation parameter and the interaction relay. What a run expects of them:

- (B) answers at `IUA_AS_SIMULATOR_URL` (default `http://127.0.0.1:8102`), with its realm on 8091;
- `CH_IUA_SIMULATOR` is a checkout with the reference client `iua-client.py` (default: the directory
  `ch-iua-simulator` next to this repository);
- `IUA_AS_SIM_WORK` (default `/tmp/ch-iua-as-sim`) is (B)'s work directory, where (B) writes its copy of the
  reference client when it starts: a public JWK Set, which the scripts send as the onboarding value, and a key
  file, whose *path* they pass to `iua-client.py`. Nothing of it is copied or printed.

Without them: **`SKIP_IUA=1`** leaves these runs out, and each is listed as skipped. Without `SKIP_IUA`, a missing
simulator or checkout is an error that names what is missing.

(B)'s reference client logs in at the ch-oidc realm, so these runs need the realm in its **default mode**
([The realm's mode](#the-realms-mode)).

### ch-iua client simulator and checker (private)

Two more simulators of `ahdis/ch-iua-simulator`, one test case each. `SKIP_IUA=1` leaves them out too.

| Test case | Simulator | It grades | Reference system the run uses |
|---|---|---|---|
| `iuaAsHcpBasicToken` | client simulator (C), 8103, `IuaClientSimulator` | an Authorization Server: (C) logs a test user in at the identity provider and requests a basic token (ITI-71, ITI-103), sequence *HCP Basic Token* | the reference Authorization Server (A), 8101, with `self_test` |
| `iuaRsAcceptsValidTokens` | resource-server checker (D), 8104, `IuaRsChecker` | a Resource Server: (D) mints tokens under an issuer of its own and sends ITI-67 searches (ITI-72, ITI-103), sequence *Accepts Valid Tokens* | the reference Resource Server, 8105, tenant `reference`, fixture loaded |

Started in `ch-iua-simulator`, in this order, after the realm (default mode):

```bash
java -jar client-simulator/target/quarkus-app/quarkus-run.jar          # (C), 8103; writes its keys on its first start
reference-as/start.sh --self-test                                      # (A), 8101; trusts (C)
java -jar resource-server-checker/target/quarkus-app/quarkus-run.jar   # (D), 8104; from the repository's root
reference-rs/start.sh                                                  # the reference Resource Server, 8105
```

**What a vendor does before a run**, outside ITB, is the simulator's onboarding:

- *Authorization Server*: register (C) as `GET <simulator>/onboarding` describes (its `client_id`, its JWK Set, the
  test users), and name in the dialog the metadata URL, a `resource` the server issues tokens for (ITI-71; (C)
  requires it), and `false` for the self-test. The user's GLN and groups are not asked for, so the checks they
  gate are skipped.
- *Resource Server*: choose an issuer name and trust the issuer `<simulator>/iua/<issuer name>`; name the FHIR base
  URL, the issuer name and whether the reference fixture is loaded. (D) allows one live session per issuer name.

No key and no password is asked for: (C) and (D) hold their own keys, and (C) takes a test user's password from
its operator's configuration.

### ch-oidc (private)

The two simulators of `ahdis/ch-oidc-simulator`. `SKIP_OIDC=1` leaves their runs out, listed as skipped.

| Test case | Simulator | It grades | Reference system the run uses |
|---|---|---|---|
| `oidcIdpCodeFlow` | RP simulator, 8092, `OidcRpSimulator` | an identity provider: the simulator logs a test user in through the login form, sequence *Authorization Code Flow* | the ch-oidc test realm, 8091, default mode, with `self_test` |
| `oidcRpCodeFlowPerson` | IdP simulator, 8093, `OidcIdpSimulator` | a relying party, at which a person logs in, sequence *Authorization Code Flow* | the stand-in relying party of ch-oidc-simulator; the realm in the facade mode: the [facade part](#the-facade-part) |

```bash
java -jar rp-simulator/target/quarkus-app/quarkus-run.jar     # the RP simulator, 8092, after the realm
```

**What a vendor does before a run:** for `oidcIdpCodeFlow`, the simulator's two clients are registered at the
identity provider and the simulator's operator starts it with their keys; the dialog asks for the discovery URL,
the client id, its redirect URI, a test user, its GLN and its **password**. That password is the only one a test
case sends: the simulator types it into the login form. It is asked for as a secret (ITB shows a bullet per
character and keeps it out of the step's report), it is a synthetic test user's and never a real person's, and
no file here holds one: `run-oidc-idp.sh` takes it from `OIDC_TEST_PASSWORD`. For `oidcRpCodeFlowPerson` nothing
is registered beforehand: the setup registers the relying party from its `client_id`, redirect URI and public
JWKS URL.

**The simulators' instructions are in the session log.** Each new test case logs what the setup answered. The IdP
simulator's instruction names its synthetic test user *with its password*, as the simulator publishes it; it is
then in ITB's session log and in `itb/out/net-*.log`, never in a summary.

### The realm's mode

The ch-oidc realm on 8091 runs in one mode at a time: *default* (the issuer in its discovery document is its own
address) or *facade* (the issuer is the IdP simulator's). `oidcRpCodeFlowPerson` needs the facade, everything else
that uses the realm the default. No script switches it: the realm is a shared service and a switch restarts its
container. A script that needs the realm reads the mode first (`require_realm` in `env.sh`, from
`OIDC_REALM_URL`), and in the wrong mode starts nothing, exits `2` and names the mode found, the mode needed and
the command for the realm's operator (`realm/start.sh` or `realm/start.sh --facade`, in ch-oidc-simulator).

## The runs

Every script first checks that the adapter answers `GET /getModuleDefinition`, and stops with the bridge's build
and start commands (compose first, the jar second) if not. `GAZELLE_SIM_ADAPTER` (default `http://127.0.0.1:8161`) names the adapter the *script*
talks to; ITB uses the one in its parameter `GazelleSimAdapter`. A single script trusts you that the two agree;
`run-net.sh` sets the parameter itself. Each script prints, per session, the result next to the expected one
(`ok` or `!!`), every step with its result and every report item with its level, and exits `0` only if every result
is the expected one.

| Script | Runs | Expected |
|---|---|---|
| `itb/run-gazelle-sim.sh` | `helloGazelle` | SUCCESS |
| | `helloGazelleUnknownSequence` | FAILURE at the setup step: the simulator refuses the sequence with HTTP 500 |
| | `iuaHcpTokenSelfTest` (ch-iua) | SUCCESS, (B) grades 21 checks PASSED |
| `itb/run-mcsd.sh` | `mcsdDirectory`, once per Directory sequence (seven) | SUCCESS each, `ITI-130 - PASSED` items |
| | the first sequence against the Directory without `traceparent` | FAILURE, `Invalid traceparent` items |
| `itb/run-iua-person.sh` (ch-iua) | `iuaHcpTokenPerson`, the acknowledgement delegated to the adapter and completed at its `/interactions` | SUCCESS |
| `SKIP=1 itb/run-iua-person.sh` (ch-iua) | the same with the acknowledgement skipped | SUCCESS, no acknowledgement step |
| `itb/run-timeout.sh` (ch-iua) | `iuaHcpTokenPerson` delegated, `acknowledgeTimeout` 5000 ms, nobody acknowledges | FAILURE at *Stop if nobody acknowledged in time* within 15 s, no resume step, nothing pending at the adapter |
| `itb/run-iua-as.sh` (ch-iua) | `iuaAsHcpBasicToken` against the reference Authorization Server, `self_test` | SUCCESS, `ch-iua HCP Basic Token - PASSED`, 25 checks graded |
| | the same against an address where nothing listens | FAILURE at *Check that (C) reported PASSED*: the report step is UNDEFINED, with (C)'s `NotGraded` |
| `itb/run-iua-rs.sh` (ch-iua) | `iuaRsAcceptsValidTokens` against the reference Resource Server | SUCCESS, `ch-iua Accepts Valid Tokens - PASSED`, 13 checks graded |
| | the same against an address where nothing listens, `key_wait_seconds` 5 | FAILURE at *Check that (D) reported PASSED*, as above |
| `OIDC_TEST_PASSWORD=… itb/run-oidc-idp.sh` (ch-oidc) | `oidcIdpCodeFlow` against the realm, `self_test`, form login | SUCCESS, `ch-openid-connect Authorization Code Flow - PASSED`, 35 checks graded |
| `itb/run-oidc-rp.sh` (ch-oidc, facade mode) | `oidcRpCodeFlowPerson`, acknowledgement skipped, the stand-in relying party logs in | SUCCESS; see [the facade part](#the-facade-part) |

The four new test cases begin with a dialog that asks for the system under test. Over the REST API the scripts
give the dialog's values as inputs of the start call, each from a variable whose default is the reference system
(`env.sh`); a session that leaves a system out of test (`nothing listens`) shows what ITB reports when a simulator
could not grade: the simulator's UNDEFINED becomes an UNDEFINED report step, and the check step fails the session.

Variables, besides those of `env.sh` (`ITB_URL`, the keys, `GAZELLE_SIM_ADAPTER`):

| Variable | Script | |
|---|---|---|
| `TEST_CASES="helloGazelle"` | `run-gazelle-sim.sh` | a subset |
| `SEQUENCES="Transaction Bundle"`, `NEGATIVE=0` | `run-mcsd.sh` | a subset of the sequences (one per line); without the run that must fail |
| `MCSD_DIRECTORY`, `MCSD_DIRECTORY_NO_TRACEPARENT` | `run-mcsd.sh` | the Directories' FHIR base URLs |
| `SKIP=1` | `run-iua-person.sh` | skip the acknowledgement instead of delegating it |
| `ACK_TIMEOUT_MS`, `TIME_LIMIT` | `run-timeout.sh` | the acknowledgement's timeout (5000) and the script's own limit in seconds (15). With a long timeout the script stops the session at its limit and exits non-zero |
| `SKIP_IUA=1` | all | leave out what needs a ch-iua simulator |
| `SKIP_OIDC=1` | `run-oidc-idp.sh`, `run-oidc-rp.sh`, `run-net.sh` | leave out what needs a ch-oidc simulator |
| `IUA_AS_METADATA_URL`, `IUA_AS_RESOURCE`, `IUA_AS_SELF_TEST` | `run-iua-as.sh` | another Authorization Server: its metadata URL, a resource it issues tokens for, and `false` |
| `IUA_RS_BASE_URL`, `IUA_RS_ISSUER_NAME`, `IUA_RS_FIXTURE_LOADED` | `run-iua-rs.sh` | another Resource Server: its FHIR base URL, the issuer name it trusts, whether it holds the fixture |
| `IUA_AS_NOTHING`, `IUA_RS_NOTHING`, `NEGATIVE=0` | `run-iua-as.sh`, `run-iua-rs.sh` | the address of the second run (default on `127.0.0.1:8109`); without the second run |
| `OIDC_TEST_PASSWORD` | `run-oidc-idp.sh` | **required**: the test user's password, in the environment of the one command. Without it the script exits `2` before a session. It is not printed, not on a command line, not written to `itb/out/` |
| `OIDC_IDP_DISCOVERY_URL`, `OIDC_IDP_CLIENT_ID`, `OIDC_IDP_REDIRECT_URI`, `OIDC_TEST_USER`, `OIDC_TEST_GLN`, `OIDC_IDP_SELF_TEST` | `run-oidc-idp.sh` | another identity provider |
| `OIDC_RP_CLIENT_ID`, `OIDC_RP_REDIRECT_URI`, `OIDC_RP_JWKS_URI` | `run-oidc-rp.sh` | another relying party; the JWKS URL as the realm's Keycloak, in Docker, reaches it |
| `OIDC_REALM_URL` | every script that needs the realm | the realm whose mode is checked |
| `EXPECT="helloGazelle=FAILURE"` | `run-gazelle-sim.sh`, `run-mcsd.sh`, `run-iua-person.sh`, the four new scripts | override an expectation, to see a script fail |
| `BRIDGE_INTERACTIONS_TOKEN`, `BRIDGE_MESSAGING_TOKEN` | all | the tokens of a bridge that runs with them, [below](#the-tokens) |
| `EXPECT_PROGRESS=1` | `run-iua-person.sh`, the four new scripts (after the session expected to succeed) | require [progress events](#progress-events): count the session log entries that begin with a simulator label, print them, and exit non-zero when there is none |
| `RESTART_BEFORE_ACK=<container>` | `run-iua-person.sh` | restart that container before the acknowledgement; set by [`run-restart.sh`](#the-restart-run) |

The smallest run, on a fresh instance with the bridge and Hello Gazelle started:

```bash
TEST_CASES=helloGazelle itb/run-gazelle-sim.sh
```

`run-iua-person.sh` writes the client's log to `itb/out/iua-person-client.log`. It can contain tokens of the test
session, which is why `itb/out/` is not tracked.

### The facade part

`oidcRpCodeFlowPerson` is the one run that needs the realm in the facade mode, so it is a part of the net of its
own. Three services, started in ch-oidc-simulator in this order:

```bash
realm/start.sh --facade                                        # the realm's operator, not a script
java -jar idp-simulator/target/quarkus-app/quarkus-run.jar     # the IdP simulator, 8093, before any login
mvn -B -f idp-simulator/pom.xml -Dquarkus.container-image.build=false test -Dtest=IdpStandInLiveTest \
  -Dch-oidc.idp.standin.live=true -Dch-oidc.idp.standin.defects=NONE,NONE      # the stand-in relying party
```

```bash
REALM=facade itb/run-net.sh bridge-facade bridge       # run-oidc-rp.sh only -> itb/out/net-bridge-facade.txt
REALM=facade itb/run-net.sh python-facade python
diff itb/out/net-bridge-facade.txt itb/out/net-python-facade.txt
```

The stand-in relying party is test code: it waits for the session's client to appear in the realm, logs in
through the facade and ends after as many runs as its `defects` list has entries. Two entries, `NONE,NONE`, are
for the two runs of the comparison (bridge, Python); `run-oidc-rp.sh` only checks that its JWKS answers, and exits
`2` when the stand-in has used up its list and gone. `OIDC_RP_*` name another relying party. The test case sends
`timeoutSeconds` 420 because the simulator reports at the latest 302 s after the resume; the script waits 360 s.
Afterwards the realm's operator puts it back with `realm/start.sh`; in the facade mode every script of the default
part that uses the realm exits `2`.

**Not run at apply (2026-12-01):** the realm stayed in the default mode. What was run of this part is the
wrong-mode exit of `run-oidc-rp.sh` and `SKIP_OIDC=1`; the commands above are the simulator's documented ones.

### Progress events

A simulator whose sequence declares the parameter `progress_url` reports what it observes while the simulation
runs, and the bridge shows it in ITB's session log ([README](../README.md#progress-events)). Of the simulators
here, ch-iua's (B) does, from the version that declares the parameter; Hello Gazelle and mCSD do not; (C), (D)
and the two ch-oidc simulators did not on 2026-12-01 and gain it in their own repositories. With
`EXPECT_PROGRESS=1` each of the four new scripts exits non-zero until its simulator does. Two things
follow for every run through the bridge:

- **Each setup is preceded by one `GET <simulator>/simulation/v1/sequences`.** It is in the simulator's access log
  and in the bridge's (`sequence lookup … does not declare progress_url`), and it changes nothing else: a sequence
  that does not declare the parameter gets the setup it got before. `BRIDGE_PROGRESS_ENABLED=false` (the jar:
  `-Dbridge.progress.enabled=false`) removes the lookup.
- **A session of (B) has more log lines.** `print_session` prints them with the others (`      log: … INFO  -
  [ch-iua-authorization-server] …`); results, steps and report items are what they were.

```bash
EXPECT_PROGRESS=1 itb/run-iua-person.sh      # SUCCESS, and "progress entries in the session log: <n>", n > 0
```

With `EXPECT_PROGRESS=1` the run also reads the session log back when the session has ended, and fails without a
progress entry even if the test case succeeded. That is the check that the entries are visible in ITB, which the
bridge cannot make itself: ITB answers `/log` with `204` also for an entry it drops. Through the Python reference
adapter this fails by design: it forwards no progress. Without the variable the script is the one of before.

Where to look in ITB 1.30.0: *View log* on the test's execution page appends new entries while the session runs.
The same dialog opened from the administrator's *Session dashboard* shows what the log held when it was opened;
close and reopen it there.

### The restart run

```bash
BRIDGE_CONTAINER=gazelle-itb-bridge-adapter-bridge-1 itb/run-restart.sh
```

or, for a bridge on another port (the container name is `<compose project>-bridge-1`):

```bash
BRIDGE_CONTAINER=gazelle-itb-bridge-acceptance-bridge-1 GAZELLE_SIM_ADAPTER=http://127.0.0.1:8162 itb/run-restart.sh
```

What it shows: **a pending interaction survives a restart of the bridge.** It runs `iuaHcpTokenPerson` with the
acknowledgement delegated, as `run-iua-person.sh` does, and once the acknowledgement is pending at the bridge it
restarts the bridge's container (`docker restart <name>`), waits until `GET /q/health/ready` answers `200`, and
requires that `GET /interactions` lists the interaction with the id it had before. Then it acknowledges and runs
the client. ITB notices nothing: it waits for the notification of that step throughout. Expected: SUCCESS, and exit
`0` only then.

- Against a bridge whose sessions are in memory (the jar, or a container started with `BRIDGE_STORE_DIR=`) the
  interaction is gone after the restart. The script says so, stops the ITB session and exits `1`.
- **It restarts one container, the one named in `BRIDGE_CONTAINER`, by that name, and nothing else**: no other
  container, no process, no compose project. It never guesses the name: without `BRIDGE_CONTAINER`, or when no
  running container has that name, it exits `2` before it calls ITB.
- **It is not part of `run-net.sh`.** The net compares adapters, and the Python reference adapter keeps nothing over
  a restart and cannot pass this run; the jar has no container to restart.
- It needs what `run-iua-person.sh` needs (ch-iua, private); `SKIP_IUA=1` prints that it was skipped and exits `0`.
  ITB's parameter `GazelleSimAdapter` must point at the same bridge (`itb/use-adapter.sh`).

### The tokens

A bridge can run with a token for `/interactions` and one for the GITB operations
([README](../README.md#authentication)); by default it has neither, and nothing here changes. For a bridge that
has them, give the scripts the same values in their environment:

```bash
BRIDGE_INTERACTIONS_TOKEN=... itb/run-iua-person.sh     # sent to GET /interactions and POST /interactions/<id>
BRIDGE_MESSAGING_TOKEN=... itb/run-gazelle-sim.sh       # sent with the scripts' check, GET /getModuleDefinition
```

- With `BRIDGE_INTERACTIONS_TOKEN` set, every request of the scripts to the adapter's `/interactions` carries
  `Authorization: Bearer <token>`; with `BRIDGE_MESSAGING_TOKEN` set, the check of the adapter does. Without the
  variables the requests are byte for byte the ones made before the tokens existed.
- The scripts themselves call no other GITB operation: ITB does, and ITB sends the messaging token only when the
  parameter `GazelleSimAdapter` is registered as a test service with that header, a step in ITB's user interface
  (see the README).
- A bridge that refuses a script (`401`) ends it before a test session is started, with a message that names `401`
  and the variable to set.
- A token is not printed and not written to `itb/out/`. It reaches `curl` through a file descriptor, not on the
  command line. Keep it out of this repository: no `.env` file here, and `.env` is ignored by git.
- The Python reference adapter knows no token and ignores the header: the net gives the same results through it
  with the variables set.

## Two adapters: have they diverged?

For whoever maintains the bridge and the Python reference adapter (`gazelle-sim-adapter.py` in the private
`maestro-tutorial`, on 8160). A reader of this repository alone has nothing to compare with.

```bash
OIDC_TEST_PASSWORD=... itb/run-net.sh bridge      # GazelleSimAdapter -> :8161, the default part, itb/out/net-bridge.txt
OIDC_TEST_PASSWORD=... itb/run-net.sh python      # GazelleSimAdapter -> :8160, the default part, itb/out/net-python.txt
itb/run-net.sh container http://127.0.0.1:8162     # a bridge in a container on another port, itb/out/net-container.txt
diff itb/out/net-bridge.txt itb/out/net-python.txt
itb/use-adapter.sh bridge  # run-net.sh leaves the parameter at the adapter it ran with
```

On 8161 the container *is* `bridge`: the label names the port's adapter, not how it was started.
`run-net.sh <label> [bridge|python|<url>]` points ITB at the adapter, runs one **part** of the net (the default
part: the eight scripts of the table above that need the realm in the default mode or no realm; with
`REALM=facade` [the facade part](#the-facade-part); any other value of `REALM` is refused), checks the realm's
mode before the first script, keeps
everything they print in `itb/out/net-<label>.log`, and writes the summary `itb/out/net-<label>.txt`: the result
lines, the step lines and the report item lines. **The two adapters have not diverged when `diff` prints
nothing.** Any line counts, unless it is one of the three differences the [README](../README.md#the-interaction-relay)
names as deliberate (a body that is not a JSON object, answers that are not strings, a posted `completed`); the
net exercises none of them.

**One deliberate difference the net does exercise: [progress events](#progress-events).** The bridge reads a
simulator's sequences before a setup, hands `progress_url` to a sequence that declares it, and forwards the
simulator's events to ITB's session log; the Python adapter does none of the three. With a (B) that declares the
parameter, a session through the bridge therefore has log lines that the same session through Python has not. The
summaries are still identical, and must be: session-log lines were never in a summary, and everything that is in
one (results, steps, report items) may not depend on whether a simulator was given `progress_url`. A summary line
that differs between the two adapters is a finding about the simulator, whose report changed with the parameter,
and is not to be filtered away.

The summary leaves out what changes from one run to the next, and nothing else:

- every line that is not a result, step or item line: the scripts' own chatter (session ids, the issuer of a (B)
  session, elapsed seconds, the client's exit) and ITB's session-log lines, which carry times;
- the session id at the end of a result line;
- every UUID, with a counter that follows it. The one place a UUID appears in an item is Hello Gazelle's answer to
  the unknown sequence, `Error id <uuid>-<n>`, where `<n>` counts the simulator's errors. Two runs through the
  *same* adapter differed in exactly this line, which is how it got into the filter.

**A difference the new runs found (2026-12-01, open):** an *unexpected error* of a simulator's report becomes an
item `unexpected error: <the error as JSON>`. The bridge writes that JSON without spaces
(`{"name":"NotGraded","message":…`), the Python adapter as `json.dumps` does (`{"name": "NotGraded", "message": …`),
and the item is cut after 300 characters, so the cut falls two characters apart. The two "nothing listens" runs are
the first of the net with such an item; their summaries differ in exactly these two lines, and in nothing else.
The specification of the item says only that it starts with `unexpected error:` and carries the error. It is not
filtered away and not declared deliberate here: [acceptance.md](../acceptance.md) records it for a decision.

Report sizes and times are in no kept line. `SUMMARY_ONLY=1 itb/run-net.sh <label>` applies the filter again to
an existing log.

## The UI walkthrough

A vendor runs test cases in ITB's user interface; `itb/ui/` does it with Playwright (run here with Node.js 26), in
three parts.

```bash
(cd itb/ui && npm ci && npx playwright install chromium)        # once

ITB_VENDOR_PASSWORD=... node itb/ui/mcsd.mjs          # mCSD ITI-130 Directory: press Start, read the report
ITB_VENDOR_PASSWORD=... node itb/ui/iua-person.mjs    # ch-iua HCP Token Request, run by a person (ch-iua)
ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaAsHcpBasicToken        # part 3: the test cases that run alone
ITB_VENDOR_PASSWORD=... node itb/ui/alone.mjs iuaRsAcceptsValidTokens
ITB_VENDOR_PASSWORD=... OIDC_TEST_PASSWORD=... node itb/ui/alone.mjs oidcIdpCodeFlow
```

- `mcsd.mjs` expects SUCCESS with `ITI-130 - PASSED` in the report step. It needs what `run-mcsd.sh` needs.
- `iua-person.mjs` is the person: it fills the onboarding dialog with the reference client, opens (B)'s
  instructions with the view button, reads the issuer, closes both dialogs, runs `iua-client.py`, and expects
  SUCCESS with (B)'s sequence PASSED. It needs what `run-iua-person.sh` needs (`CH_IUA_SIMULATOR`,
  `IUA_AS_SIM_WORK`). Here the acknowledgement is ITB's own dialog, so the adapter sees the messaging steps only.

- `alone.mjs <test case>` is the third part, for the three new test cases in which nobody acts during the run: it
  presses Start, fills the dialog that asks for the system under test (each field found by its label; the values
  are those of the test case's run script, from the same variables), submits, waits, and expects SUCCESS with the
  simulator's sequence PASSED in the report step. It is the check that the dialogs work for a person: the REST
  runs feed the variables and never render a field. The password of `oidcIdpCodeFlow` comes from
  `OIDC_TEST_PASSWORD` and is typed key by key into ITB's secret field, which shows bullets; the script fails if
  the field shows what was typed. Another test case's name: exit `2` before a browser opens.
  `ITB_UI_PROGRESS=1` opens *View log* after the dialog and requires progress entries before the session ends, as
  below. **Written against ITB 1.30.0's dialog markup and not yet run in a browser** (2026-12-01: no vendor
  password at apply; what ran is its syntax check and its three exits with `2`).
- A fourth part, a person at a relying party for `oidcRpCodeFlowPerson` (facade mode), is not there yet.

Each script exits `0` only on the expected result, and prints the session id the page shows.

`ITB_UI_PROGRESS=1 node itb/ui/iua-person.mjs` also checks [progress events](#progress-events) where a vendor sees
them: after the acknowledgement it opens *View log*, leaves the dialog open, runs the client without touching the
page, and reads the dialog every two seconds. It fails unless entries of a simulator (`[<label>] …`) appear in the
open dialog before the session ends, and, with `ITB_UI_PROGRESS_STEPS` set, unless the first entry of each named
step comes in the order given. It needs the bridge as the adapter and a (B) that declares `progress_url`. Without
the variable the walkthrough is the one of before.

| Variable | Default | |
|---|---|---|
| `ITB_VENDOR_PASSWORD` | none, required | the vendor's password. Without it a script exits with `2` before it opens a browser or writes a file |
| `ITB_VENDOR_USER` | `vendor@example.org` | the account made [above](#the-administrator-and-a-vendor-account-for-the-walkthrough) |
| `OIDC_TEST_PASSWORD` | none | `alone.mjs oidcIdpCodeFlow`: the test user's password, required for that test case; typed into the dialog, not printed or written |
| `ITB_URL` | `http://localhost:9000` | |
| `ITB_UI_SPECIFICATION` | the first statement | the name of the specification, if the vendor has several conformance statements |
| `ITB_UI_TEST_URL` | | the address of the test's execution page, if it is not found by name |
| `ITB_UI_PROGRESS=1` | | `iua-person.mjs`: keep *View log* open while the client runs and require progress entries in it before the session ends |
| `ITB_UI_PROGRESS_STEPS` | | with it: (B)'s step names in the client's order, comma separated, e.g. `"step one,step two"`; unset, the order is not checked |
| `ITB_UI_HEADED=1` | | show the browser |
| `ITB_UI_VIDEO` | | a directory: record the walkthrough as a `.webm` there, slower, with a caption at each step (`ffmpeg -i <file>.webm -c:v libx264 -pix_fmt yuv420p out.mp4` for MP4) |

**The password** is read from the environment and typed into the login form; it is not printed, not written to a
file, and the browser's session is not stored: each script logs in again in a fresh context. Give it in the
environment of the one command, from wherever you keep it, and not in a file here.

The test case is found by name: the entry of the side menu that leads to *My conformance statements*, the
statement, the run button on the test case's row. That, the dialogs' fields and how the page shows the result are
ITB 1.30.0's markup and may differ in another version.

Screenshots (`mcsd-*.png`, `iua-*.png`), (B)'s instructions, the client's log and, with `ITB_UI_PROGRESS=1`, the
progress entries of the open log (`iua-progress-log.png`, `iua-progress-log.txt`) go to `itb/out/ui/`, which is not
tracked.

## Before you commit

```bash
itb/check-public.sh
```

It reads the tracked and the not-ignored files, and the lines added by commits that `origin/main` does not have,
and fails on a path in somebody's home directory or a session scratch directory, a PEM private key, a Markdown
link that leaves the repository, and the name of the private repository `maestro-tutorial` in a script, test or
compose file. Naming it in prose, as here, is allowed.

The suite itself is checked without ITB by `TestSuiteTest` in the Maven build: against `schema/gitb_tdl.xsd`, and
against the bridge's module definition.

## What was run, and what was not

Every command above was run as written on 2026-11-28, with these exceptions:

- `docker compose up -d` and `setup-itb.sh` with the default ports: run with `ITB_UI_PORT=9100 ITB_SRV_PORT=8180`
  and their own project name instead, because another ITB held 9000 and 8080.
- The Hello Gazelle clone, build and start commands: taken from the start script the simulator was started with;
  the simulator was running already and was not started again.
- The administrator's first login, the wizard and *Create user*: taken from the tutorial they were first done for;
  the vendor account existed already.
- `deploy-suite.sh` with keys of *an ITB you have already*: run with the default keys only.

Of what `add-test-cases-more-simulators` added (2026-12-01): the start commands of (C), (A), (D), the reference
Resource Server and the RP simulator, the three new run scripts, and both `run-net.sh` lines of the default part
were run as written (the simulators with JDK 25 first on the `PATH`). Not run: everything of
[the facade part](#the-facade-part) beyond the wrong-mode exit, and `alone.mjs` in a browser.

The results are in [acceptance.md](../acceptance.md).
