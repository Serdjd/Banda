#!/usr/bin/env bash
# Checks the delivery pipeline files against odd/tasks/deploy-pipeline.md (S1-S4).
# Run from anywhere: deploy/verify-deploy-pipeline.test.sh
set -euo pipefail
cd "$(dirname "$0")/.."
fail=0
check() { grep -qF -- "$2" "$1" || { echo "FAIL $1 missing: $2"; fail=1; }; }

# --- S1: docker-publish.yml --------------------------------------------------
ruby -ryaml -e 'YAML.load_file(ARGV[0])' .github/workflows/docker-publish.yml
for s in 'branches: [master]' 'tags: ["v*"]' 'workflow_dispatch:' 'cancel-in-progress: false' \
  'contents: read' 'serdjd/banda-api' 'DOCKERHUB_USERNAME' 'DOCKERHUB_TOKEN' \
  'enable={{is_default_branch}}' 'type=sha,prefix=sha-,format=short' 'type=semver,pattern={{version}}' \
  'platforms: linux/amd64' 'push: true' 'cache-from: type=gha' 'cache-to: type=gha,mode=max'; do
  check .github/workflows/docker-publish.yml "$s"
done
grep -q 'build-args' .github/workflows/docker-publish.yml && { echo 'FAIL S1 build-args present'; fail=1; }
# The summary reads steps.build.outputs.digest, so the build step must carry that id.
grep -q 'id: build' .github/workflows/docker-publish.yml || { echo 'FAIL S1 steps.build has no id: build'; fail=1; }

# --- S2: deploy-portainer.yml -----------------------------------------------
ruby -ryaml -e 'YAML.load_file(ARGV[0])' .github/workflows/deploy-portainer.yml
for s in 'workflow_run:' 'workflows: [Publish image]' 'types: [completed]' 'branches: [master]' \
  "vars.DEPLOY_RUNS_ON || 'self-hosted'" 'environment: production' 'PORTAINER_WEBHOOK_URL' \
  "API_PUBLIC_URL || 'http://127.0.0.1:8080'" 'CONTAINER_NAME: banda-api' \
  'seq 1 30' 'sleep 10' '/v3/api-docs' 'if: always()'; do
  check .github/workflows/deploy-portainer.yml "$s"
done

# --- S3: deploy/portainer-stack.yml -----------------------------------------
t=$(mktemp)
trap 'rm -f "$t"' EXIT
SPRING_SECURITY_JWT_SECRET_KEY=x SPRING_DATASOURCE_URL=x SPRING_DATASOURCE_USERNAME=x \
  SPRING_DATASOURCE_PASSWORD=x docker-compose -f deploy/portainer-stack.yml config > "$t"
for s in 'container_name: banda-api' 'restart: unless-stopped' \
  'APP_STORAGE_IMAGES_ROOT: /app/data/images' 'target: /app/data/images' \
  '/v3/api-docs' 'SPRING_APP_WEB_BASE: http://localhost:3030'; do
  grep -qF -- "$s" "$t" || { echo "FAIL S3 compose missing: $s"; fail=1; }
done
grep -qE '^[[:space:]]*build:' deploy/portainer-stack.yml && { echo 'FAIL S3 build present'; fail=1; }

# --- S4: docs/deployment.md --------------------------------------------------
for s in DOCKERHUB_USERNAME DOCKERHUB_TOKEN PORTAINER_WEBHOOK_URL DOCKERHUB_REPOSITORY \
  DEPLOY_RUNS_ON API_PUBLIC_URL SPRING_SECURITY_JWT_SECRET_KEY 'openssl rand -base64 48' \
  'banda-deploy' '.env'; do
  check docs/deployment.md "$s"
done

# --- no credential literal and no private address in any of them -------------
FILES=".github/workflows/docker-publish.yml .github/workflows/deploy-portainer.yml deploy/portainer-stack.yml docs/deployment.md"
git grep --no-index -qE '(password|passwd|token|api[_-]?key)[^$A-Za-z0-9_:]*[:=][[:space:]]*[A-Za-z0-9+/=_-]{6,}' -- $FILES \
  && { echo 'FAIL credential literal'; fail=1; }
git grep --no-index -qE '192\.168\.' -- $FILES && { echo 'FAIL private address'; fail=1; }

[ "$fail" -eq 0 ] && echo "deploy pipeline checks OK"
exit "$fail"
