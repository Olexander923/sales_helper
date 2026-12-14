# syntax=docker/dockerfile:1
# Build from repo root: docker compose build (context = .)

FROM node:20-alpine AS admin-build
WORKDIR /admin
COPY admin/package.json admin/package-lock.json* ./
RUN npm install
COPY admin/ ./
ENV ADMIN_BASE=/admin/
RUN npm run build

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY backend/pom.xml .
COPY backend/src ./src
COPY --from=admin-build /admin/dist ./src/main/resources/static/admin
RUN --mount=type=cache,target=/root/.m2 mvn -q -B package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app

# MP3 → PCM for offline Vosk on uploaded call recordings.
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*

# Host-downloaded model (alphacephei.com is often blocked from RU VMs; use GitHub mirror).
COPY models/vosk-model-small-ru-0.22 /models/vosk-model-small-ru-0.22

COPY --from=build /app/target/sales_helper-*.jar app.jar
ENV VOSK_MODEL_PATH=/models/vosk-model-small-ru-0.22
EXPOSE 8100
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
