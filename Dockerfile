# Stage 1: Build the React + Vite frontend
FROM node:22-alpine AS frontend-builder
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY index.html tsconfig.json tsconfig.app.json tsconfig.node.json vite.config.ts ./
COPY public ./public
COPY src ./src
RUN npm run build

# Stage 2: Package frontend assets into Spring Boot JAR
FROM maven:3.9.9-eclipse-temurin-21-alpine AS backend-builder
WORKDIR /app/backend

COPY backend/pom.xml ./
RUN mvn -B dependency:go-offline

COPY backend/src ./src
COPY --from=frontend-builder /app/dist ./src/main/resources/static
RUN mvn -B package -DskipTests

# Stage 3: Minimal runtime image
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

RUN addgroup -S bizpilot && adduser -S bizpilot -G bizpilot
COPY --from=backend-builder /app/backend/target/bizpilot-api-0.1.0.jar /app/app.jar
USER bizpilot

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
