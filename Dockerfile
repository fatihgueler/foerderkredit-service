# Mehrstufiger Build: Stufe 1 baut das JAR, Stufe 2 enthält nur Laufzeit (JRE) und das JAR.
# So landen weder Maven, Quellcode noch Build-Werkzeuge im ausgelieferten Image.

# ---- Stufe 1: Bauen ----
FROM maven:3.9.11-eclipse-temurin-21 AS bauen
WORKDIR /bauen
# Erst nur die pom.xml kopieren: Solange sie sich nicht ändert, bleibt die
# Abhängigkeits-Schicht im Docker-Cache und der Build wird deutlich schneller.
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
# Tests laufen in der CI (./mvnw verify), nicht beim Image-Bau (dort gibt es kein Docker für Testcontainers).
RUN mvn -B -ntp -DskipTests package \
    && java -Djarmode=tools -jar target/foerderkredit-service-*.jar extract --layers --destination /bauen/entpackt

# ---- Stufe 2: Laufzeit ----
FROM eclipse-temurin:21-jre
# Sicherheits-Updates des Betriebssystems einspielen: Das Basis-Image hinkt den Ubuntu-Updates
# hinterher (Trivy fand u. a. glibc und shadow). Außerdem das mitgelieferte Go-Programm "pebble"
# entfernen: Es gehört zu keinem Paket, wird von dieser Anwendung nicht gebraucht und hatte
# Schwachstellen in der Go-Standardbibliothek.
RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
# Eigener Benutzer ohne Login-Shell und ohne Root-Rechte.
RUN groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
# Schichten von selten nach oft geändert: Abhängigkeiten ändern sich seltener als der eigene Code.
COPY --from=bauen --chown=app:app /bauen/entpackt/dependencies/ ./
COPY --from=bauen --chown=app:app /bauen/entpackt/spring-boot-loader/ ./
COPY --from=bauen --chown=app:app /bauen/entpackt/snapshot-dependencies/ ./
COPY --from=bauen --chown=app:app /bauen/entpackt/application/ ./
USER 10001:10001
EXPOSE 8080
# Container-freundliche Speichergrenzen; Zugangsdaten kommen nur über Umgebungsvariablen (DB_URL, ...).
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "foerderkredit-service-0.0.1-SNAPSHOT.jar"]
