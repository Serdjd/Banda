# syntax=docker/dockerfile:1

# --- build stage -------------------------------------------------------------
FROM eclipse-temurin:26-jdk AS build

WORKDIR /workspace

# The Gradle wrapper and the build scripts come first so that dependency
# resolution stays cached when only the sources change.
COPY gradlew ./
COPY gradle ./gradle
COPY build.gradle.kts settings.gradle.kts ./
RUN chmod +x gradlew

# Gradle is normally downloaded by the wrapper. On slow or offline networks that
# download stalls, so a local copy of the exact pinned distribution may be
# dropped in gradle/dist/ (git-ignored, same version as gradle-wrapper.properties);
# when it is absent the wrapper behaves as usual.
RUN set -eu; \
    if [ -f gradle/dist/gradle-9.4.0-bin.zip ]; then \
        mkdir -p /opt/gradle; \
        (cd /opt/gradle && jar --extract --file /workspace/gradle/dist/gradle-9.4.0-bin.zip); \
        chmod +x /opt/gradle/gradle-9.4.0/bin/gradle; \
        printf '#!/bin/sh\nexec /opt/gradle/gradle-9.4.0/bin/gradle "$@"\n' > /usr/local/bin/gradle-run; \
    else \
        printf '#!/bin/sh\nexec /workspace/gradlew "$@"\n' > /usr/local/bin/gradle-run; \
    fi; \
    chmod +x /usr/local/bin/gradle-run

# Warm the dependency cache before the sources are copied in.
RUN gradle-run --no-daemon --quiet dependencies > /dev/null

COPY src ./src

# The plain jar is skipped on purpose: only the executable (boot) jar is shipped.
RUN gradle-run --no-daemon bootJar -x test \
    && find build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/app.jar \;

# --- runtime stage -----------------------------------------------------------
FROM eclipse-temurin:26-jre AS runtime

# curl backs the compose healthcheck, which reads /v3/api-docs as a readiness probe.
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

RUN groupadd --system app \
    && useradd --system --gid app --home-dir /app --create-home app

WORKDIR /app

COPY --from=build /workspace/app.jar /app/app.jar
RUN mkdir -p /app/data/images && chown -R app:app /app

USER app

# Where the mounted volume for member photos is expected; see application.yml.
ENV APP_STORAGE_IMAGES_ROOT=/app/data/images

EXPOSE 8080

# Extra JVM flags go in JAVA_TOOL_OPTIONS, which the JVM reads on its own.
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
