# 后端镜像:多阶段构建(maven 构建 → JRE 运行)
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/rag-service-0.1.0-SNAPSHOT.jar app.jar
EXPOSE 8080
# DASHSCOPE_API_KEY / APP_ES_URIS / DOCS_DIR 均经环境变量注入(见 docker-compose.yml)
ENTRYPOINT ["java", "-jar", "app.jar"]
