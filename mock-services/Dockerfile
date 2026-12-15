# 各模拟服务共用：docker build --build-arg SERVICE=wechatpay -f mock-services/Dockerfile mock-services
FROM maven:3.9-eclipse-temurin-25 AS build
ARG SERVICE
WORKDIR /src
COPY pom.xml .
COPY wechatpay/pom.xml wechatpay/pom.xml
COPY sms/pom.xml sms/pom.xml
COPY logistics/pom.xml logistics/pom.xml
COPY map/pom.xml map/pom.xml
RUN mvn -B -q -pl ${SERVICE} -am dependency:go-offline
COPY . .
RUN mvn -B -q -pl ${SERVICE} -am package -DskipTests && cp ${SERVICE}/target/mock-${SERVICE}.jar /app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 app
USER app
COPY --from=build /app.jar /app.jar
ENTRYPOINT ["java", "-jar", "/app.jar"]
