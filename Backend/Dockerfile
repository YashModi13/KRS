# Build Stage
FROM maven:3.9.6-eclipse-temurin-21 AS build
WORKDIR /app

# Use Google's Maven Central mirror to avoid HTTP 429 rate limits on shared CI/Render IPs
# (mirrors only 'central'; spring-milestones remains untouched)
RUN mkdir -p /root/.m2 && printf '%s\n' \
  '<settings>' \
  '  <mirrors>' \
  '    <mirror>' \
  '      <id>google-maven-central</id>' \
  '      <name>GCS Maven Central mirror</name>' \
  '      <url>https://maven-central.storage-download.googleapis.com/maven2/</url>' \
  '      <mirrorOf>central</mirrorOf>' \
  '    </mirror>' \
  '  </mirrors>' \
  '</settings>' > /root/.m2/settings.xml

# Copy pom.xml first so dependencies stay cached across source-only changes
COPY Backend/pom.xml ./pom.xml
RUN mvn -B -ntp dependency:go-offline || true

# Copy source and build production JAR skipping tests
COPY Backend/src ./src
RUN mvn -B -ntp package -DskipTests

# Runtime Stage
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

# Create a dedicated system user and group for safety
RUN addgroup -S spring && adduser -S spring -G spring

# Copy jar with spring ownership
COPY --from=build --chown=spring:spring /app/target/*.jar app.jar

# Switch to non-root user
USER spring:spring

EXPOSE 8081
ENV PORT=8081

ENTRYPOINT ["java", "-jar", "app.jar"]
