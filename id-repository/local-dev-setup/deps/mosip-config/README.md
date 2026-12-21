# Bundled MOSIP config (local deps stack)

Spring Cloud Config Server in this stack serves files from **this folder** (`./mosip-config` → `/mosip-config`).  
Do **not** point compose at an external `D:\Project\Mosip\mosip-config` checkout for laptop runs.

## ID-Repository relevant files

Synced from a local `mosip-config` checkout and then adjusted for compose DNS:

| File | Role |
|------|------|
| `application-default.properties` | Shared service URLs (WireMock, keymanager, datashare, BioSDK, id-repo) |
| `id-repository-default.properties` | ID-Repo / credential DB, MinIO, BioSDK, datashare create URL |
| `kernel-default.properties` | Keymanager PKCS12 + DB host (`postgres`) |
| `credential-request-default.properties` | Credential request generator |
| `credential-service-default.properties` | Credential service / VC context URLs |

Local overrides (examples): `postgres`, `mock-service:8082`, `keymanager-service:8088`, `minio:9000`, `mosip.auth.filter_disable=false`.

## Refresh from an external mosip-config

Copy the five files above from your `mosip-config` repo into this directory, then re-apply the compose URL/password overrides (see [Configure the development environment](../../LOCAL-DEV-SETUP.md#configure-the-development-environment)). Do not leave `api-internal.*.mosip.net` / cluster DB hosts in these files.

## Host IDE / Maven

Use `id-repository-service/src/main/resources/application-local.properties` with `-Dspring.profiles.active=local` (published localhost ports), not this folder.
