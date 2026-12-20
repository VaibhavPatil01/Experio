# syntax=docker/dockerfile:1
#
# One Dockerfile for all four services: they are built and run the same way, only the Maven module
# and the port differ (same idea as the reusable CI workflow). Build context = server-java/:
#
#   docker build --build-arg SERVICE=core-service --build-arg PORT=8081 -t experio/core-service .
#
# Multi-arch (the Oracle free tier runs ARM; this laptop is x86):
#   docker buildx build --platform linux/amd64,linux/arm64 --build-arg SERVICE=... --build-arg PORT=... .
#
# Where the jar comes from (JAR_SOURCE):
#   source   (default) compiled here from the source code: local builds and docker compose
#   prebuilt the jar already in services/<SERVICE>/target/: CI, where the "Build and test" job built
#            and tested it. Build once, ship that same artifact: the image holds exactly the tested
#            jar, and the image build needs no Maven and no downloads.

ARG JAVA_VERSION=21
ARG JAR_SOURCE=source

# ---------------------------------------------------------------- stage 1a: compile the jar
# Full JDK + Maven: needed to compile, thrown away afterwards (none of it reaches the final image).
# --platform=$BUILDPLATFORM: a jar is the same on every CPU, so it is always built natively, once;
# only the small runtime stage below is made per target platform (no Maven under ARM emulation).
FROM --platform=$BUILDPLATFORM eclipse-temurin:${JAVA_VERSION}-jdk-noble AS jar-source
ARG SERVICE
RUN test -n "$SERVICE" || (echo "Build arg SERVICE is required, e.g. --build-arg SERVICE=core-service" >&2 && exit 1)
WORKDIR /workspace

COPY . .

# The cache mount keeps ~/.m2 (downloaded dependencies and Maven itself) between builds, outside the
# image: the first build downloads everything, later ones only compile. Tests are not run here: CI
# runs them (with Testcontainers, which needs Docker, which a build container does not have).
# sharing=locked: compose builds the four images in parallel, and two Maven runs writing the same
# repository at once can corrupt it, so they take turns.
RUN --mount=type=cache,target=/root/.m2,sharing=locked \
    sh ./mvnw -B -ntp -pl services/${SERVICE} -am package -Dmaven.test.skip=true \
 && cp services/${SERVICE}/target/${SERVICE}-*.jar application.jar

# ---------------------------------------------------------------- stage 1b: take a prebuilt jar
FROM --platform=$BUILDPLATFORM eclipse-temurin:${JAVA_VERSION}-jdk-noble AS jar-prebuilt
ARG SERVICE
WORKDIR /workspace
COPY services/${SERVICE}/target/${SERVICE}-*.jar application.jar

# ---------------------------------------------------------------- stage 1c: split the jar
# Only the stage JAR_SOURCE names is built; BuildKit skips the other one entirely.
FROM jar-${JAR_SOURCE} AS build

# Split the fat jar into layers, from "changes rarely" to "changes on every commit". Docker caches
# each COPY below as its own layer, so a code change rebuilds and pushes only the small last one.
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

# ---------------------------------------------------------------- stage 2: the image that runs
# JRE only: no compiler, no Maven, no source code. Ubuntu (glibc) rather than Alpine (musl): the
# native parts of Netty and gRPC are built for glibc, and the size difference is small.
FROM eclipse-temurin:${JAVA_VERSION}-jre-noble
ARG SERVICE
ARG PORT
RUN test -n "$PORT" || (echo "Build arg PORT is required, e.g. --build-arg PORT=8081" >&2 && exit 1)

LABEL org.opencontainers.image.title="experio-${SERVICE}" \
      org.opencontainers.image.description="Experio ${SERVICE}"

# Never run as root: if the app is ever exploited, the attacker gets an unprivileged user without a
# shell or home. A fixed numeric id, so Kubernetes' runAsNonRoot can verify it.
RUN groupadd --system --gid 10001 app \
 && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app

WORKDIR /app
COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

USER 10001:10001

# Every service reads SERVER_PORT. The JVM options:
#  - MaxRAMPercentage: heap = a share of the CONTAINER's memory limit, not of the host's RAM; the
#    rest is left for metaspace, thread stacks and native memory (or the container is OOM-killed)
#  - ExitOnOutOfMemoryError: a JVM out of heap is broken; exit, so the restart policy starts a fresh one
# JAVA_TOOL_OPTIONS is read by the JVM itself, so compose or Kubernetes can override it without a rebuild.
# MANAGEMENT_SERVER_PORT moves all of /actuator (health, metrics) off the application port: the app
# port can be exposed to the world (the gateway's is), the management port is only for the platform.
ENV SERVER_PORT=${PORT} \
    MANAGEMENT_SERVER_PORT=9000 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
EXPOSE ${PORT} 9000

# For Docker and Compose (Kubernetes ignores this and uses its own probes). Readiness, not liveness:
# compose starts a dependant only once this service can serve (e.g. its database is reachable).
# --start-interval checks often while the app starts, so dependants can start as soon as it is up.
HEALTHCHECK --interval=15s --timeout=3s --retries=3 --start-period=90s --start-interval=3s \
    CMD curl -fsS "http://localhost:${MANAGEMENT_SERVER_PORT}/actuator/health/readiness" > /dev/null || exit 1

# Exec form: java is PID 1 and receives SIGTERM directly, so Spring shuts down gracefully
# (finishes requests, commits Kafka offsets) instead of being killed after the grace period.
ENTRYPOINT ["java", "-jar", "application.jar"]
