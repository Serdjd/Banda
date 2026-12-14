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
  "vars.DEPLOY_RUNS_ON || 'self-hosted'" 'environment: production' 'PORTAINER_API_TOKEN' \
  'X-API-Key' '-X PUT' 'api/stacks/' 'endpointId=' 'actions/checkout' \
  'repullImageAndRedeploy' 'prune":false' 'head -c 600' \
  'vars.WEB_BASE' 'vars.API_IMAGE' 'vars.API_PORT' \
  "API_PUBLIC_URL || 'http://127.0.0.1:8080'" 'CONTAINER_NAME: banda-api' \
  'POSTGRES_PASSWORD' 'SPRING_DATASOURCE_URL' \
  'seq 1 30' 'sleep 10' '/v3/api-docs' 'if: always()'; do
  check .github/workflows/deploy-portainer.yml "$s"
done
# The webhook route cannot work: Portainer CE 2.45 has no webhook for a stack
# that was not deployed from Git.
grep -q 'PORTAINER_WEBHOOK_URL' .github/workflows/deploy-portainer.yml \
  && { echo 'FAIL S2 webhook route still present'; fail=1; }
# The stack derives the datasource credentials from POSTGRES_*, so the workflow
# must not send them separately.
for s in SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD; do
  grep -q "$s" .github/workflows/deploy-portainer.yml \
    && { echo "FAIL S2 workflow still sends $s"; fail=1; }
done

# --- S3: deploy/portainer-stack.yml -----------------------------------------
t=$(mktemp)
trap 'rm -f "$t"' EXIT
SPRING_SECURITY_JWT_SECRET_KEY=x POSTGRES_PASSWORD=x \
  docker-compose -f deploy/portainer-stack.yml config > "$t"
for s in 'container_name: banda-api' 'restart: unless-stopped' \
  'APP_STORAGE_IMAGES_ROOT: /app/data/images' 'target: /app/data/images' \
  '/v3/api-docs' 'SPRING_APP_WEB_BASE: http://localhost:3030' \
  'container_name: banda-db' 'image: postgres:17-alpine' \
  'POSTGRES_DB: banda' 'POSTGRES_USER: banda' 'POSTGRES_PASSWORD: x' \
  'SPRING_DATASOURCE_URL: jdbc:postgresql://db:5432/banda' \
  'SPRING_DATASOURCE_USERNAME: banda' 'SPRING_DATASOURCE_PASSWORD: x' \
  'pg_isready' 'target: /var/lib/postgresql/data' 'db-data'; do
  grep -qF -- "$s" "$t" || { echo "FAIL S3 compose missing: $s"; fail=1; }
done
ruby -ryaml -e '
  c = YAML.load_file(ARGV[0])
  db = c.dig("services", "db") or abort "FAIL S3 db service missing"
  abort "FAIL S3 db publishes host ports" if db["ports"] && !db["ports"].empty?
  dep = c.dig("services", "api", "depends_on", "db", "condition")
  abort "FAIL S3 api depends_on db condition is #{dep.inspect}" unless dep == "service_healthy"
  vols = c["volumes"] || {}
  abort "FAIL S3 db-data volume missing" unless vols.key?("db-data")
  abort "FAIL S3 images volume missing" unless vols.key?("images")
' "$t" || fail=1
grep -qE '^[[:space:]]*build:' deploy/portainer-stack.yml && { echo 'FAIL S3 build present'; fail=1; }
grep -qE 'POSTGRES_PASSWORD:[[:space:]]*\$\{POSTGRES_PASSWORD:-' deploy/portainer-stack.yml \
  && { echo 'FAIL S3 POSTGRES_PASSWORD has a committed default'; fail=1; }

# --- S4: docs/deployment.md --------------------------------------------------
for s in DOCKERHUB_USERNAME DOCKERHUB_TOKEN PORTAINER_API_TOKEN DOCKERHUB_REPOSITORY \
  DEPLOY_RUNS_ON API_PUBLIC_URL PORTAINER_URL PORTAINER_STACK_ID PORTAINER_ENDPOINT_ID \
  PORTAINER_TLS_INSECURE WEB_BASE SPRING_SECURITY_JWT_SECRET_KEY SPRING_DATASOURCE_URL \
  POSTGRES_PASSWORD POSTGRES_DB POSTGRES_USER SPRING_MAIL_USERNAME \
  SPRING_MAIL_PASSWORD 'openssl rand -base64 48' \
  'banda-deploy' '.env' 'host.docker.internal:8080' 'API' 'Stacks'; do
  check docs/deployment.md "$s"
done
grep -q 'PORTAINER_WEBHOOK_URL' docs/deployment.md \
  && { echo 'FAIL S4 webhook route still documented'; fail=1; }

# --- no credential literal and no private address in any of them -------------
FILES=".github/workflows/docker-publish.yml .github/workflows/deploy-portainer.yml deploy/portainer-stack.yml docs/deployment.md"
git grep --no-index -qE '(password|passwd|token|api[_-]?key)[^$A-Za-z0-9_:]*[:=][[:space:]]*[A-Za-z0-9+/=_-]{6,}' -- $FILES \
  && { echo 'FAIL credential literal'; fail=1; }
git grep --no-index -qE '192\.168\.' -- $FILES && { echo 'FAIL private address'; fail=1; }


# --- S2: the PUT env array names every variable the stack file interpolates ----
ruby -ryaml -rset -e '
  stack = Set.new(File.read("deploy/portainer-stack.yml").scan(/\$\{([A-Z0-9_]+)/).flatten)
  step  = YAML.load_file(".github/workflows/deploy-portainer.yml")["jobs"]["deploy"]["steps"]
            .find { |s| s["name"] == "Update the Portainer stack" }["run"]
  sent  = Set.new(step.scan(/add_env\s+([A-Z0-9_]+)/).flatten)
  missing = (stack - sent).to_a
  abort "FAIL S2 stack interpolates but payload omits: #{missing.join(", ")}" unless missing.empty?
  extra = (sent - stack).to_a
  abort "FAIL S2 payload sends unknown env: #{extra.join(", ")}" unless extra.empty?
' || fail=1


# --- S2: required loop and optional guards -----------------------------------
ruby -ryaml -e '
  step = YAML.load_file(".github/workflows/deploy-portainer.yml")["jobs"]["deploy"]["steps"]
           .find { |s| s["name"] == "Update the Portainer stack" }["run"]
  req = step[/for name in([\s\S]*?)do/, 1]
  abort "FAIL S2 required loop lacks POSTGRES_PASSWORD" unless req.include?("POSTGRES_PASSWORD")
  abort "FAIL S2 missing-value guard runs after curl" unless step.index("Missing required value") < step.index("curl -sS")
  %w[POSTGRES_DB POSTGRES_USER SPRING_DATASOURCE_URL].each do |n|
    abort "FAIL S2 #{n} not guarded by -n" unless step =~ /if \[ -n "\$\{#{n}:-}" \]; then\s+add_env #{n} /
  end
' || fail=1

# --- S3: custom credentials reach the db healthcheck and the api env ---------
t2=$(mktemp)
trap 'rm -f "$t" "$t2"' EXIT
SPRING_SECURITY_JWT_SECRET_KEY=jk POSTGRES_PASSWORD=pw POSTGRES_USER=alice POSTGRES_DB=alicedb \
  docker-compose -f deploy/portainer-stack.yml config > "$t2" 2>/dev/null
ruby -ryaml -e '
  c = YAML.load_file(ARGV[0]); db = c["services"]["db"]; api = c["services"]["api"]
  abort "FAIL S3 db env creds" unless db.dig("environment","POSTGRES_USER") == "alice" && db.dig("environment","POSTGRES_PASSWORD") == "pw"
  abort "FAIL S3 healthcheck not interpolated" unless db.dig("healthcheck","test").join(" ").include?("pg_isready -U alice -d alicedb")
  abort "FAIL S3 api creds diverge" unless api.dig("environment","SPRING_DATASOURCE_USERNAME") == "alice" && api.dig("environment","SPRING_DATASOURCE_PASSWORD") == "pw"
' "$t2" || fail=1

# --- S4: every secret/variable read by any workflow is documented ------------
ruby -e '
  wf = %w[.github/workflows/docker-publish.yml .github/workflows/deploy-portainer.yml]
         .map { |p| File.read(p, encoding: "UTF-8") }.join("\n")
  doc = File.read("docs/deployment.md", encoding: "UTF-8")
  key = "secret" + "s."
  names = wf.scan(Regexp.new(key + "([A-Z0-9_]+)")).flatten +
          wf.scan(/vars\.([A-Z0-9_]+)/).flatten
  missing = names.uniq.reject { |n| doc.include?(n) }
  abort "FAIL S4 docs omit workflow inputs: #{missing.join(", ")}" unless missing.empty?
' || fail=1

[ "$fail" -eq 0 ] && echo "deploy pipeline checks OK"
exit "$fail"
