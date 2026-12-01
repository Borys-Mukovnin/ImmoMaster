# ImmoMaster application image (NF-11: Eclipse Temurin JRE 21).
# Built by `docker compose up -d --build`. Tests are not run here: CI and `./mvnw verify` do that.

# --- Build stage -----------------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Resolve dependencies first so they are cached as long as pom.xml does not change.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -q package -DskipTests \
    && java -Djarmode=tools -jar target/immomaster-*.jar extract --layers --launcher --destination extracted

# --- Runtime stage ---------------------------------------------------------------------------------
FROM eclipse-temurin:21-jre
WORKDIR /app

# Non-root user; owns the PDF volume mount point so a fresh named volume is writable.
RUN groupadd --system immomaster \
    && useradd --system --gid immomaster --home-dir /app --shell /usr/sbin/nologin immomaster \
    && mkdir -p /app/pdf-storage \
    && chown -R immomaster:immomaster /app

# Layers from least to most frequently changing, for small rebuilds.
COPY --from=build --chown=immomaster:immomaster /workspace/extracted/dependencies/ ./
COPY --from=build --chown=immomaster:immomaster /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=immomaster:immomaster /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=immomaster:immomaster /workspace/extracted/application/ ./

USER immomaster
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Duser.timezone=Europe/Berlin"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
