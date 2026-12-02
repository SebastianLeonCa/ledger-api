# syntax=docker/dockerfile:1

# ---- Build: compila con Maven y el JDK completo ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY mvnw .
COPY .mvn .mvn
COPY pom.xml .
# Descarga dependencias en una capa propia para aprovechar la cache de Docker
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q package -DskipTests -Dspotless.check.skip=true \
    && java -Djarmode=tools -jar target/ledger-api-*.jar extract --layers --launcher --destination target/extracted

# ---- Runtime: solo el JRE, usuario sin privilegios ----
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/target/extracted/dependencies/ ./
COPY --from=build /workspace/target/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/target/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/target/extracted/application/ ./
COPY --chmod=755 scripts/docker-entrypoint.sh ./docker-entrypoint.sh
USER app
# 8080: API público. 9091: actuator (métricas), solo dentro de la red interna.
EXPOSE 8080 9091
ENV SPRING_PROFILES_ACTIVE=prod
# Sin argumentos: el API. Con "migrate": las migraciones de Flyway y termina.
ENTRYPOINT ["./docker-entrypoint.sh"]
