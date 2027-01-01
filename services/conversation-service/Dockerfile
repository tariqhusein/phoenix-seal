FROM maven:3.9.8-eclipse-temurin-21 AS builder
WORKDIR /app
COPY pom.xml .
COPY checkstyle.xml checkstyle.xml
COPY checkstyle-suppressions.xml checkstyle-suppressions.xml
COPY libs/common/pom.xml libs/common/pom.xml
COPY libs/contracts/pom.xml libs/contracts/pom.xml
COPY services/user-service/pom.xml services/user-service/pom.xml
COPY services/key-service/pom.xml services/key-service/pom.xml
COPY services/presence-service/pom.xml services/presence-service/pom.xml
COPY services/conversation-service/pom.xml services/conversation-service/pom.xml
COPY services/message-service/pom.xml services/message-service/pom.xml
COPY services/media-service/pom.xml services/media-service/pom.xml
COPY services/retention-worker/pom.xml services/retention-worker/pom.xml
COPY services/gateway/pom.xml services/gateway/pom.xml
COPY services/notification-service/pom.xml services/notification-service/pom.xml
# Optional: build with a Maven Central mirror, e.g. when Central throttles the
# build machine (429s). Compose passes this from the MAVEN_CENTRAL_MIRROR env var.
#   --build-arg MAVEN_CENTRAL_MIRROR=https://maven-central.storage-download.googleapis.com/maven2
ARG MAVEN_CENTRAL_MIRROR=""
RUN if [ -n "$MAVEN_CENTRAL_MIRROR" ]; then \
      mkdir -p /root/.m2 && \
      printf '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0">\n  <mirrors>\n    <mirror>\n      <id>central-mirror</id>\n      <mirrorOf>central</mirrorOf>\n      <url>%s</url>\n    </mirror>\n  </mirrors>\n</settings>\n' "$MAVEN_CENTRAL_MIRROR" > /root/.m2/settings.xml; \
    fi
RUN mvn -B -ntp -DskipTests -pl services/conversation-service -am dependency:go-offline
COPY libs/common/src libs/common/src
COPY libs/contracts/src libs/contracts/src
COPY services/conversation-service/src services/conversation-service/src
RUN mvn -B -ntp -DskipTests -pl services/conversation-service -am package
FROM eclipse-temurin:21-jre-alpine
# glibc shim so snappy-java's bundled glibc .so can load on musl (Kafka snappy records)
RUN apk add --no-cache gcompat
RUN mkdir -p /otel \
    && wget -q -O /otel/opentelemetry-javaagent.jar \
       "https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/download/v2.34.0/opentelemetry-javaagent.jar" \
    && echo "da44154cea128257779c8a782b9651fd7c0c6aa177cd3810f9a867ac8509555d  /otel/opentelemetry-javaagent.jar" | sha256sum -c -
WORKDIR /app
COPY --from=builder /app/services/conversation-service/target/*.jar app.jar
RUN addgroup -g 10001 -S app && adduser -u 10001 -S app -G app
USER 10001:10001
EXPOSE 8085
ENTRYPOINT ["java", "-javaagent:/otel/opentelemetry-javaagent.jar", "-jar", "app.jar"]
