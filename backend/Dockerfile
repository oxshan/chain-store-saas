# 构建上下文：backend/
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY . .
RUN mvn -B -q -pl app -am package -DskipTests

FROM eclipse-temurin:25-jre
# 需要家目录：RocketMQ 客户端默认把日志写到 ~/logs/rocketmq
RUN useradd --system --uid 10001 --create-home --home-dir /home/app app
USER app
WORKDIR /home/app
COPY --from=build /src/app/target/chain-store-app.jar /app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app.jar"]
