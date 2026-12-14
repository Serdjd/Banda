# Publish and deploy pipeline for the backend
Branch: `master`. Verification: YAML parse, `docker-compose config`, grep for credentials.

Objective: give the backend image the same delivery path the web already has — build and push the image to Docker Hub from GitHub Actions, then redeploy the Portainer stack through its webhook and wait for the API to answer again.

Reference semantics live in the sibling web repository, `/Users/sergiodobladomunoz/Developer/Personal/vdc_react`: `.github/workflows/docker-publish.yml`, `.github/workflows/deploy-portainer.yml`, `deploy/portainer-stack.yml` and `docs/deployment.md`. Adapt the names, the probe and the repository; do not invent a different lifecycle.

## Specs

### S1 — `docker-publish.yml` builds and pushes the backend image
Acceptance: triggers on push to `master`, on tags `v*`, and `workflow_dispatch`; concurrency group per ref without cancelling; `permissions: contents: read`; image name from `vars.DOCKERHUB_REPOSITORY` defaulting to `serdjd/banda-api`; login with `secrets.DOCKERHUB_USERNAME` and `secrets.DOCKERHUB_TOKEN`; `docker/metadata-action` tags `latest` only on the default branch, `sha-<short>`, and semver; `docker/build-push-action` for `linux/amd64`, push on, gha cache; a job summary naming image, tags and digest. The backend image needs no build args.
Checks: YAML parses; no credential literal in the file; the tag rules match the web's workflow.

### S2 — `deploy-portainer.yml` redeploys and proves it
Acceptance: `workflow_run` on `Publish image` completed for `master`, plus `workflow_dispatch`, guarded so the job only runs on success or a manual start; `runs-on: ${{ vars.DEPLOY_RUNS_ON || 'self-hosted' }}`; `environment: production`; POST to `secrets.PORTAINER_WEBHOOK_URL` that fails the job on a non-2xx answer or a missing secret; then a bounded poll (30 attempts, 10 s apart) of `GET <API_URL>/v3/api-docs` until it answers 200, which is the readiness probe that only passes once Flyway and Hibernate validation succeeded; finally a best-effort `docker inspect` of `banda-api` reporting state, health and image id. The API URL comes from `vars.API_PUBLIC_URL` with a loopback default on the published port.
Checks: YAML parses; no credential literal; the probe path and container name are the backend's.

### S3 — `deploy/portainer-stack.yml` runs the published image with no build
Acceptance: no `build:` section; `image` from `${API_IMAGE:-docker.io/serdjd/banda-api:latest}`; fixed `container_name: banda-api`; `restart: unless-stopped`; the published API port; the API healthcheck reading `/v3/api-docs`; a durable path for member photos (`APP_STORAGE_IMAGES_ROOT=/app/data/images` on a named volume); and every runtime value that is a credential or deployment-specific address comes from the stack's environment, set in Portainer, never committed: `SPRING_SECURITY_JWT_SECRET_KEY`, `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `WEB_BASE`. The file states in a comment that the application refuses to start without a signable `SPRING_SECURITY_JWT_SECRET_KEY` (Base64, at least 32 decoded bytes) and that the first deploy therefore fails until Portainer has it.
Checks: `docker-compose -f deploy/portainer-stack.yml config` validates with the required variables supplied; no credential literal in the file.

### S4 — `docs/deployment.md` states what the operator must configure
Acceptance: the document lists the GitHub secrets to load in this repository (`DOCKERHUB_USERNAME`, `DOCKERHUB_TOKEN`, `PORTAINER_WEBHOOK_URL`), the repository variables (`DOCKERHUB_REPOSITORY`, `DEPLOY_RUNS_ON`, `API_PUBLIC_URL`), and the Portainer stack environment, marking `SPRING_SECURITY_JWT_SECRET_KEY` as required before the first deploy and telling how to generate one (`openssl rand -base64 48`); it also warns that the local `docker-compose.yml` interpolates `${VAR}` from a project env file and that the backend stack must hold no credential in Git.
Checks: reading the file against S1-S3.

### S5 — Out of scope
Creating the GitHub secrets and variables, the Portainer stack, and the first real deploy are the owner's actions; this unit only lands the files that use them. The `environment: production` protection rules, if any, stay as the repository configures them.

## Tasks
- T1 — S1, S2 — delegated to gentle-ai-worker — `.github/workflows/docker-publish.yml`, `.github/workflows/deploy-portainer.yml`. Risk: item 5 (CI and delivery).
- T2 — S3, S4 — delegated to gentle-ai-worker — `deploy/portainer-stack.yml`, `docs/deployment.md`. Risk: item 5.

## Log
L1 — User request, relayed by the web agent (verbatim from the relay): «el humano me pide que te pase esto — quiere que el back tenga también su workflow de despliegue usando los MISMOS secretos de Docker Hub».
L2 — Relay detail: use the same Docker Hub secrets, `DOCKERHUB_REPOSITORY` defaulting to `serdjd/banda-api`, probe `GET /v3/api-docs`, container name `banda-api`, runner label `banda-deploy` (so both projects do not fight for the same self-hosted runner), and the Portainer stack with no credentials in it.
L3 — Evidence: the web repository already has the working pair of workflows and the Portainer stack; those files are the reference for the semantics to copy.
L4 — Verification: independent gentle-ai-verify passed S2, S3 and S4 and failed S1 on one clause: the summary read `steps.build.outputs.digest` while the build step had no `id: build`, so the digest was always empty (the same defect exists in the reference workflow). Fixed by adding `id: build`, and `deploy/verify-deploy-pipeline.test.sh` now asserts it together with S1-S4; the script passes. Also fixed after verification: the wording in docs/deployment.md about the stack defaults (it also defaults WEB_BASE to http://localhost:3030), the private LAN address removed from the new files, and a note that some Portainer Community editions expose webhooks only for stacks deployed from Git, with the API-token route named as the fallback.
