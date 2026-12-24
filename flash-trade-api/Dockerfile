# =============================================================
# FlashTradeAPI — マルチステージ Dockerfile
# ステージ1: Maven ビルド
# ステージ2: Java 21 JRE ランタイム（非 root ユーザー）
# =============================================================

# ---- ステージ 1: ビルド ----
FROM maven:3.10.2-eclipse-temurin-27@sha256:f290c21ed5f807f94c4d9cb4bfd7d73fa2be3b3905ee508130352935eea0e23f AS builder
WORKDIR /build

# 依存関係キャッシュのために pom.xml を先にコピー
COPY pom.xml .
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn dependency:go-offline -q

# ソースコピー & ビルド（テストはスキップ）
COPY src ./src
# Run Maven in non-quiet, batch mode and show errors to make build failures visible in Docker logs
RUN --mount=type=cache,id=flashtrade-maven,target=/root/.m2,sharing=locked mvn -e -B package -DskipTests

# ---- ステージ 2: ランタイム ----
FROM eclipse-temurin:21-jre@sha256:d77e090ae1f6970c047b443c6f0a6c1358b0426d44432bb5a7753408cd43de0d

# セキュリティ: 非 root ユーザーでアプリを実行
RUN groupadd -r appgroup && useradd -r -g appgroup appuser

WORKDIR /app

COPY docker-entrypoint.sh /usr/local/bin/docker-entrypoint.sh
RUN chmod 0555 /usr/local/bin/docker-entrypoint.sh

# ビルド成果物をコピー
COPY --from=builder /build/target/FlashTradeAPI-*.jar app.jar

# 所有者変更
RUN chown appuser:appgroup app.jar

USER appuser

# HTTP 8080 / WebSocket 共通
EXPOSE 8080

# JVM 最適化オプション（コンテナフレンドリー）
ENTRYPOINT ["/usr/local/bin/docker-entrypoint.sh"]
CMD ["java", \
  "-XX:+UseContainerSupport", \
  "-XX:MaxRAMPercentage=75.0", \
  "-Djava.security.egd=file:/dev/./urandom", \
  "-jar", "app.jar"]
