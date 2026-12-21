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

FROM eclipse-temurin:25-jre AS ocr
RUN apt-get update && apt-get install -y --no-install-recommends \
    tesseract-ocr tesseract-ocr-por tesseract-ocr-eng fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*
ENV OMP_THREAD_LIMIT=1
USER 10001

FROM ocr
COPY --from=backend /backend/target/contias-*.jar /app.jar
ENTRYPOINT ["java", "-jar", "/app.jar"]
