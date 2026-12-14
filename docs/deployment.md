# Docker, Docker Hub and Portainer

Two workflows move a new version of the backend to the server that runs
Portainer:

| Workflow | File | What it does |
| --- | --- | --- |
| Publish image | `.github/workflows/docker-publish.yml` | Builds the backend image and pushes `docker.io/<repo>` to Docker Hub (`latest` on master, plus `sha-<short>` and `v*` tags). |
| Deploy to Portainer | `.github/workflows/deploy-portainer.yml` | Runs after a successful publish (or by hand): calls the Portainer stack webhook, then polls `GET <API_URL>/v3/api-docs` until it answers `200`. |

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

## 2. Repository variables

| Variable | Default | Meaning |
| --- | --- | --- |
| `DOCKERHUB_REPOSITORY` | `serdjd/banda-api` | Image name without the registry prefix. |
| `API_PUBLIC_URL` | `http://127.0.0.1:8080` | URL the deploy workflow polls for readiness. On a runner that is not the Portainer host, set it to the host's published address (`http://<portainer-host>:8080`) or to the Tunnel hostname. |
| `DEPLOY_RUNS_ON` | `self-hosted` | Runner label for the deploy job. Set it to `banda-deploy` (a label unique to the backend's runner) so the backend does not land on the web's runner, or to `ubuntu-latest` if Portainer is reachable from GitHub. |
| `PORTAINER_TLS_INSECURE` | unset | `true` makes the webhook call skip certificate verification. Portainer's 9443 serves a Let's Encrypt leaf without the intermediate, so `curl` fails with exit 60 against it. |

The backend image takes **no build args**: everything it needs is read from the
environment at startup, so a changed address or credential is a stack change in
Portainer, not a new image.

## 3. Portainer stack

1. Portainer -> Stacks -> Add stack -> name it `banda`.
2. Web editor: paste `deploy/portainer-stack.yml`. (The repository is private,
   so a Git-based stack would need credentials; the web editor avoids that.)
3. Stack environment variables:

   | Variable | Required | Meaning |
   | --- | --- | --- |
   | `SPRING_SECURITY_JWT_SECRET_KEY` | **before the first deploy** | Token signing key: Base64, at least 32 decoded bytes. Generate with `openssl rand -base64 48`. The application refuses to start without a signable key, so the first deploy fails until this is set. |
   | `SPRING_DATASOURCE_URL` | yes | JDBC URL of the Postgres the stack uses. |
   | `SPRING_DATASOURCE_USERNAME` | yes | Database user. |
   | `SPRING_DATASOURCE_PASSWORD` | yes | Database password. |
   | `SPRING_MAIL_USERNAME` | no | SMTP user; empty means no mail authentication. |
   | `SPRING_MAIL_PASSWORD` | no | SMTP password. |
   | `WEB_BASE` | no | Public URL of the web app; invitation emails link to it (`SPRING_APP_WEB_BASE`). |
   | `API_IMAGE` | no | Pin a version instead of `latest`. |
   | `API_PORT` | no | Change the published port. |

   No credential is committed anywhere in Git: `deploy/portainer-stack.yml`
   only interpolates these names from the Portainer stack environment.
4. Deploy the stack, then open the stack -> Webhooks -> create one and copy its
   URL (`http://<portainer-host>:9000/api/webhooks/<uuid>`). Confirm that your
   Portainer edition offers a webhook for a stack created in the web editor: some
   Community editions expose webhooks only for stacks deployed from Git. If yours
   does not, drive the redeploy through the Portainer API with an access token
   instead and put that call in the deploy workflow where the webhook POST is.
5. Repository secret: `PORTAINER_WEBHOOK_URL` = that URL.

If Portainer only answers on `9443` with a certificate `curl` cannot verify, set
the variable `PORTAINER_TLS_INSECURE=true`; the deploy log prints when
verification was skipped.

The webhook redeploys the stack and pulls the image again. That is what makes
`latest` move; without a webhook the stack keeps the image it already has.

## 4. Local compose and the env file

`docker-compose.yml` (local development) interpolates `${VAR}` for the JWT
secret, the datasource and the SMTP credentials; it commits none of them and
reads them from the shell or an untracked `.env` file in the project directory.
`./gradlew test` on the host needs the same variables, because the integration
tests boot the real application context.

`deploy/portainer-stack.yml` follows the same rule for the other direction:
**the backend stack must hold no credential in Git.** Its environment values
live in Portainer's stack environment, and the file only carries the port, the
image tag, the images root path and `WEB_BASE` (defaulting to
`http://localhost:3030`, the local web address) as defaults.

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

To use `ubuntu-latest` instead, put Portainer behind its own Cloudflare Tunnel,
set `PORTAINER_WEBHOOK_URL` to the public hostname and `DEPLOY_RUNS_ON` to
`ubuntu-latest`. The webhook carries no credentials, so keep it behind Access
or on the LAN.

## 6. Releasing

1. Push to `master` (or a `v*` tag): *Publish image* builds and pushes.
2. *Deploy to Portainer* runs right after, calls the webhook and waits for
   `GET <API_URL>/v3/api-docs` to answer `200` (30 attempts, 10 s apart). That
   probe only passes once Flyway and Hibernate validation succeeded, so it is a
   real readiness check and not just "the container started".
3. Both workflows also accept `workflow_dispatch` for a manual run.

Accepted webhook is not proof of a deployment: the webhook returns as soon as
Portainer accepts it, which is why the workflow polls the API and fails when it
never comes back. When the deploy job runs with `docker` available, the last
step prints the `banda-api` container's state, health and image id for the
record.
