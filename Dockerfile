# Stage 1: Build the React + Vite frontend
FROM node:22-alpine AS frontend-builder
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json tsconfig.app.json tsconfig.node.json vite.config.ts ./
COPY public ./public
COPY src ./src
RUN npm run build

# Stage 2: Package frontend assets into Spring Boot JAR and extract layers
FROM maven:3.9.9-eclipse-temurin-21-alpine AS backend-builder
WORKDIR /app/backend

COPY backend/pom.xml ./
RUN mvn -B dependency:resolve dependency:resolve-plugins

COPY backend/src ./src
COPY --from=frontend-builder /app/dist ./src/main/resources/static
RUN mvn -B package -DskipTests && \
    java -Djarmode=tools -jar /app/backend/target/bizpilot-api-0.1.0.jar extract --destination /app/extracted --application-filename app.jar

# Stage 3: Minimal runtime image with AppCDS and container-tuned JVM flags (512 MB RAM target)
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN apk upgrade --no-cache && \
    addgroup -S bizpilot && adduser -S bizpilot -G bizpilot
COPY --from=backend-builder --chown=bizpilot:bizpilot /app/extracted /app/service
USER bizpilot

# Generate Spring Boot AppCDS archive without requiring a live Postgres instance at build time
RUN java -XX:ArchiveClassesAtExit=/app/service/application.jsa \
    -Dspring.context.exit=onRefresh \
    -DDB_URL=jdbc:postgresql://localhost:5432/unused \
    -DDB_USERNAME=unused \
    -DDB_PASSWORD=unused \
    -Dspring.flyway.enabled=false \
    -Dspring.jpa.hibernate.ddl-auto=none \
    -Dspring.jpa.properties.hibernate.boot.allow_jdbc_metadata_access=false \
    -Dspring.datasource.hikari.initialization-fail-timeout=-1 \
    -jar /app/service/app.jar && \
    ls -lh /app/service/application.jsa

EXPOSE 8080
ENTRYPOINT ["java", "-XX:SharedArchiveFile=/app/service/application.jsa", "-XX:+UseSerialGC", "-XX:InitialRAMPercentage=20.0", "-XX:MaxRAMPercentage=45.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/service/app.jar"]
