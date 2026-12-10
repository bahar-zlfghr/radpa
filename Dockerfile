FROM maven:3.9.12-eclipse-temurin-21 AS build
WORKDIR /workspace
ARG BUILD_REVISION=dev
COPY . .
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests -Dbuild.revision=${BUILD_REVISION} package

FROM eclipse-temurin:21-jre@sha256:deee19a121792ea973a52def16ed7c845f981a594df0d6a2720023b0d1ea256b
RUN groupadd --system --gid 10001 radpa \
    && useradd --system --uid 10001 --gid 10001 --home-dir /app --no-create-home radpa \
    && mkdir -p /app/data \
    && chown -R 10001:10001 /app
WORKDIR /app
COPY --from=build --chown=10001:10001 /workspace/target/radpa-0.1.0-SNAPSHOT.jar /app/radpa.jar
USER 10001:10001
EXPOSE 8781
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/radpa.jar"]
