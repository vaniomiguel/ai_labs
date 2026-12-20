FROM node:24-alpine AS ui
WORKDIR /ui
COPY frontend/package*.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ .
RUN npm run build

FROM maven:3.9.11-eclipse-temurin-25 AS backend
WORKDIR /backend
COPY backend/pom.xml .
COPY backend/src/main src/main
COPY --from=ui /ui/dist/contias/browser/ src/main/resources/static/
RUN mvn -B -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre
COPY --from=backend /backend/target/contias-*.jar /app.jar
USER 10001
ENTRYPOINT ["java", "-jar", "/app.jar"]
