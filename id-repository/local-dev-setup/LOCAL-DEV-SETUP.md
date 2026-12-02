# Local development setup for MOSIP ID Repository

## Introduction

This guide is for contributors who want to run and change
`id-repository-service` on their own computer without the full MOSIP platform.
Docker Compose runs the dependencies, and the Java application runs on the
host. After setup, you can call the identity, VID, credential store, and
credential request APIs, run unit and API tests, switch the local ID schema,
and debug the service in an IDE.

The local stack replaces IAM, PMS, UIN/VID/RID generators, WebSub, Data Share,
and BioSDK with WireMock stubs. It is not a production deployment; for cluster
installation, see the [deployment guide](../../deploy/idrepo/README.md).

| Service | Host URL / port |
|---|---|
| **ID Repository** | `http://localhost:8090` |
| PostgreSQL | `localhost:5455` |
| Config Server | `http://localhost:51100/config` |
| WireMock (IAM, PMS, UIN/VID/RID, WebSub, Data Share, BioSDK) | `http://localhost:8082` |
| Key Manager | `http://localhost:8088/v1/keymanager` |
| MinIO API / Console | `http://localhost:9000` / `9001` |
| WebSub partner acknowledgment | `localhost:8085` |

## Choose a setup path

| Setup path | Suitable for | Supported environments                                                                             | Instructions |
|---|---|----------------------------------------------------------------------------------------------------|---|
| Quick setup | Starting the standard local stack with the supplied scripts | macOS or Linux (Bash), Windows Command Prompt, with Git Bash or WSL for the first-time `prep` step | [Quick setup](#quick-setup) |
| Manual setup | Building, configuring, or troubleshooting components one at a time | macOS, Linux, or Git Bash                                                                          | [Manual setup](#manual-setup) |
| IDE run or debug (optional) | Running the service from the IDE, or pausing at breakpoints and stepping through it | IntelliJ IDEA or Visual Studio Code with JDK 21                                                    | [Run and debug in an IDE](#run-and-debug-in-an-ide-optional) |

All paths share [Get the source](#get-the-source),
[Configure the development environment](#configure-the-development-environment),
and [Verify the setup](#verify-the-setup). The IDE path starts after the
Docker dependencies are running from either quick or manual setup.

## System requirements

| Tool | Requirement | Command to verify |
|---|---|---|
| Git | Installed | `git --version` |
| JDK | Version 21 | `java -version` |
| Maven | Version 3.9.6 or later | `mvn -version` |
| Docker | Docker Desktop with Compose V2 | `docker --version` and `docker compose version` |
| curl | Installed | `curl --version` |

On Windows, use `curl.exe` if PowerShell treats `curl` as an alias.

**Windows Git Bash and `pgrep`:** `run-idrepo-local.sh` uses `pgrep` to find
and stop a running ID Repository JAR. Git Bash does not always include it. If
the script prints `pgrep not found`, add the MSYS2 `usr/bin` directory to
`PATH`. The path below is the default MSYS2 install location; adjust it if
MSYS2 is installed elsewhere.

```bash
export PATH="$PATH:/c/msys64/usr/bin"
which pgrep        # expect /c/msys64/usr/bin/pgrep
pgrep --version    # expect a procps-ng version line
```

To keep the change for new terminals:

```bash
echo 'export PATH="$PATH:/c/msys64/usr/bin"' >> ~/.bashrc
source ~/.bashrc
```

`run-idrepo-local.bat` does not need `pgrep`.

**Memory:** The Docker dependencies need memory in addition to the host Java
process. If Docker Desktop is limited to 6 GB, start the dependencies with
`./run-local-stack.sh up-low-mem`, which uses a low-memory overlay of about
3 GB.

**Network:** First-time setup needs internet access to clone the repository,
pull Docker images, and download Maven dependencies. After the images and
build artifacts are available locally, you can start the stack and run smoke
checks offline. Builds that download dependencies or refresh snapshots still
need internet access. If `deps/additional_jars/kernel-ref-idobjectvalidator.jar`
is missing, the setup script clones the `develop` branch of `mosip-ref-impl`
and builds the JAR, which also needs internet access.

## Before you begin

| Prerequisite | Requirement and purpose | How to obtain or verify |
|---|---|---|
| Docker Desktop | Must be running before you start the dependencies | `docker compose version` |
| Git Bash or WSL (Windows only) | Runs `run-local-stack.sh prep` on the first run | `bash --version` |
| Identity object validator JAR | `deps/additional_jars/kernel-ref-idobjectvalidator.jar` must be on the loader path at runtime. Quick setup prepares it. | [Validator JAR instructions](deps/additional_jars/README.md) |
| Key Manager keystore | `keys/mosip-idrepo-ks.p12` is committed and paired with the database seed | [Keystore guide](keys/README.md) |
| IntelliJ IDEA or VS Code (optional) | Only for running or debugging the service from an IDE | [Run and debug in an IDE](#run-and-debug-in-an-ide-optional) |

## Repository and service access

The repository is public, and no MOSIP accounts or service credentials are
needed. The local stack supplies mock authentication through WireMock.

## Get the source

1. MOSIP integrates ongoing work in `develop`. See the
   [MOSIP Branching Strategy](https://github.com/mosip/mosip/wiki/Branching-Strategy)
   for when to use a feature or release branch.

   This guide requires the consolidated service layout. Clone
   `IDREPO-1583-consolidate-idrepo-services` until that layout is merged into
   `develop`. After the merge, use `develop` in the clone and switch commands below.

   ```bash
   git clone --branch IDREPO-1583-consolidate-idrepo-services https://github.com/mosip/id-repository.git
   cd id-repository
   ```

   If you already cloned the repository, run these commands from the
   repository root:

   ```bash
   git fetch origin
   git switch IDREPO-1583-consolidate-idrepo-services
   ```

2. Enter the local setup directory. Unless a step says otherwise, run later
   commands from this directory.

   ```bash
   cd id-repository/local-dev-setup
   ```

## Configure the development environment

The default configuration works without changes.

| Purpose | Where |
|---|---|
| Host application (profiles `default,local`) | [`application-local.properties`](../id-repository-service/src/main/resources/application-local.properties) |
| Container configuration served by Config Server | [`deps/mosip-config/`](deps/mosip-config/) |
| Database users, salts, and Key Manager seed | [`deps/init.sql`](deps/init.sql) |
| WireMock stubs | `deps/wiremock/` |
| Key Manager keystore | `keys/mosip-idrepo-ks.p12` |

The local Config Server uses the files in `deps/mosip-config/`; an external
`mosip-config` checkout is not needed.

```text
local-dev-setup/
├── LOCAL-DEV-SETUP.md        ← this guide
├── AGENTS.md                 ← agent rules
├── run-local-stack.sh        ← prep / up / wipe / smoke (bash)
├── run-idrepo-local.bat|.sh  ← host JVM + wipe / test / sonar
├── postman/                  ← local API collection and environment
├── keys/                     ← local Key Manager keystore
└── deps/
    ├── docker-compose.yml    ← dependencies only
    ├── init.sql
    ├── additional_jars/      ← kernel-ref-idobjectvalidator.jar (loader.path)
    ├── mosip-config/
    ├── wiremock/             ← mappings and response files
    ├── keymanager/           ← DDL + bootstrap
    └── websub-partner-ack/
```

### Configuration and secrets

**Local API authentication:** `mosip.auth.filter_disable=false`

This setting controls whether ID Repository checks who is calling its APIs and
what they are allowed to do. The local setup uses `false` so you can test
authentication and role permissions with WireMock test tokens.

| Value | What happens |
|---|---|
| `false` | The authentication filter is enabled. Protected APIs require a valid token in the `Authorization` cookie. Endpoints that require a role also check that the caller has that role. |
| `true` | The authentication filter is disabled and controller role checks are skipped. Requests can reach the API without a token. Do not use this value for the local setup. |

See [Call the APIs](#call-the-apis) for how to get and use a WireMock test
token.

**Key Manager keystore (HSM and ZK / master keys):** No manual action is
needed. Do not run `bootstrap.sh`, `keys-generator.jar`, or any key
generation step for local setup; the information below is for reference only.

The local Key Manager uses a PKCS12 keystore file instead of an external HSM. The committed `keys/mosip-idrepo-ks.p12` matches
the static seed in `deps/init.sql`. Keep it when resetting the database;
replacing it prevents Key Manager from decrypting the seeded keys.

Key Manager can update `keys/mosip-idrepo-ks.p12` during startup, so it may
appear as modified in `git status`. Leave the local keystore change out of
commits.

**Local databases:** PostgreSQL runs on `localhost:5455`. The users below are
created by `deps/init.sql`; DDL comes from [`db_scripts/`](../../db_scripts/),
and local salts 0–999 are seeded by `init.sql`.

| Database | Schema | App user |
|---|---|---|
| `mosip_idrepo` | `idrepo` | `idrepouser` |
| `mosip_idmap` | `idmap` | `idmapuser` |
| `mosip_credential` | `credential` | `credentialuser` |
| `mosip_keymgr` | `keymgr` | `keymgruser` |

> The keystore, database, and MinIO passwords in `local-dev-setup` are
> local test values defined in the committed configuration. Do not reuse them
> in any shared environment, and do not commit personal credentials, tokens,
> or private keys.

### Prepare dependencies and services

#### Quick setup

1. Start Docker Desktop.
2. On Windows only, on the first run, prepare the validator JAR from Git Bash
   or WSL:

   ```bash
   bash run-local-stack.sh prep
   ```

   On macOS and Linux, the `up` command in [Start the project](#start-the-project)
   runs this step for you.

#### Manual setup

1. Build the service from the Maven parent directory (the `id-repository/`
   folder inside the Git repository):

   ```bash
   cd ..
   mvn -pl id-repository-service -am clean package -DskipTests -Dgpg.skip=true
   ```

   Expect `BUILD SUCCESS` and a JAR at
   `id-repository-service/target/id-repository-service-*.jar`.

2. Check that `local-dev-setup/keys/mosip-idrepo-ks.p12` exists. If it is
   missing, restore the matching file. See the [keystore guide](keys/README.md)
   for the alternative configuration.

3. Check that `local-dev-setup/deps/additional_jars/kernel-ref-idobjectvalidator.jar`
   exists. If it does not, follow the
   [validator JAR instructions](deps/additional_jars/README.md).

The local dependency stack uses the supplied WireMock stubs; no separate
WireMock extension JAR is required.

## Start the project

### Quick setup

1. Start the Docker dependencies. The script prepares the required files and
   starts PostgreSQL and Config Server, then Key Manager, WireMock, MinIO, and
   the WebSub acknowledgment service. Existing volumes are kept.

   macOS / Linux / Git Bash:

   ```bash
   ./run-local-stack.sh up
   ```

   Windows Command Prompt:

   ```bat
   run-idrepo-local.bat up
   ```

2. Build and start ID Repository on the host, outside Docker.

   macOS / Linux / Git Bash:

   ```bash
   ./run-idrepo-local.sh run
   ```

   Windows Command Prompt:

   ```bat
   run-idrepo-local.bat run
   ```

   The batch file uses the Windows JDK and Maven. Leave the application
   running in its terminal. Logs are written to `.local/logs/`.

### Manual setup

1. From the Maven parent directory, start the Docker dependencies and wait for
   them to become healthy:

   ```bash
   cd local-dev-setup/deps
   docker compose up -d --remove-orphans
   docker compose ps
   ```

2. Return to the Maven parent directory and start the application:

   ```bash
   cd ../..
   java \
     --add-opens java.base/java.lang=ALL-UNNAMED \
     --add-opens java.base/java.lang.reflect=ALL-UNNAMED \
     --add-opens java.base/java.io=ALL-UNNAMED \
     -Dloader.path="$PWD/local-dev-setup/deps/additional_jars/kernel-ref-idobjectvalidator.jar" \
     -Dspring.cloud.config.uri=http://localhost:51100/config \
     -Dspring.config.import=configserver:http://localhost:51100/config \
     -Dspring.cloud.config.label=develop \
     -Dspring.profiles.active=default,local \
     -Dspring.cloud.config.override-none=true \
     -Dspring.cloud.loadbalancer.enabled=false \
     -Dserver.port=8090 \
     -jar "$(ls id-repository-service/target/id-repository-service-*.jar | grep -vE 'sources|javadoc')"
   ```

   The build also creates `-sources` and `-javadoc` JARs, so the command
   selects the executable JAR. The application uses
   `application-local.properties` to reach the dependencies on localhost.

If startup fails, check the application output (or `.local/logs/` for the
scripted path) and see [Troubleshooting](#troubleshooting).

## Verify the setup

A running Java process does not mean the service is ready. Wait for the
following checks to pass.

1. After the application starts, open a second terminal in the local setup
   directory and run the smoke checks.

   macOS / Linux / Git Bash:

   ```bash
   ./run-idrepo-local.sh smoke
   ```

   Windows Command Prompt:

   ```bat
   run-idrepo-local.bat smoke
   ```

2. Expect `All smoke checks passed.` If a check fails, note its name and see
   [Troubleshooting](#troubleshooting).

To run the same checks by hand (for example, after manual setup):

```bash
curl -s http://localhost:8090/actuator/health
curl -s http://localhost:8088/v1/keymanager/actuator/health
curl -s http://localhost:8082/v1/idgenerator/uin
curl -s http://localhost:8082/v1/ridgenerator/generate/rid/10001/10001
curl -s "http://localhost:8082/v1/masterdata/idschema/latest?schemaVersion=0"
```

| Check | Expect |
|---|---|
| ID Repository / Key Manager health | `"status":"UP"` |
| idgenerator UIN | JSON with a numeric `uin` |
| ridgenerator RID | HTTP 200 with a generated RID |
| idschema | HTTP 200 with `schemaJson` |

## Make a change and run checks

1. Edit the service code, then rebuild and restart it from the local setup
   directory with `./run-idrepo-local.sh run` (or `run-idrepo-local.bat run`).
   Rerun the [smoke checks](#verify-the-setup).

2. Run the JUnit unit tests in a separate terminal from the Git repository
   root:

   ```bash
   cd id-repository
   mvn -pl id-repository-service -am test -Dgpg.skip=true
   ```

   Expect `BUILD SUCCESS`. Start the tests only after any running build has
   finished; another build in the same directory can delete files the tests
   need. If that happens, let the build finish and rerun the tests.

3. Run the local API smoke suite while the application and dependencies are
   running. From the Git repository root:

   macOS / Linux / Git Bash:

   ```bash
   cd api-test
   ./run-local-smoke.sh smoke
   ```

   Windows Command Prompt:

   ```bat
   cd api-test
   run-local-smoke.bat smoke
   ```

   Windows PowerShell:

   ```powershell
   cd api-test
   .\run-local-smoke.bat smoke
   ```

   The scripts are in `api-test/`, not `local-dev-setup/`. Running
   `./run-local-smoke.sh` from `local-dev-setup` fails with
   `No such file or directory`.

   The run ends with the exit code and log location, for example:

   ```text
   ===== run-local-smoke end exit=0 =====
   Log written: <repo>/api-test/.local/logs/run-local-smoke-<timestamp>.log
   ```

   `exit=0` means the runner completed normally. Check the HTML report
   under `api-test/testng-report/` for pass, fail, and skip counts; see
   [Reports](../../api-test/README.md#reports).

   For the full regression suite and report locations, see the
   [API test guide](../../api-test/README.md). Some handle-specific tests need
   a different [local ID schema](#switch-the-local-id-schema).

Passing unit tests show that the code compiles and its unit behaviour is
intact. Passing API smoke tests show that the running service handles real
HTTP requests against the local dependencies. Neither replaces testing on a
full MOSIP environment. For the contribution workflow, see the
[MOSIP contribution guide](https://docs.mosip.io/1.2.0/community/code-contributions).

### Call the APIs

Requests to protected endpoints require a WireMock test token. Without it,
the service returns `KER-ATH-401` (`Authentication Failed`).

1. Get a JWT from WireMock (`mosip-idrepo-client`, role `ID_REPOSITORY`):

   ```bat
   curl.exe -s -X POST "http://localhost:8082/v1/authmanager/authenticate/clientidsecretkey" ^
     -H "Content-Type: application/json" ^
     -d "{\"id\":\"string\",\"version\":\"string\",\"requesttime\":\"2026-10-13T12:00:00.000Z\",\"metadata\":{},\"request\":{\"clientId\":\"mosip-idrepo-client\",\"secretKey\":\"local-secret\",\"appId\":\"idrepo\"}}"
   ```

   Copy `response.token`.

2. Send it as the cookie `Authorization=<jwt>`, not as a `Bearer` header:

   ```bat
   curl.exe -s "http://localhost:8090/idrepository/v1/vid/uin/<UIN>" -H "Cookie: Authorization=<token>"
   ```

In Postman, use the collection
[`postman/Id-Repository-Local.postman_collection.json`](postman/Id-Repository-Local.postman_collection.json)
→ **00 - Auth (WireMock) → Client token (idrepo)**.

In Swagger, select **Authorize** and enter the raw JWT. If Try-it still
reports a missing token, use curl or Postman with the Cookie header. The
application must be running to open these pages.

| API | Swagger UI |
|---|---|
| Identity | http://localhost:8090/idrepository/v1/identity/swagger-ui/index.html |
| VID | http://localhost:8090/idrepository/v1/swagger-ui/index.html (select **MOSIP ID-Repository VID** if needed) |
| Credential service | http://localhost:8090/v1/credentialservice/swagger-ui/index.html |
| Credential request | http://localhost:8090/v1/credentialrequest/swagger-ui/index.html |

When adding an identity, use a UIN returned by
`GET http://localhost:8082/v1/idgenerator/uin`. An invented UIN can cause
`IDR-IDC-002`. For a draft request, include `?UIN=` only if that UIN already
exists in `idrepo.uin`. With an empty database, add the identity first or omit
the parameter.

#### Add an identity

This works the same after Quick setup or Manual setup. It uses the Postman
collection above, which already has a valid request body.

1. Run **00 - Auth (WireMock) → Client token (idrepo)** and copy
   `response.token` into the cookie as described above.
2. Run **01 - Dependencies (WireMock) → Generate UIN** and set the collection
   variable `uin` to `response.uin`.
3. Set the collection variable `registrationId` to a new value (any unused
   numeric RID).
4. Run **02 - Identity → Add Identity**
   (`POST /idrepository/v1/identity/`).

**Expected result:** HTTP 200 with `"errors": null` and
`response.status` = `ACTIVATED`.

**Verify:** Run **02 - Identity → Retrieve Identity (idvid)** with the same
UIN; it returns the identity. If you get an error, see
[`IDR-IDC-002`, `IDR-IDC-007`, or `IDR-IDC-012`](#idr-idc-002-idr-idc-007-or-idr-idc-012-when-adding-an-identity).

### Switch the local ID schema

WireMock serves the active schema from
`deps/wiremock/__files/idschema-latest-active.json` for every `schemaVersion`
query value. The default response contains schema `1001`, version `0.1`, with
the schema stored as an escaped JSON string in `response.schemaJson`.

In the default schema, `email` and `phone` are string handles and
`functionalId` is an array handle. Email array-handle tests are skipped with
the default schema and become eligible when `email` is an array of
`{value, tags}` objects.

1. From `local-dev-setup`, run `./run-local-stack.sh idschema email-handle`.
   Use `diff-handle` for the license-number variant or `default` to restore the
   original schema. On Windows, use `bash run-local-stack.sh` with the same
   arguments. If you started the stack with `up-low-mem`, set `LOW_MEM=1` so
   WireMock uses the same Compose overlay.
2. Verify that WireMock returns the expected schema, and inspect
   `response.schemaJson` for the expected handle definitions:

   ```bash
   curl -fsS "http://localhost:8082/v1/masterdata/idschema/latest?schemaVersion=0"
   ```

3. Run `./run-idrepo-local.sh stop` and then `./run-idrepo-local.sh start` to
   reload the application's schema cache. On Windows, use
   `run-idrepo-local.bat` with the same commands.

To roll back, run `./run-local-stack.sh idschema default` and restart the
application.

### Run and debug in an IDE (optional)

Use this setup to run the service from your IDE instead of the scripts, or to
debug it: pause at breakpoints, inspect variables, and step through the
service when an API request runs. After changing the code, restart the run or
debug session to use the updated version.

1. Keep the Docker dependencies running. If ID Repository is already running
   from a terminal, press `Ctrl+C` there to free port `8090`.
2. Open the Maven parent directory (the `id-repository/` folder inside the Git
   repository) in your IDE. Import it as a Maven project and use JDK 21.
3. Check that `local-dev-setup/deps/additional_jars/kernel-ref-idobjectvalidator.jar`
   exists, then add it to the runtime classpath as described for your IDE.

#### IntelliJ IDEA

1. Open **File → Project Structure → Modules**. Select `id-repository-service`,
   open **Dependencies**, choose **+ → JARs or directories**, and select
   `kernel-ref-idobjectvalidator.jar`.
2. Open **Run → Edit Configurations** and create an **Application**
   configuration. Use JDK 21, set the main class to
   `io.mosip.idrepository.bootstrap.IdRepositoryLauncher`, select
   `id-repository-service` for the module classpath, and set the working
   directory to the Maven parent directory.
3. Under **Modify options**, enable **Add VM options** and enter the options
   below. Set **Shorten command line** to **@argFiles (Java 9+)** so the
   launcher can see the individual classpath entries.
4. Select **Run** to start the service, or set a breakpoint and select
   **Debug** to debug it.

```text
--add-opens=java.base/java.lang=ALL-UNNAMED
--add-opens=java.base/java.lang.reflect=ALL-UNNAMED
--add-opens=java.base/java.io=ALL-UNNAMED
-Dspring.cloud.config.uri=http://localhost:51100/config
-Dspring.config.import=configserver:http://localhost:51100/config
-Dspring.cloud.config.label=develop
-Dspring.profiles.active=default,local
-Dspring.cloud.config.override-none=true
-Dspring.cloud.loadbalancer.enabled=false
-Dserver.port=8090
```

See the
[IntelliJ IDEA Application configuration guide](https://www.jetbrains.com/help/idea/run-debug-configuration-java-application.html).

#### Visual Studio Code

Open the Maven parent directory in VS Code with the Extension Pack for Java
and JDK 21. Create `.vscode/launch.json` or add this configuration to its
existing `configurations` array.

```json
{
  "version": "0.2.0",
  "configurations": [
    {
      "type": "java",
      "name": "Debug ID Repository (local)",
      "request": "launch",
      "mainClass": "io.mosip.idrepository.bootstrap.IdRepositoryLauncher",
      "projectName": "id-repository-service",
      "cwd": "${workspaceFolder}",
      "shortenCommandLine": "argfile",
      "classPaths": [
        "$Auto",
        "${workspaceFolder}/local-dev-setup/deps/additional_jars/kernel-ref-idobjectvalidator.jar"
      ],
      "vmArgs": [
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "-Dspring.cloud.config.uri=http://localhost:51100/config",
        "-Dspring.config.import=configserver:http://localhost:51100/config",
        "-Dspring.cloud.config.label=develop",
        "-Dspring.profiles.active=default,local",
        "-Dspring.cloud.config.override-none=true",
        "-Dspring.cloud.loadbalancer.enabled=false",
        "-Dserver.port=8090"
      ]
    }
  ]
}
```

Select **Debug ID Repository (local)** in **Run and Debug**. Press
**Ctrl+F5** (**Run Without Debugging**) to run the service, or set a
breakpoint and press **F5** to debug it. See the
[VS Code Java debugging guide](https://code.visualstudio.com/docs/java/java-debugging).

Once the service starts on port `8090`, run the
[smoke checks](#verify-the-setup), then use [Swagger or Postman](#call-the-apis)
to send requests. In a debug session, send a request that reaches your
breakpoint.

## Daily use and stopping services

Use `run-idrepo-local.bat` in Windows Command Prompt or `./run-idrepo-local.sh`
on macOS, Linux, or Git Bash. Both scripts accept the same commands and
default to `run`. List them with `help`.

| Command | Maven | Docker / DB | Host JVM |
|---|---|---|---|
| **`run`** (default) | `clean package -Dmaven.test.skip=true` | unchanged | stop if running, then start `:8090` |
| **`start`** | none | unchanged | start existing JAR |
| **`rebuild`** / `build` | `clean package -Dmaven.test.skip=true` | unchanged | not started |
| **`stop`** | none | unchanged | stop `id-repository-service*.jar` |
| **`smoke`** | none | none | HTTP checks (app must be running) |
| **`test`** | `mvn test` (unit) | none | not started |
| **`sonar`** | `mvn verify -Psonar` | none | not started |
| **`up`** | none | start dependencies, **keep volumes** | not started |
| **`wipe`** / `cleardb` | none | delete volumes, then start dependencies | stopped first |
| **`wipe-run`** | same as `run` | same as `wipe` | rebuild and start |

Aliases: `--no-build` → `start`, `--build` → `run`, `clear-db` / `reset` → `wipe`.

- Use `run` after changing Java code or `pom.xml`. Do not use `start` until
  that rebuild has finished.
- Use `start` after a successful `run` or `rebuild` when only the Docker
  dependencies were restarted.
- `stop` does not stop Docker.
- `sonar` writes JaCoCo output to `id-repository-service/target/site/jacoco`.
  Uploading to SonarCloud needs `SONAR_TOKEN`; without it, verify and JaCoCo
  still run but the upload step fails.

For Docker-only tasks, use `run-local-stack.sh` from Bash (on Windows, run
`bash run-local-stack.sh <command>`):

| Command | Effect |
|---|---|
| `up` / `up-low-mem` | Prepare files and start the dependencies (low-memory overlay ≈ 3 GB) |
| `restart` / `restart-low-mem` | Recreate the dependencies in order |
| `down` | Stop and remove containers. **Deletes local PostgreSQL data**; see [Data management and reset](#data-management-and-reset) |
| `wipe` / `wipe-low-mem` | Delete volumes, then start the dependencies |
| `prep` | Prepare the PKCS12 keystore and validator JAR |
| `build` | `mvn package`, skipping tests |
| `status` / `logs` | `docker compose ps` / follow logs (default `keymanager-service`) |
| `idschema <variant>` | Switch the [local ID schema](#switch-the-local-id-schema) |

After changing a JAR or `application-local.properties`, restart the host
application (`stop`, then `run` or `start`). Recreate WireMock only when its
stubs change:

```bash
cd deps
docker compose up -d --force-recreate --no-deps mock-service
# with the low-memory overlay:
docker compose -f docker-compose.yml -f docker-compose.low-mem.yml up -d --force-recreate --no-deps mock-service
```

## Data management and reset

PostgreSQL and MinIO keep local data in Docker volumes between restarts. On
first startup, PostgreSQL runs [`deps/init.sql`](deps/init.sql), which creates
the databases and seeds local salts and Key Manager keys. A fresh setup does
not need a reset. `up`, `restart`, and the host `stop`, `start`, and `run`
commands keep the data.

> **Warning:** `./run-local-stack.sh down` removes the containers, and
> PostgreSQL stores its data in an anonymous Docker volume, so the next `up`
> starts with a freshly initialized database. Use `down` only when you no
> longer need the local data. To pause the dependencies and keep the data, use
> `docker compose stop` from `deps/`, then `./run-local-stack.sh up` to resume.

Reset only when you need an empty database for API tests, need to remove bad
local credential rows, or need to rerun initialization after an `init.sql` or
DDL change.

> **Warning:** Both reset options below delete the PostgreSQL and MinIO Docker
> volumes, including all local identities, VIDs, credentials, and stored
> objects. Back up any local data you need first. Keep
> `keys/mosip-idrepo-ks.p12`; a mismatched keystore causes `KER-KMA-004` and
> other crypto errors.

### Reset using a script

Use `wipe` to reset the data and restart only the Docker dependencies. Use
`wipe-run` to also rebuild and start ID Repository.

```bash
./run-idrepo-local.sh wipe-run
```

On Windows, run `run-idrepo-local.bat wipe-run`.

### Reset manually with Docker Compose

Stop ID Repository, then run these commands from `local-dev-setup/`:

```bash
cd deps
docker compose down -v --remove-orphans
docker compose up -d --remove-orphans
```

Wait for the dependencies to become healthy before restarting the host
application.

## Troubleshooting

### Nothing responds on port 8090

**Possible cause:** The host application is not started or failed during
startup.

**Solution:** Start it with `./run-idrepo-local.sh run` (or
`run-idrepo-local.bat run`) and check `.local/logs/`. Run
`./run-local-stack.sh status` to confirm that the dependencies are healthy.

### `no main manifest attribute` when starting the JAR

This can happen when a build replaces the runnable JAR while ID Repository
is still running, or when `java -jar` is pointed at a sources or Javadoc JAR.

Stop the running instance from its terminal or IDE, then run
`./run-idrepo-local.sh run` (macOS, Linux, or Git Bash) or
`run-idrepo-local.bat run` (Windows Command Prompt). The launcher rebuilds
and selects the runnable JAR. Once startup completes,
`http://localhost:8090/actuator/health` should report `UP`.

### `Port 8090 was already in use`, or the run script says port 8090 is in use

**Possible cause:** Another ID Repository instance is running, often one
started from IntelliJ IDEA or VS Code, or a different application uses port
8090.

**Solution:** `run-idrepo-local.sh run` / `start` (and the `.bat`
equivalents) stop an earlier JAR started by the script. They do not stop other
processes. If port 8090 is still taken, they exit without starting and print
the PID and command line when available.

If the script reports **The owning PID is unavailable**, find the process
using the command for your platform. On Windows, run this in PowerShell
without a `-State` filter:

```powershell
Get-NetTCPConnection -LocalPort 8090 | Select-Object -Unique OwningProcess
```

On macOS or Linux, look for the listener in the output:

```bash
lsof -nP -iTCP:8090
```

Once you have identified the process, stop it from the IDE or use its PID:

```bash
kill <PID>                      # macOS / Linux
taskkill //PID <PID> //F        # Git Bash on Windows
```

```bat
taskkill /PID <PID> /F
```

Then run the script again.

### Config Server connection refused, or unresolved placeholder `mosip.idrepo.crypto.refId.uin`

**Possible cause:** The application uses the wrong Config Server URL or
profiles, or Config Server is not healthy.

**Solution:** Use `http://localhost:51100/config` (not port `51000`) and the
`default,local` profiles. Then run `./run-local-stack.sh restart`.

### HTTP 503 when calling localhost dependencies

**Possible cause:** The Spring Cloud load balancer is enabled.

**Solution:** Set `spring.cloud.loadbalancer.enabled=false`. The `local`
profile already sets it.

### `KER-ATH-401` Authentication Failed

**Possible cause:** The request to a protected endpoint has no WireMock token.

**Solution:** Send the token as the cookie `Authorization=<jwt>`, as described
in [Call the APIs](#call-the-apis).

### `IDR-IDC-002`, `IDR-IDC-007`, or `IDR-IDC-012` when adding an identity

**Possible cause:** `IDR-IDC-002` means the UIN was invented. `IDR-IDC-007` on
a draft means the `?UIN=` value is not in the database. `IDR-IDC-012` means
the UIN already exists.

**Solution:** Use a UIN from `GET http://localhost:8082/v1/idgenerator/uin`.
For drafts, add the identity first or omit `?UIN=`. If you need a clean
database, see [Data management and reset](#data-management-and-reset).

### `IDR-IDS-009` or an empty CBEFF (about 150 B in MinIO)

**Possible cause:** The identity request does not contain valid biometric
data.

**Solution:** Check the biometric data in the identity request.

### `KER-KMA-004` or `KER-KMS-*` errors

**Possible cause:** The keystore or its password does not match the seeded
keys, or Key Manager is unhealthy.

**Solution:** Restore the committed `keys/mosip-idrepo-ks.p12`, then check
`./run-local-stack.sh logs keymanager-service`.

### BioSDK initialization fails or `KER-WSC-101`

**Possible cause:** WireMock is not serving the expected stubs, or the host is
not using the local WebSub URL.

**Solution:** [Recreate `mock-service`](#daily-use-and-stopping-services).
Check that the host uses `mosip.websub.url=http://localhost:8082`. For BioSDK,
you can instead set `mosip.biosdk.default.service.url` to an external BioSDK.

### Database changes are not visible

**Possible cause:** pgAdmin is connected to `postgres/public`, or `init.sql`
changed after the volume was created.

**Solution:** Open the correct database and schema from
[Configuration and secrets](#configuration-and-secrets). To rerun
`init.sql`, see [Data management and reset](#data-management-and-reset).

**Further help:** See [`AGENTS.md`](AGENTS.md) for more symptoms, ask on the
[MOSIP Community](https://community.mosip.io/), or
[report an issue](https://github.com/mosip/id-repository/issues).

## Next steps

- [ID Repository README](../../README.md) and the
  [ID Repository Service README](../id-repository-service/README.md)
- [Service consolidation design](../../docs/design/service-consolidation.md)
- [API test guide](../../api-test/README.md) and [Postman notes](postman/README.md)
- [Configuration guide](../../docs/configuration.md)
- [MOSIP contribution guide](https://docs.mosip.io/1.2.0/community/code-contributions)

## Verification and limitations

This guide follows the documentation in PR #1756. On 2026-11-27, the
following steps were run on macOS (Bash, JDK 21.0.10, Maven 3.9.14, Docker
Compose v5.1.4) against the `IDREPO-1583-sync` branch (commit `3f998ed2`):

| Step | Result |
|---|---|
| Quick setup: `up`, `run`, `smoke` | Passed; `All smoke checks passed.` |
| Manual setup: build, `docker compose up`, `java -jar`, manual curl checks | Passed |
| Call the APIs: WireMock token, cookie, four Swagger pages | Passed |
| Switch the local ID schema: `email-handle`, verify, restart, `default` | Passed |
| JUnit tests | `BUILD SUCCESS`, 0 failures |
| API test smoke suite | 184 tests: 179 passed, 5 skipped, 0 failed |
| `stop`, `start`, `rebuild`, `help`, `status`, `logs`, `down`, `restart` | Passed; `down` deletes PostgreSQL data as described in [Data management and reset](#data-management-and-reset) |

Not verified:

- Windows Command Prompt (`.bat`) commands.
- IntelliJ IDEA and VS Code run and debug configurations.
- `wipe` and `wipe-run`, because they delete local data.
- The `up-low-mem` overlay.

Known limitations:

- The guide refers to `develop` for this repository and for `mosip-ref-impl`.
  Until the feature branches are merged through the release process
  (feature → `develop` → release), use the feature branch instead: clone
  `IDREPO-1583-consolidate-idrepo-services`, and run the setup script with
  `IDOBJECTVALIDATOR_GIT_REF=issue-1633`. `mosip-ref-impl` `develop` currently
  builds validator version `1.4.0-SNAPSHOT`, and the script expects
  `1.4.1-SNAPSHOT`.
- PostgreSQL data is stored in an anonymous Docker volume, so
  `./run-local-stack.sh down` deletes it.
- Windows needs Git Bash or WSL for the first `prep` step and for
  `run-local-stack.sh` commands.
- The manual setup path is documented for Bash only.
