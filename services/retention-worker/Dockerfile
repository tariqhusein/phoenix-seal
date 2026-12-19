FROM maven:3.9.8-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
COPY libs/common/pom.xml libs/common/pom.xml
COPY libs/contracts/pom.xml libs/contracts/pom.xml
COPY services/retention-worker/pom.xml services/retention-worker/pom.xml
RUN mvn -B -ntp -DskipTests dependency:go-offline
COPY libs/common/src libs/common/src
COPY libs/contracts/src libs/contracts/src
COPY services/retention-worker/src services/retention-worker/src
RUN mvn -B -ntp -DskipTests -pl services/retention-worker -am package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/services/retention-worker/target/*.jar app.jar
EXPOSE 8087
ENTRYPOINT ["java", "-jar", "app.jar"]
