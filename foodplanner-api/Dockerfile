# --- 1. Build-Stage ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /workspace

# Quellcode kopieren und bauen. Die Abhängigkeiten cacht der Mount auf /root/.m2, eine eigene Schicht nur für die
# pom.xml bringt deshalb nichts. Tests laufen in der CI, nicht im Image (sie brauchen Docker).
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
