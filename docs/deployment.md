# Docker, Docker Hub and Portainer

Two workflows move a new version of the backend to the server that runs
Portainer:

| Workflow | File | What it does |
| --- | --- | --- |
| Publish image | `.github/workflows/docker-publish.yml` | Builds the backend image and pushes `docker.io/<repo>` to Docker Hub (`latest` on master, plus `sha-<short>` and `v*` tags). |
| Deploy to Portainer | `.github/workflows/deploy-portainer.yml` | Runs after a successful publish (or by hand): updates the Portainer stack through its API with `deploy/portainer-stack.yml` and the backend runtime values, then polls `GET <API_URL>/v3/api-docs` until it answers `200`. |

Local development keeps using `docker-compose.yml` (`docker-compose up --build`),
which builds from source and also starts Postgres. Portainer uses
`deploy/portainer-stack.yml`, which only pulls the published image and talks to
a database given by `SPRING_DATASOURCE_URL`.

## 1. Docker Hub

The web and the backend share the same Docker Hub account, so the secrets are
the same ones already configured for `vdc_react`.

1. Create the repository `serdjd/banda-api` (or another name; then set the
   `DOCKERHUB_REPOSITORY` variable, for example `serdjd/banda-api`).
2. Repository secrets:
   - `DOCKERHUB_USERNAME`
   - `DOCKERHUB_TOKEN` — an access token with read/write scope (Docker Hub ->
     Account settings -> Personal access tokens).

## 2. Secrets and variables

Secrets (GitHub -> Settings -> Secrets and variables -> Actions):

| Secret | Used by | Meaning |
| --- | --- | --- |
| `DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN` | Publish image | Docker Hub credentials. |
| `PORTAINER_API_TOKEN` | Deploy to Portainer | Portainer API token (My account -> Access tokens) allowed to update the stack. |
| `SPRING_SECURITY_JWT_SECRET_KEY` | Deploy to Portainer | Token signing key: Base64, at least 32 decoded bytes. Generate with `openssl rand -base64 48`. **Required before the first deploy** — see the warning below. |
| `SPRING_DATASOURCE_URL` | Deploy to Portainer | JDBC URL of the Postgres the stack uses. |
| `SPRING_DATASOURCE_USERNAME` | Deploy to Portainer | Database user. |
| `SPRING_DATASOURCE_PASSWORD` | Deploy to Portainer | Database password. |
| `SPRING_MAIL_USERNAME` | Deploy to Portainer | Optional SMTP user; unset or empty means no mail authentication. |
| `SPRING_MAIL_PASSWORD` | Deploy to Portainer | Optional SMTP password. |

The deploy workflow sends these as the stack's `env` array on every update, so
the values live in GitHub and **Portainer's copy of them is overwritten by the
next deploy**: change them in GitHub, not in the Portainer UI.

Variables:

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOCKERHUB_REPOSITORY` | `serdjd/banda-api` | Image name without the registry prefix. |
| `PORTAINER_URL` | none (required) | Portainer base URL, no trailing slash, for example `https://<portainer-host>:9443`. Required: this repository is public, so the address is not committed, and the deploy fails before calling anything if the variable is missing. |
| `PORTAINER_STACK_ID` | `97` | Stack id of `banda` (Stacks -> `banda`, the number in the stack's URL). |
| `PORTAINER_ENDPOINT_ID` | `2` | Portainer environment id (usually `2` for `local`). |
| `PORTAINER_TLS_INSECURE` | unset | `true` makes the API call skip certificate verification. Portainer's 9443 serves a Let's Encrypt leaf without the intermediate, so `curl` fails with exit 60 against it. |
| `API_PUBLIC_URL` | `http://127.0.0.1:8080` | URL the deploy workflow polls for readiness. On a runner that is not the Portainer host, set it to the host's published address (`http://<portainer-host>:8080`) or to the Tunnel hostname. |
| `WEB_BASE` | none (set it) | Public URL of the web app, sent as `SPRING_APP_WEB_BASE`. Invitation emails link to it, so it must be the real public web URL (for example `https://<web-hostname>`) and not `localhost`; the stack falls back to `http://localhost:3030` when it is empty. |
| `DEPLOY_RUNS_ON` | `self-hosted` | Runner label for the deploy job. Set it to `banda-deploy` (a label unique to the backend's runner) so the backend does not land on the web's runner, or to `ubuntu-latest` if Portainer is reachable from GitHub. |

The backend image takes **no build args**: everything it needs is read from the
environment at startup, so a changed address or credential is a deploy
workflow change (secret or variable), not a new image.

## 3. Portainer stack

The stack has to exist in Portainer **once**: create it by hand (Stacks -> Add
stack -> name it `banda` -> Web editor -> paste `deploy/portainer-stack.yml` ->
Deploy). From then on the deploy workflow owns the stack file and its
environment: every publish sends `deploy/portainer-stack.yml` and the `env`
array to `PUT /api/stacks/<id>?endpointId=<endpoint>` with
`repullImageAndRedeploy: true`, so editing the file in the Portainer UI is
pointless — the next deploy overwrites it. Edit `deploy/portainer-stack.yml` in
Git instead.

A hand-created stack driven by the API keeps a stable stack id and works whether
or not the stack is deployed from Git.

Portainer CE 2.45 has no stack webhook for compose stacks that are not deployed
from Git: `POST /api/stacks/webhooks/{id}` only resolves Git-backed stacks.
That is why the workflow uses the API token route instead of a webhook URL.

The API call returns as soon as Portainer accepts the update and deploys in the
background, which is why the workflow then polls the API until it answers `200`.

What the stack publishes:

- `banda-api` publishes **8080** on the server. The web container reaches the
  backend through `http://host.docker.internal:8080`, so that port must stay
  published even when the browser never calls it directly.
- The backend stack has **no Cloudflare Tunnel of its own**: Cloudflare publishes
  the web (`https://inventario.sergdm.es`), and the web talks to the backend
  inside the Docker host.

The stack environment, set by the deploy workflow from the secrets and
variables above:

| Name | Required | Meaning |
| --- | --- | --- |
| `SPRING_SECURITY_JWT_SECRET_KEY` | **before the first deploy** | Token signing key: Base64, at least 32 decoded bytes. Generate with `openssl rand -base64 48`. The application refuses to start without a signable key and exits naming `spring.security.jwt.secret-key`, so the first deploy fails until this is set. |
| `SPRING_DATASOURCE_URL` | yes | JDBC URL of the Postgres the stack uses. |
| `SPRING_DATASOURCE_USERNAME` | yes | Database user. |
| `SPRING_DATASOURCE_PASSWORD` | yes | Database password. |
| `SPRING_MAIL_USERNAME` | no | SMTP user; empty means no mail authentication. |
| `SPRING_MAIL_PASSWORD` | no | SMTP password. |
| `WEB_BASE` | no | Public URL of the web app; the stack passes it to the app as `SPRING_APP_WEB_BASE`, which invitation emails link to. |
| `API_IMAGE` | no | Repository variable; pins a version instead of `latest` (empty means the stack file default). |
| `API_PORT` | no | Repository variable; changes the published port (empty means the stack file default). |

No credential is committed anywhere in Git: `deploy/portainer-stack.yml`
interpolates these names from the stack environment, and the values are
supplied by the deploy workflow at deploy time.

If Portainer only answers on `9443` with a certificate `curl` cannot verify, set
the variable `PORTAINER_TLS_INSECURE=true`; the deploy log prints when
verification was skipped.

`repullImageAndRedeploy: true` is what makes `latest` move; without it the stack
keeps the image it already has.

## 4. Local compose and the env file

`docker-compose.yml` (local development) interpolates `${VAR}` for the JWT
secret, the datasource and the SMTP credentials; it commits none of them and
reads them from the shell or an untracked `.env` file in the project directory.
`./gradlew test` on the host needs the same variables, because the integration
tests boot the real application context.

`deploy/portainer-stack.yml` follows the same rule for the other direction:
**the backend stack must hold no credential in Git.** Its environment values
live in the stack environment (fed from the GitHub secrets), and the file only
carries the port, the image tag, the images root path and `WEB_BASE` (defaulting
to `http://localhost:3030`, the local web address) as defaults.

## 5. The deploy runner

A GitHub-hosted runner cannot reach a private LAN address.
The default is a self-hosted runner on the server, which dials GitHub outbound
over HTTPS and then runs the job locally, so its `curl` reaches Portainer and
`127.0.0.1:8080`. Register it from GitHub: Settings -> Actions -> Runners -> New
self-hosted runner, and give it a label unique to the backend
(`RUNNER_LABELS="self-hosted,linux,x64,banda-deploy"`), then set
`DEPLOY_RUNS_ON=banda-deploy` so it never shares a runner with `vdc_react`. The
socket mount (`/var/run/docker.sock`) is what lets the last step call
`docker inspect`; without `docker` that step degrades to a skip.

To use `ubuntu-latest` instead, put Portainer behind its own Cloudflare Tunnel
and set `PORTAINER_URL` to the public hostname and `DEPLOY_RUNS_ON` to
`ubuntu-latest`. The API call then carries the token over the internet, so keep
Portainer behind Access or on the LAN.

## 6. Releasing

1. Push to `master` (or a `v*` tag): *Publish image* builds and pushes.
2. *Deploy to Portainer* runs right after, updates the stack through the
   Portainer API and waits for `GET <API_URL>/v3/api-docs` to answer `200` (30
   attempts, 10 s apart). That probe only passes once Flyway and Hibernate
   validation succeeded, so it is a real readiness check and not just "the
   container started".
3. Both workflows also accept `workflow_dispatch` for a manual run.

An accepted stack update is not proof of a deployment: Portainer returns as soon
as it accepts it, which is why the workflow polls the API and fails when it
never comes back. When the deploy job runs with `docker` available, the last
step prints the `banda-api` container's state, health and image id for the
record.
