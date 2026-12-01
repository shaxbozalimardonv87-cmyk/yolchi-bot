FROM node:25-bookworm-slim AS frontend
WORKDIR /build
COPY frontend/package*.json ./
RUN npm ci --ignore-scripts
COPY frontend/ ./
RUN npm run build
FROM maven:3.9.9-eclipse-temurin-21 AS backend
ARG TDLIGHT_NATIVE=linux_arm64_gnu_ssl3
WORKDIR /build
COPY pom.xml ./
COPY src/main ./src/main
COPY src/tdlight ./src/tdlight
COPY --from=frontend /build/dist ./src/main/resources/static
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -Ptdlight -Dtdlight.native=${TDLIGHT_NATIVE} -Dmaven.test.skip=true package
FROM eclipse-temurin:21-jre-jammy
RUN groupadd --gid 10001 yolchi && useradd --uid 10001 --gid 10001 --create-home yolchi && mkdir -p /data/keys /data/session && chown -R yolchi:yolchi /data
WORKDIR /app
COPY --from=backend /build/target/yolchi-poc-0.1.0-SNAPSHOT.jar /app/yolchi.jar
USER 10001:10001
EXPOSE 8080 9090
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65","-jar","/app/yolchi.jar"]
