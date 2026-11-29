# ===================================================
# FlashTrade Config Server — Dockerfile
# マルチステージビルドで最小イメージを作成
# ===================================================

# --- ビルドステージ ---
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS builder
WORKDIR /build
COPY pom.xml .
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn -B dependency:go-offline --no-transfer-progress
COPY src ./src
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn -B package -DskipTests --no-transfer-progress

# --- 実行ステージ ---
FROM eclipse-temurin:21-jre@sha256:d77e090ae1f6970c047b443c6f0a6c1358b0426d44432bb5a7753408cd43de0d
WORKDIR /app

# セキュリティ: 非 root ユーザーで実行
RUN groupadd -r appgroup && useradd -r -g appgroup appuser
COPY --from=builder /build/target/flashtrade-config-server-*.jar app.jar
RUN chown appuser:appgroup app.jar
USER appuser

EXPOSE 8888
ENTRYPOINT ["java", "-jar", "app.jar"]
