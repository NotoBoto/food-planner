# --- 1. Build-Stage ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Maven Wrapper und alle pom.xml Dateien kopieren
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY foodplanner-api/pom.xml foodplanner-api/
COPY foodplanner-infrastructure/pom.xml foodplanner-infrastructure/
COPY foodplanner-application/pom.xml foodplanner-application/
COPY foodplanner-domain/pom.xml foodplanner-domain/
COPY foodplanner-ingestion/pom.xml foodplanner-ingestion/
COPY architecture-tests/pom.xml architecture-tests/

# Restlichen Quellcode kopieren und bauen (mit Cache-Mount für /root/.m2)
COPY . .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -pl foodplanner-api -am package -DskipTests

# --- 2. Runtime-Stage ---
FROM eclipse-temurin:25-jre
WORKDIR /app

# Nur das gebaute *-exec.jar und den Seed-Ordner ins schlanke Laufzeit-Image kopieren
COPY --from=build /workspace/foodplanner-api/target/foodplanner-api-*-exec.jar app.jar
COPY data/seed/ /app/seed/

ENV SEED_PATH=/app/seed/products.json
EXPOSE 5199

ENTRYPOINT ["java", "-jar", "app.jar"]
