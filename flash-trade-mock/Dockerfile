FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS builder
WORKDIR /build
COPY pom.xml .
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn -B dependency:go-offline --no-transfer-progress
COPY src ./src
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn -B package -DskipTests --no-transfer-progress

FROM eclipse-temurin:21-jre@sha256:d77e090ae1f6970c047b443c6f0a6c1358b0426d44432bb5a7753408cd43de0d
WORKDIR /app
COPY --from=builder --chown=10001:10001 /build/target/flash-trade-mock-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
