# ---------- Etapa 1: compilación ----------
FROM docker.io/library/eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Capa de caché: wrapper de Gradle y descriptores del build
COPY gradlew settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
RUN chmod +x gradlew && ./gradlew --no-daemon --version

# Código fuente y empaquetado (las pruebas requieren PostgreSQL, por eso no se ejecutan aquí)
COPY src src
RUN ./gradlew --no-daemon bootJar -x test \
 && find build/libs -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/app.jar \;

# ---------- Etapa 2: ejecución ----------
FROM docker.io/library/eclipse-temurin:21-jdk
WORKDIR /app

RUN useradd --system --uid 10001 --no-create-home hostops
COPY --from=build /workspace/app.jar /app/app.jar
USER hostops

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75" \
    HOSTOPS_ZONA_HORARIA="America/Lima"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]

