# Build stage
FROM maven:3.9.8-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
COPY libs/common/pom.xml libs/common/pom.xml
COPY libs/contracts/pom.xml libs/contracts/pom.xml
COPY services/user-service/pom.xml services/user-service/pom.xml
RUN mvn -B -ntp -DskipTests dependency:go-offline

COPY libs/common/src libs/common/src
COPY libs/contracts/src libs/contracts/src
COPY services/user-service/src services/user-service/src
RUN mvn -B -ntp -DskipTests -pl services/user-service -am package

# Runtime stage
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=builder /app/services/user-service/target/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
