ARG MAVEN_IMAGE=maven:3.9-eclipse-temurin-21
ARG JRE_IMAGE=eclipse-temurin:21-jre

FROM ${MAVEN_IMAGE} AS build
WORKDIR /src
COPY . .
ARG MAVEN_FLAGS
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp $MAVEN_FLAGS -DskipTests \
    -pl gateway-service,reservation-service,audit-service,notification-service -am package

FROM ${JRE_IMAGE} AS runtime
WORKDIR /app
RUN if ! command -v curl; then apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*; fi

FROM runtime
ARG SERVICE
COPY --from=build --chown=65532:65532 /src/${SERVICE}/target/${SERVICE}-0.0.1-SNAPSHOT.jar /app/app.jar
USER 65532:65532
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
