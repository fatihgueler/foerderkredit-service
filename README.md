# Förderkredit-Service

[![CI](https://github.com/fatihgueler/foerderkredit-service/actions/workflows/ci.yml/badge.svg)](https://github.com/fatihgueler/foerderkredit-service/actions/workflows/ci.yml)

Ein REST-Backend in Java 21 und Spring Boot, das Anträge auf Förderkredite annimmt und speichert.
Es prüft jeden Antrag gegen einen Satz von Förderregeln, berechnet einen monatlichen Tilgungsplan
für ein Annuitätendarlehen und führt den Antrag durch einen Bearbeitungs-Workflow.
Jeder Statuswechsel wird revisionssicher in einem Audit-Log festgehalten.

> **Hinweis: Alle Förderregeln in diesem Projekt sind FIKTIV.** Sie dienen nur zur Demonstration
> und entsprechen keinem echten Förderprogramm einer Förderbank oder Behörde.

Portfolio-Projekt von Fatih Güler (Umschulung Fachinformatiker Anwendungsentwicklung).

---

## Inhalt

- [Architektur](#architektur)
- [Technik](#technik)
- [Starten](#starten)
- [API und Beispiel-Requests](#api-und-beispiel-requests)
- [Frontend](#frontend)
- [Betrieb: Logs, Metriken, Lasttest](#betrieb-logs-metriken-lasttest)
- [Demo im Netz (Railway)](#demo-im-netz-railway)
- [Teststrategie](#teststrategie)
- [Fachliche Entscheidungen](#fachliche-entscheidungen)
- [Die fiktiven Förderregeln](#die-fiktiven-förderregeln)
- [Container, CI und Sicherheitsscans](#container-ci-und-sicherheitsscans)
- [Entwicklung mit KI](#entwicklung-mit-ki)
- [Bekannte Grenzen](#bekannte-grenzen)

---

## Architektur

Der Code ist nach **Fachlichkeit** gegliedert, nicht nach technischer Schicht. Jedes Paket enthält
seinen eigenen Controller, Service, DTOs und gegebenenfalls Entity und Repository.

```mermaid
flowchart TD
    subgraph de.gueler.foerderkredit
        workflow["<b>workflow</b><br/>Statuswechsel<br/>POST /{id}/statuswechsel"]
        regeln["<b>regeln</b><br/>Regel-Engine (Strategy)<br/>POST /{id}/pruefung"]
        tilgung["<b>tilgung</b><br/>Tilgungsplan-Rechner<br/>GET /{id}/tilgungsplan"]
        audit["<b>audit</b><br/>Audit-Log<br/>GET /{id}/historie"]
        antrag["<b>antrag</b><br/>Antrag, Status-Automat<br/>POST, GET /api/antraege"]
        programm["<b>programm</b><br/>Förderprogramme<br/>GET /api/foerderprogramme"]
        common["<b>common</b><br/>GlobalExceptionHandler<br/>(ProblemDetail)"]
    end

    workflow --> regeln
    workflow --> audit
    workflow --> antrag
    regeln --> antrag
    tilgung --> antrag
    audit --> antrag
    antrag --> programm
    common -.-> antrag
    common -.-> programm
    common -.-> tilgung
    common -.-> workflow

    antrag --> db[(PostgreSQL 16<br/>Flyway V1–V8)]
    audit --> db
```

Fast alle Abhängigkeiten zeigen in eine Richtung, zum Paket `antrag` (`antrag` selbst kennt nur `programm`).
Dass `audit` beim Anlegen den ersten Eintrag schreibt, läuft über ein Ereignis (`AntragAngelegtEvent`),
damit es keinen Zyklus zwischen `antrag` und `audit` gibt. Es gibt keine Zyklen.
`common` kennt nur die Exceptions der anderen Pakete, um sie in HTTP-Antworten zu übersetzen.

| Paket      | Aufgabe |
|------------|---------|
| `antrag`   | Antrag anlegen, lesen, auflisten. Enthält die Entity `Antrag` und das Enum `AntragStatus` mit den erlaubten Übergängen. |
| `regeln`   | Interface `Foerderregel` und fünf fiktive Regeln. `FoerderpruefungService` wendet alle an. |
| `tilgung`  | `TilgungsplanRechner` (reines Java, ohne Spring) und Endpoint. |
| `workflow` | Statuswechsel mit Prüfung gegen den Zustandsautomaten und die Förderregeln. |
| `programm` | Die drei (fiktiven) Förderprogramme mit Zinssatz, Höchstbetrag und Laufzeiten, nur lesbar. |
| `audit`    | Audit-Log als HMAC-Kette je Antrag, Historie-Endpoint und Kettenprüfung (nur `REVISOR`). |
| `common`   | Zentrale Fehlerbehandlung: alle Fehler als RFC-9457-`ProblemDetail` mit deutscher Meldung. |

---

## Technik

Java 21 · Spring Boot 4.2 (Web MVC, Data JPA, Validation) · Spring Security (OAuth2 Resource Server) ·
Keycloak 26 (Demo-Identity-Provider) · PostgreSQL 16 · Flyway ·
springdoc-openapi 3 (Swagger-UI) · Spring Modulith (Modulgrenzen-Test) · JUnit 5 · AssertJ · Mockito ·
Testcontainers 2 · Docker Compose · GitHub Actions · CycloneDX (SBOM).

**Warum Spring Boot 4?** Spring Boot 3.5 hat seit dem 30.06.2026 keinen Open-Source-Support mehr
(letzte Version 3.5.16). Das Projekt wurde deshalb auf die aktuelle stabile 4er-Version gehoben.
Änderungen dabei: modulare Starter (`webmvc`, `flyway`), Jackson 3 (Paket `tools.jackson`),
Testcontainers 2 und verschobene Test-Annotationen (`@WebMvcTest` u. a.). Die Tests selbst
blieben inhaltlich unverändert, nur Imports wurden angepasst.

### Bewusst nicht verwendet

- **Lombok**: Records und IDE-Generierung genügen, der Code bleibt ohne Plugin lesbar.
- **Eigene Benutzerverwaltung / eigene Passwörter**: Anmeldung macht Keycloak, das Backend prüft nur
  Tokens. Es gibt keine Sessions und keine Cookies (daher ist CSRF-Schutz bewusst abgeschaltet).
- **Frontend-Frameworks mit Router, Zustandsverwaltung oder OIDC-Bibliothek**: Die Oberfläche nutzt nur React, Tailwind und shadcn/ui-Bausteine. Der Router (History-API) und die Anmeldung (Authorization Code + PKCE) sind bewusst klein und selbst geschrieben, damit sie nachvollziehbar bleiben.
- **Messaging (Kafka u. Ä.) und Caching**: Die Auszahlung nutzt stattdessen eine einfache Outbox-Tabelle in PostgreSQL. Ein Cache ist nicht nötig.
- **Microservices**: Das Projekt bleibt ein modularer Monolith. Die Modulgrenzen prüft ein Test.

---

## Starten

**Voraussetzungen:** JDK 21 und Docker (für die Datenbank). Maven muss **nicht** installiert sein,
das Projekt bringt den Maven Wrapper (`mvnw` bzw. `mvnw.cmd`) mit.

```bash
docker compose up -d
```

Die Anwendung braucht einen **Schlüssel für die Audit-Kette** (mindestens 32 Zeichen). Er steht
bewusst weder im Repository noch in der Datenbank. Ohne ihn startet sie nicht:

```bash
export AUDIT_HMAC_SCHLUESSEL=$(openssl rand -base64 48)
export IBAN_SCHLUESSEL_1=$(openssl rand -base64 32)   # AES-256-Schlüssel für die IBAN-Verschlüsselung
```

```bash
./mvnw spring-boot:run
```

Unter Windows (PowerShell oder CMD) statt `./mvnw` einfach `mvnw.cmd` verwenden:

```bash
mvnw.cmd spring-boot:run
```

`docker compose up` startet auch **Keycloak** (<http://localhost:8180>) mit einem importierten
Demo-Realm `foerderkredit`. Die Demo-Benutzer stehen in [`keycloak/README.md`](keycloak/README.md).
**Alle Zugangsdaten dort sind reine Demo-Daten für die lokale Entwicklung.**

Danach:

- API: <http://localhost:8080/api/antraege> (nur mit Token, siehe unten)
- Swagger-UI: <http://localhost:8080/swagger-ui.html>
- OpenAPI-JSON: <http://localhost:8080/v3/api-docs>

**Eingeschränkter Datenbankbenutzer (empfohlen):** `docker compose` legt beim ersten Start zusätzlich
den Benutzer `foerderkredit_app` an (Demo-Passwort `foerderkredit_app_demo`, siehe
`docker/postgres-init/`). Er darf im Audit-Log nur lesen und anhängen, Anträge nicht löschen und
Förderprogramme nicht ändern (Migration `V8`). So startet man die Anwendung damit; Flyway migriert weiter
als Besitzer:

```bash
DB_USER=foerderkredit_app DB_PASSWORD=foerderkredit_app_demo \
SPRING_FLYWAY_USER=foerderkredit SPRING_FLYWAY_PASSWORD=foerderkredit \
./mvnw spring-boot:run
```

Ohne diese Variablen läuft die Anwendung für die einfache lokale Entwicklung als Besitzer der Tabellen
und hat diesen Schutz **nicht**. Der Benutzer wird nur bei einem *frischen* Datenbank-Volume angelegt
(`docker compose down -v` löscht das alte).

Flyway legt das Datenbankschema beim Start automatisch an. Hibernate ändert das Schema nie selbst
(`ddl-auto=validate`). Die Verbindungsdaten lassen sich mit den Umgebungsvariablen `DB_URL`,
`DB_USER` und `DB_PASSWORD` überschreiben. Die Datenbank stoppen: `docker compose down`.

---

## API und Beispiel-Requests

| Methode | Pfad | Zweck |
|---------|------|-------|
| Methode | Pfad | Zweck | erlaubte Rollen |
|---------|------|-------|-----------------|
| POST | `/api/antraege` | Antrag anlegen (201 + `Location` + `ETag`) | `HAUSBANK_BERATER` |
| GET  | `/api/antraege/{id}` | Antrag lesen (mit `ETag`) | alle vier Rollen |
| GET  | `/api/antraege?status=…&page=0&size=20` | Anträge auflisten, paginiert | alle vier Rollen |
| POST | `/api/antraege/{id}/pruefung` | Alle Förderregeln prüfen (ändert nichts) | alle vier Rollen |
| GET  | `/api/antraege/{id}/tilgungsplan` | Tilgungsplan berechnen | alle vier Rollen |
| POST | `/api/antraege/{id}/statuswechsel` | Status ändern (Header `If-Match` Pflicht) | je Zielstatus, siehe unten |
| GET  | `/api/antraege/{id}/historie` | Alle Statuswechsel (Audit-Log) | alle vier Rollen |
| GET  | `/api/antraege/{id}/audit/pruefung` | HMAC-Kette des Audit-Logs prüfen | nur `REVISOR` |
| POST | `/api/antraege/{id}/auszahlung` | Auszahlung anfordern (202, Header `Idempotency-Key` Pflicht) | nur `FOERDERBANK_FREIGEBER` |
| GET  | `/api/antraege/{id}/auszahlung` | Stand der Auszahlung | alle vier Rollen |
| GET  | `/api/foerderprogramme` | Die drei fiktiven Förderprogramme | alle vier Rollen |

Alles andere ist verboten („default deny“). Ein Berater sieht und ändert **nur Anträge seiner
eigenen Hausbank**; fremde Anträge liefern **404** (nicht 403, damit man nicht erfährt, ob die ID existiert).

**Rollen für Statuswechsel** (je nach Zielstatus):

| Zielstatus | Rollen |
|------------|--------|
| `IN_PRUEFUNG`, `RUECKFRAGE`, `WARTET_AUF_FREIGABE` | `FOERDERBANK_SACHBEARBEITER` |
| `BEWILLIGT` | `FOERDERBANK_FREIGEBER`, und nie die Person, die geprüft hat (Vier-Augen-Prinzip) |
| `ABGELEHNT` | `FOERDERBANK_SACHBEARBEITER`, `FOERDERBANK_FREIGEBER` |
| `ZURUECKGEZOGEN` | `HAUSBANK_BERATER`, `FOERDERBANK_SACHBEARBEITER` |
| `EINGEREICHT`, `AUSGEZAHLT` | niemand (`AUSGEZAHLT` setzt nur der Auszahlungs-Worker) |

`REVISOR` darf nur lesen. Der Bearbeiter im Audit-Log ist **immer** der Benutzername aus dem Token;
ein `bearbeiter`-Feld im Request-Body wird ignoriert.

### Anmelden und Token holen (Demo)

```bash
TOKEN=$(curl -s -X POST http://localhost:8180/realms/foerderkredit/protocol/openid-connect/token \
  -d grant_type=password -d client_id=foerderkredit-demo-cli \
  -d username=berater-nord -d password=demo-passwort | python3 -c "import sys,json; print(json.load(sys.stdin)['access_token'])")
```

Das Token ist 5 Minuten gültig. Der Passwort-Flow ist nur für diese Demo-Kommandozeile gedacht;
das Frontend nutzt Authorization Code mit PKCE (siehe Abschnitt Frontend).

### ETag und If-Match (Schutz vor veraltetem Stand)

`GET` und `POST /api/antraege` liefern einen `ETag` (die Versionsnummer, z. B. `"0"`). Ein
Statuswechsel braucht ihn im Header `If-Match`:

| Situation | Antwort |
|-----------|---------|
| `If-Match` fehlt | **428** Precondition Required |
| `If-Match` passt nicht mehr (jemand war schneller) | **412** Precondition Failed, mit `aktuelleVersion` |
| `If-Match` hat ein ungültiges Format (nicht `"123"`) | 400 |

### Antrag anlegen

```bash
curl -i -X POST http://localhost:8080/api/antraege \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
        "antragstellerName": "Muster Tischlerei GmbH",
        "rechtsform": "GMBH",
        "branche": "HANDWERK",
        "bundesland": "NIEDERSACHSEN",
        "mitarbeiterAnzahl": 25,
        "jahresumsatz": 3500000.00,
        "kreditbetrag": 100000.00,
        "laufzeitJahre": 10,
        "tilgungsfreieJahre": 1,
        "foerderprogramm": "ENERGIE_SANIERUNG",
        "verwendungszweck": "Kauf einer CNC-Fräsmaschine"
      }'
```

Den Zinssatz bestimmt das Förderprogramm (hier 2,1 %), nicht der Antragsteller: Er wird beim Anlegen in
den Antrag **kopiert und eingefroren**. Ein mitgeschicktes Feld `sollzinsProzent` wird ignoriert.
Die Programme listet `GET /api/foerderprogramme`. Passen Betrag oder Laufzeit nicht zum Programm,
antwortet die API mit **422**, bei einem unbekannten Programm mit **400**.

Die Antwort enthält die `id` des Antrags. Für die folgenden Beispiele in eine Variable übernehmen:

```bash
ID=<id aus der Antwort>
```

Die Antwort enthält auch den `ETag`-Header (bei einem neuen Antrag `"0"`).

### Anträge auflisten, prüfen, Tilgungsplan

```bash
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/antraege?status=EINGEREICHT&page=0&size=10"
```

```bash
curl -X POST -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/antraege/$ID/pruefung
```

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/antraege/$ID/tilgungsplan
```

### Workflow: in Prüfung nehmen, bewilligen, Historie

Dafür mit anderen Benutzern anmelden (`sachbearbeiter`, dann `freigeber`; jeweils neues `TOKEN`)
und den aktuellen `ETag` mitschicken (nach jeder Änderung steigt er). Der Weg ist
`EINGEREICHT → IN_PRUEFUNG → WARTET_AUF_FREIGABE → BEWILLIGT`, die letzten zwei Schritte machen zwei
verschiedene Personen:

```bash
curl -i -X POST http://localhost:8080/api/antraege/$ID/statuswechsel \
  -H "Authorization: Bearer $TOKEN" -H 'If-Match: "0"' \
  -H "Content-Type: application/json" \
  -d '{"neuerStatus": "IN_PRUEFUNG", "kommentar": "Unterlagen vollständig"}'
```

```bash
curl -i -X POST http://localhost:8080/api/antraege/$ID/statuswechsel \
  -H "Authorization: Bearer $TOKEN" -H 'If-Match: "1"' \
  -H "Content-Type: application/json" \
  -d '{"neuerStatus": "WARTET_AUF_FREIGABE", "kommentar": "Prüfung abgeschlossen"}'
```

Danach mit dem Benutzer `freigeber` (neues `TOKEN`):

```bash
curl -i -X POST http://localhost:8080/api/antraege/$ID/statuswechsel \
  -H "Authorization: Bearer $TOKEN" -H 'If-Match: "2"' \
  -H "Content-Type: application/json" \
  -d '{"neuerStatus": "BEWILLIGT", "kommentar": "Alle Regeln erfüllt"}'
```

Der Benutzer `sachbearbeiter-freigeber` hat beide Rollen. Er kann prüfen, aber denselben Antrag
**nicht** freigeben: Die API antwortet mit **403** („Vier-Augen-Prinzip“).

```bash
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/antraege/$ID/historie
```

### Fehlerantworten (RFC 9457 `ProblemDetail`)

Alle Fehler kommen als `application/problem+json`. Beispiel für einen verbotenen Statuswechsel:

```json
{
  "type": "about:blank",
  "title": "Statuswechsel nicht erlaubt",
  "status": 409,
  "detail": "Ein Wechsel von EINGEREICHT nach BEWILLIGT ist nicht erlaubt.",
  "instance": "/api/antraege/46e53100-.../statuswechsel",
  "aktuellerStatus": "EINGEREICHT",
  "gewuenschterStatus": "BEWILLIGT",
  "erlaubteFolgestatus": ["IN_PRUEFUNG", "ZURUECKGEZOGEN"]
}
```

| Status | Wann |
|--------|------|
| 400 | Validierungsfehler (Feld `fehler` mit einer deutschen Meldung pro Feld), ungültiges JSON, unbekannter Enum-Wert, ungültige UUID, ungültiges `If-Match`, unbekanntes Förderprogramm |
| 401 | Kein oder ungültiges Token (falsche Signatur, falscher Aussteller, falsche Audience, abgelaufen) |
| 403 | Angemeldet, aber die Rolle erlaubt die Aktion nicht, oder Vier-Augen-Prinzip verletzt (wer geprüft hat, will freigeben) |
| 404 | Antrag existiert nicht **oder gehört einer anderen Hausbank** |
| 409 | Statuswechsel im Zustandsautomaten nicht erlaubt, oder jemand anderes hat den Antrag gleichzeitig geändert (Optimistic Locking) |
| 412 | `If-Match` veraltet (jemand hat den Antrag inzwischen geändert) |
| 428 | `If-Match` fehlt bei einem Statuswechsel |
| 422 | Betrag oder Laufzeit passen nicht zum Förderprogramm (Feld `verstoesse`), Bewilligung, obwohl nicht förderfähig (Feld `nichtErfuellteRegeln`), oder kein Tilgungsplan berechenbar |

---

### Auszahlung, IBAN und Idempotency-Key (M10)

Beim Anlegen kann optional eine `iban` mitgeschickt werden. Sie wird geprüft (Aufbau und Prüfziffer),
mit **AES-256-GCM** verschlüsselt gespeichert (mit Schlüsselversion) und kommt in Antworten und Logs
**nur maskiert** zurück (`ibanMaske`, z. B. `DE89 **** **** **** **30 00`). Die Beispiel-IBAN
`DE89 3704 0044 0532 0130 00` ist die öffentliche Muster-IBAN aus der IBAN-Dokumentation, kein echtes Konto.

Ein bewilligter Antrag wird in zwei Schritten ausgezahlt. **Anfordern** (nur `FOERDERBANK_FREIGEBER`) schreibt in
*einer* Transaktion die Auszahlung und eine Nachricht in die **Outbox**-Tabelle. Danach holt ein Worker
die Nachricht ab (`FOR UPDATE SKIP LOCKED`, so nehmen sich mehrere Instanzen nichts weg), ruft den **simulierten**
Zahlungsdienst auf und setzt den Antrag auf `AUSGEZAHLT` (mit Audit-Eintrag, Bearbeiter `system-auszahlung`).
Bei Fehlern wiederholt der Worker mit verdoppelter Wartezeit (10 s, 20 s, 40 s, 80 s); nach **5 Versuchen** steht die
Nachricht auf `FEHLER`, die Auszahlung auf `FEHLGESCHLAGEN`, der Antrag bleibt `BEWILLIGT`. Kafka o. Ä. wird bewusst nicht verwendet.

Der Header **`Idempotency-Key`** schützt vor Doppelausführung (Netzwerkfehler, Doppelklick). Beim Anlegen ist er optional,
bei der Auszahlung **Pflicht** (sonst 428). Gleicher Schlüssel + gleiche Anfrage liefert das erste Ergebnis
(Antwort-Header `Idempotency-Replayed: true`), gleicher Schlüssel + andere Anfrage liefert 422. Die Eindeutigkeit sichert
ein `PRIMARY KEY` in der Datenbank, auch bei gleichzeitigen Anfragen.

```bash
KEY=$(uuidgen)   # eine neue ID je Auszahlung; bei einer Wiederholung dieselbe ID verwenden
curl -i -X POST http://localhost:8080/api/antraege/$ID/auszahlung \
  -H "Authorization: Bearer $TOKEN" -H "Idempotency-Key: $KEY"
curl -H "Authorization: Bearer $TOKEN" http://localhost:8080/api/antraege/$ID/auszahlung
```

**Rate Limiting und Größenlimits:** Je Benutzer sind 300 lesende und 60 schreibende Anfragen pro Minute erlaubt
(ohne Anmeldung 60 je IP). Darüber antwortet die API mit **429** und `Retry-After`. Die Zähler liegen in PostgreSQL und gelten
daher für alle Instanzen zusammen. Request-Bodies über 64 KiB werden mit **413** abgelehnt, Header über 8 KB vom Server.
Alle Werte stehen in `application.yml` (`foerderkredit.begrenzung`).

### Zwei Instanzen hinter einem Reverse Proxy

```bash
export AUDIT_HMAC_SCHLUESSEL=$(openssl rand -base64 48) IBAN_SCHLUESSEL_1=$(openssl rand -base64 32)
docker compose --profile app up -d --build
```

Das Profil `app` startet `api-1`, `api-2` und einen nginx (`docker/nginx/nginx.conf`), der auf Port 8080 verteilt.
Die Instanzen sind zustandslos: keine Sessions, Zähler, Sperren und Outbox liegen in PostgreSQL.

## Frontend

Eine kleine Oberfläche in `frontend/` (React 19, TypeScript, Vite, Tailwind, shadcn/ui-Bausteine). Seiten:
Übersicht (Kennzahlen je Status, gefilterte Liste), Neuer Antrag, Antrag (Daten, Förderprüfung, Statuswechsel,
Auszahlung, Verlauf), Tilgungsplan, Freigabe (Arbeitsliste der Förderbank) und Audit (Verlauf, Prüfung der HMAC-Kette für `REVISOR`).

**Anmeldung:** Authorization Code Flow mit PKCE (S256) gegen Keycloak, Client `foerderkredit-frontend` (öffentlicher Client,
kein Geheimnis). Das Token liegt nur im Arbeitsspeicher, nicht in `localStorage`. Die Oberfläche liest Name und Rollen aus dem
Token, nur um passende Knöpfe zu zeigen; die Rechte prüft allein das Backend (die Regeln in `frontend/src/lib/rechte.ts` sind
eine Kopie und können abweichen, das Backend antwortet dann mit 403/409).

**CORS:** Das Backend erlaubt browserseitige Aufrufe nur von den Herkünften in `CORS_ORIGINS` (Standard
`http://localhost:5173`, mehrere kommagetrennt). Ein `*` lässt den Start scheitern. Erlaubt sind GET, POST und OPTIONS und die
Header `Authorization`, `Content-Type`, `If-Match`, `Idempotency-Key`; Cookies werden nicht verwendet.

**Starten (lokal):** Backend und Keycloak wie oben, dann:

```bash
cd frontend
npm ci
npm run dev        # http://localhost:5173
```

Demo-Benutzer (nur lokal, Passwort `demo-passwort`): `berater-nord`, `sachbearbeiter`, `freigeber`, `revisor`.

**Tests:**

```bash
npm test           # Vitest: PKCE (RFC-7636-Testvektor), Token lesen, Rollenregeln
npm run e2e        # Playwright: Antrag -> Prüfung -> Freigabe -> Auszahlung mit echtem Keycloak-Login
```

Der Playwright-Test braucht laufendes Backend, Keycloak und PostgreSQL (siehe „Starten“) und ist deshalb nicht in der CI.
Sind die Playwright-Browser nicht installiert, kann `CHROMIUM_PFAD` auf ein vorhandenes Chromium zeigen.
Die CI baut das Frontend, prüft Typen, führt die Unit-Tests aus und prüft mit `npm audit` die Laufzeit-Abhängigkeiten.

**Bilder** (lokal erzeugt, alle Daten erfunden; erzeugt mit `frontend/scripts/screenshots.mjs`):

| Übersicht | Antrag mit Förderprüfung |
|---|---|
| ![Übersicht](docs/screenshots/uebersicht.png) | ![Antrag](docs/screenshots/antrag-detail.png) |
| **Tilgungsplan** | **Freigabe** |
| ![Tilgungsplan](docs/screenshots/tilgungsplan.png) | ![Freigabe](docs/screenshots/freigabe.png) |

![Audit mit Kettenprüfung](docs/screenshots/audit.png)


---

## Betrieb: Logs, Metriken, Lasttest

### Strukturierte Logs und Korrelations-ID

Jede Anfrage bekommt eine Korrelations-ID (`KorrelationsIdFilter`). Sie steht im Antwort-Header `X-Correlation-Id` und im
Log-Kontext (MDC `korrelationsId`), also in jeder Logzeile dieser Anfrage. Schickt der Client selbst eine ID mit, wird sie nur
übernommen, wenn sie aus Buchstaben, Ziffern und Bindestrichen besteht (8 bis 64 Zeichen); sonst entsteht eine neue
(Schutz vor Log Injection).

Mit dem Profil `json` schreibt die Anwendung JSON-Zeilen im Elastic Common Schema (eingebaute Funktion von Spring Boot):

```bash
SPRING_PROFILES_ACTIVE=json ./mvnw spring-boot:run
```

### Health und Metriken

Spring Boot Actuator läuft auf einem **eigenen Port** (`MANAGEMENT_PORT`, Standard 8081), ohne Token, und ist im Compose-Setup
nicht veröffentlicht. Auf dem API-Port 8080 bleibt `/actuator` gesperrt (401). Freigegeben sind nur `health` und `metrics`.

```bash
curl http://localhost:8081/actuator/health
curl http://localhost:8081/actuator/metrics/http.server.requests
curl http://localhost:8081/actuator/metrics/foerderkredit.ratelimit.abgelehnt
curl http://localhost:8081/actuator/metrics/foerderkredit.auszahlung.verarbeitet
```

Eigene Zähler: `foerderkredit.auszahlung.verarbeitet` (Tag `ergebnis`: `ausgezahlt`, `wiederholt`, `endgueltig_fehlgeschlagen`)
und `foerderkredit.ratelimit.abgelehnt` (Tag `art`: `benutzer`, `anonym`). Ein Export nach Prometheus ist nicht eingebaut
(dafür wäre eine weitere Bibliothek nötig).

### Lasttest mit k6

`lasttest/lesen-und-anlegen.js`: Ein Berater liest Programme und die Antragsliste; etwa jede zehnte Runde legt er einen Antrag an
(mit Idempotency-Key). k6 ist **nicht** Teil des Projekts und wurde nicht installiert, sondern als Programmdatei (v1.4.0) separat geladen.

```bash
k6 run -e VUS=20 -e DAUER=40s lasttest/lesen-und-anlegen.js
```

**Gemessen am 19.12.2026** mit 20 gleichzeitigen virtuellen Benutzern über 40 Sekunden. Alles lief auf **einer** Maschine
(4 CPU-Kerne, 16 GB RAM, im Container): k6, eine Instanz der API, PostgreSQL 16 und Keycloak. Die Zahlen sind deshalb
nur ein grober Anhaltspunkt für dieses Setup, keine Aussage über Produktivbetrieb.

| Lauf | Anfragen | Durchsatz | Antwortzeit Median / p95 / p99 | Fehler |
|---|---|---|---|---|
| Rate Limit **aus** (`FOERDERKREDIT_BEGRENZUNG_AKTIV=false`) | 37.523 | 929 Anfragen/s | 17,8 / 44,4 / 67,3 ms | 0 von 37.523 |
| Rate Limit **an** (Standardwerte) | 84.365 | 2.106 Anfragen/s | siehe unten | 83.644 von 84.365 mit 429 |

Im Lauf mit Limit kamen 720 Anfragen durch (300 lesende je Fenster für Programme und Liste, 60 schreibende; die 40 Sekunden
überspannten zwei Minutenfenster), alle weiteren bekamen sofort `429`. Die Zahl der Ablehnungen stimmt mit dem Zähler
`foerderkredit.ratelimit.abgelehnt` (83.644) überein. Die Antwortzeiten dieses Laufs sind nicht aussagekräftig, weil fast
alle Antworten schnelle Ablehnungen waren; für die Kapazität zählt der erste Lauf.

Nicht gemessen wurden: mehrere Instanzen hinter nginx, längere Läufe, Statuswechsel und Auszahlungen unter Last.


---

## Demo im Netz (Railway)

Die Anwendung lässt sich als Demo auf [Railway](https://railway.com) betreiben: vier Dienste in einem Projekt
(`Postgres`, `keycloak`, `api`, `frontend`), jeder aus diesem Repository gebaut. Das ist **eine Vorführung, kein Produktivbetrieb**.

| Dienst | Quelle | Wichtige Einstellungen |
|---|---|---|
| `Postgres` | Railway-Vorlage PostgreSQL | liefert `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD` |
| `keycloak` | `keycloak/Dockerfile` (Root `/keycloak`) | `KC_HOSTNAME`, `KC_PROXY_HEADERS=xforwarded`, `FRONTEND_URL`, `DEMO_PASSWORT`, `KC_BOOTSTRAP_ADMIN_PASSWORD` |
| `api` | `Dockerfile` im Hauptordner | `DB_*`, `AUDIT_HMAC_SCHLUESSEL`, `IBAN_SCHLUESSEL_1`, `KEYCLOAK_ISSUER`, `KEYCLOAK_JWK_SET_URI` (privates Netz), `CORS_ORIGINS`, `SERVER_FORWARD_HEADERS_STRATEGY=native` |
| `frontend` | `frontend/Dockerfile` (Root `/frontend`) | `VITE_API_URL`, `VITE_KEYCLOAK_URL` (werden beim Bauen eingebacken) |

**Zugangsdaten stehen nicht im Repository.** Die Schlüssel der API und die Passwörter erzeugt Railway selbst (`${{secret(...)}}`).
Das Realm-File für das Netz entsteht beim Bauen (`keycloak/Dockerfile`): Der Demo-Client mit Passwort-Flow entfällt, die Adresse des
Frontends und das Passwort aller Demo-Benutzer kommen aus Umgebungsvariablen. Das Passwort steht in Railway beim Dienst `keycloak`
unter Variables (`DEMO_PASSWORT`); die Benutzernamen sind dieselben wie lokal (`berater-nord`, `sachbearbeiter`, `freigeber`, `revisor`).

Der Management-Port 8081 (Health, Metriken) ist im Netz nicht erreichbar. Gegen die laufende Demo kann der Playwright-Test laufen:

```bash
cd frontend
BASE_URL=https://<frontend-adresse> E2E_PASSWORT=<DEMO_PASSWORT> npm run e2e
```

**Geprüft am 19.12.2026:** Alle vier Dienste liefen; der Playwright-Test (Antrag, Prüfung, Freigabe, Auszahlung durch den Worker, IBAN nur
maskiert) lief grün gegen die echten Adressen.

**Grenzen der Demo:** Keycloak läuft im Dev-Modus mit eingebauter Datenbank im Container (Benutzer und Sitzungen gehen bei jedem Neustart
verloren, das Realm wird neu importiert, Passwort bleibt gleich). Die Seite ist öffentlich erreichbar; wer die Adresse kennt, sieht die
Anmeldeseite. Die Dienste laufen dauerhaft und kosten Guthaben. Das Rate Limit nutzt die Adresse hinter dem Railway-Proxy (`X-Forwarded-For`).
Nicht verifiziert: Verhalten bei mehreren Instanzen im Netz, längere Laufzeit, Neustart-Verhalten der Datenbank-Migrationen.

---

## Teststrategie

```bash
./mvnw verify
```

`verify` führt zuerst alle Unit- und Slice-Tests (`*Test`, Surefire) und danach die
Integrationstests (`*IT`, Failsafe) aus.

| Ebene | Werkzeuge | Beispiele |
|-------|-----------|-----------|
| **Unit-Tests** (ohne Spring) | JUnit 5, AssertJ, Mockito | `TilgungsplanRechnerTest` (von Hand nachgerechnetes Beispiel + Grenzfälle), je Regel ein Test für erfüllt/nicht erfüllt, `ZustandsautomatTest` (alle erlaubten und 7 benannte verbotene Übergänge), Service-Tests mit Mocks |
| **Web-Slice-Tests** | `@WebMvcTest`, MockMvc | Ein Test je Controller: JSON-Format, Validierungsfehler (400), 404, 409, 422 |
| **Spring-Kontext-Test** | `@SpringJUnitConfig` | `RegelRegistrierungTest`: findet Spring wirklich alle fünf Regeln? |
| **Integrationstests** | `@SpringBootTest`, Testcontainers (PostgreSQL 16) | `AntragLebenszyklusIT`: anlegen → prüfen → bewilligen → Historie hat 2 Einträge; Rollback bei 422. `GleichzeitigeAenderungIT`: zweiter gleichzeitiger Statuswechsel scheitert, nichts wird überschrieben. `AntragRepositoryIT`: Flyway-Schema passt zu den Entities |

| **Sicherheitstests** | `@WebMvcTest` mit echter Security-Kette, `@SpringBootTest` | `ZugriffsrechteIT`: **jede Rolle an jedem schreibenden Endpunkt** (verbotene Kombinationen liefern 403 und ändern nichts), 401 ohne Token, unbekannte Pfade und Methoden sind verboten, Sicherheits-Header. `JwtValidierungTest`: gefälschte Signatur, manipulierter Inhalt, falscher Aussteller, falsche Audience, abgelaufen und `alg=none` werden abgelehnt (mit echt signierten Test-Tokens). `JwtZuBenutzerKonverterTest`, `EntityTagTest`, `StatuswechselBerechtigungTest`. `KeycloakAnmeldungIT`: startet einen **echten Keycloak 26.6** mit dem Realm aus `keycloak/`, holt echte Tokens aller Demo-Rollen und prüft Mandantentrennung, Rollen und eine gefälschte Signatur (dauert ca. 1 Minute) |

| **Bankprozess und Audit** | `@SpringBootTest`, Testcontainers | `ParalleleFreigabeIT`: **20 gleichzeitige Freigaben ergeben genau eine Bewilligung** (alle anderen 409/412, genau ein `BEWILLIGT`-Eintrag, Kette gültig). `AuditKetteIT`: der App-Benutzer darf Audit-Einträge nicht ändern oder löschen (`permission denied`); **per SQL geänderte, gelöschte, eingeschobene oder abgeschnittene Einträge erkennt die Kettenprüfung**. `AuditMigrationIT`: Altbestand wird nummeriert und als „vor der Kette“ markiert. `AuditHmacTest`, `AuditKettenPrueferTest`, Vier-Augen-Tests in Service und Lebenszyklus |

| **Auszahlung und Begrenzung (M10)** | `@SpringBootTest`, Testcontainers | `AuszahlungIT`: **20 gleichzeitige Auszahlungen mit demselben Idempotency-Key ergeben genau eine Auszahlung** (eine Zeile in `auszahlung`, eine in `outbox_nachricht`, genau eine Zahlung); Wiederholung, 428/422/409, Rollen, Retry mit Backoff, 5 Fehlversuche, mehrere gleichzeitige Worker nehmen sich nichts weg, keine Klartext-IBAN in den Tabellen. `IdempotenzAnlegenIT`, `IbanSchutzTest`, `IbanSpeicherungIT`, `RateLimitIT` (Zählung atomar bei 30 gleichzeitigen Anfragen), `GroessenlimitsServerIT` (echtes HTTP: Chunked-Body, Header) |

Die erwarteten Werte im Tilgungsplan-Test stammen **nicht** aus dem getesteten Code. Der Rechenweg
steht als Kommentar im Test, und die Werte wurden zusätzlich unabhängig nachgerechnet.

Testnamen sind deutsche Sätze, die das erwartete Verhalten beschreiben, z. B.
`lehntUebergangVonBewilligtNachInPruefungAb()`.

### Integrationstests ohne Docker

Die Integrationstests sind mit `@Testcontainers(disabledWithoutDocker = true)` markiert.
**Läuft lokal kein Docker, werden sie übersprungen** (gelb statt rot), alle anderen Tests laufen
normal. In GitHub Actions ist Docker vorhanden, dort laufen sie bei jedem Push und Pull Request
(`.github/workflows/ci.yml`).

---

## Fachliche Entscheidungen

### BigDecimal statt double

Geldbeträge sind überall `BigDecimal` und in der Datenbank `NUMERIC(15,2)`. `double` speichert Zahlen
binär und kann z. B. 0,1 nicht exakt darstellen (`0.1 + 0.2 = 0.30000000000000004`). Bei Geld
darf aber kein Cent verloren gehen. Vergleiche laufen mit `compareTo`, nicht mit `equals`, weil
`equals` auch die Anzahl der Nachkommastellen vergleicht (`10.0` ≠ `10.00`).

### Rundung

- Zwischenergebnisse (Monatszins 0,04/12 = 0,00333…, Potenzen, Annuität) werden mit
  `MathContext.DECIMAL128` (34 signifikante Stellen) berechnet und **nicht** gerundet.
- Jeder Betrag, der im Tilgungsplan steht, wird auf **2 Nachkommastellen mit `RoundingMode.HALF_UP`**
  (kaufmännisch) gerundet.
- Durch das Runden bleibt am Ende eine kleine Differenz. Die **letzte Rate tilgt genau die
  Restschuld**, sodass die Restschuld am Ende exakt 0,00 € ist.

Beispiel: 100.000 €, 4 %, 10 Jahre, 1 Jahr tilgungsfrei → 12 Monate je 333,33 € Zinsen,
dann 107 Raten zu 1.104,10 € und eine Schlussrate von 1.103,68 €; Gesamtzinsen 23.242,34 €.

### Zustandsautomat

```mermaid
stateDiagram-v2
    [*] --> EINGEREICHT
    EINGEREICHT --> IN_PRUEFUNG
    IN_PRUEFUNG --> RUECKFRAGE
    RUECKFRAGE --> IN_PRUEFUNG
    IN_PRUEFUNG --> WARTET_AUF_FREIGABE
    WARTET_AUF_FREIGABE --> BEWILLIGT : andere Person als der Prüfer, nur wenn förderfähig
    WARTET_AUF_FREIGABE --> ABGELEHNT
    WARTET_AUF_FREIGABE --> ZURUECKGEZOGEN
    IN_PRUEFUNG --> ABGELEHNT
    EINGEREICHT --> ZURUECKGEZOGEN
    IN_PRUEFUNG --> ZURUECKGEZOGEN
    RUECKFRAGE --> ZURUECKGEZOGEN
    BEWILLIGT --> [*]
    ABGELEHNT --> [*]
    ZURUECKGEZOGEN --> [*]
```

Die erlaubten Übergänge stehen an **einer einzigen Stelle**: `AntragStatus.erlaubteFolgestatus()`.
Der `switch` darin hat keinen `default`-Zweig, sodass der Compiler bei einem neuen Status meldet,
dass dessen Übergänge noch fehlen. Ein verbotener Übergang ergibt **409 Conflict**.
`BEWILLIGT` ist nur aus `WARTET_AUF_FREIGABE` erlaubt, und zusätzlich nur, wenn die Förderprüfung im
selben Moment `foerderfaehig = true` ergibt, sonst **422**.

**Vier-Augen-Prinzip:** Prüfen (`IN_PRUEFUNG`, `RUECKFRAGE`, `WARTET_AUF_FREIGABE`) und Freigeben
(`BEWILLIGT`) sind getrennte Schritte. Wer einen dieser Prüfschritte für den Antrag gemacht hat, darf nicht
freigeben, auch nicht mit zusätzlicher Freigeber-Rolle (403). Die Anwendung liest das aus dem Audit-Log,
also aus den Benutzernamen im Token.

Statuswechsel und Audit-Eintrag laufen in **derselben Transaktion**. `AuditService.protokolliere`
ist mit `Propagation.MANDATORY` markiert und lässt sich gar nicht außerhalb einer laufenden
Transaktion aufrufen. Schlägt etwas fehl, wird beides zurückgerollt.

### Audit-Kette

Das Audit-Log ist **nur zum Anhängen** gedacht, in drei Schichten:

1. **Code:** Die Entity ist `@Immutable` und hat keine Setter, das Repository erweitert nur
   `Repository` (nicht `JpaRepository`), es gibt keine `delete`-Methode.
2. **Datenbank:** Der Datenbankbenutzer der Anwendung (`foerderkredit_app`) hat auf `audit_eintrag` nur
   `SELECT` und `INSERT` (Migration `V8`). Flyway läuft als anderer Benutzer.
3. **Kette:** Jeder Eintrag hat eine laufende Nummer je Antrag (`UNIQUE (antrag_id, lfd_nr)`) und einen
   **HMAC-SHA-256** über alle seine Felder **und den HMAC des Vorgängers**. Der Schlüssel steht in der
   Konfiguration (`AUDIT_HMAC_SCHLUESSEL`), nicht in der Datenbank. Wer nur die Datenbank verändern kann,
   kann keine passenden HMACs berechnen.

`GET /api/antraege/{id}/audit/pruefung` (nur `REVISOR`) rechnet die Kette neu und meldet die erste
Abweichung. Erkannt werden: geänderte Felder, gelöschte oder eingeschobene Einträge, vertauschte Reihenfolge
und fehlende Einträge am Ende (der letzte Eintrag muss zum Status des Antrags passen). Auch das **Anlegen**
eines Antrags steht jetzt als erster Eintrag in der Kette.

Einträge **vor Einführung der Kette** (aus der Zeit vor M9) haben keinen HMAC. Die Migration nummeriert sie
und markiert sie mit `vor_kette = true`; sie sind nicht manipulationsgeschützt, und die Prüfung zählt sie nur.

Grenzen: Wer den HMAC-Schlüssel **und** die Datenbank kontrolliert, kann die Kette neu berechnen. Die Markierung
„vor der Kette“ ist nicht selbst signiert und wird nur auf Plausibilität geprüft. Eine Schlüsselrotation gibt es nicht.

### Gleichzeitige Änderungen (Optimistic Locking)

Ändern zwei Sachbearbeiter denselben Antrag gleichzeitig, darf der zweite den ersten nicht still
überschreiben („Lost Update“). Die Tabelle `antrag` hat deshalb eine Spalte `version`
(Flyway V3), die Entity ein Feld mit `@Version`. Hibernate schreibt jede Änderung als
`UPDATE ... SET version = alt + 1 WHERE id = ? AND version = alt`. Hat inzwischen jemand anderes
committet, trifft das UPDATE keine Zeile: Die zweite Transaktion wird komplett zurückgerollt
(auch ihr Audit-Eintrag), und der Client bekommt **409 „Gleichzeitige Änderung“**. Der Antrag wird dabei
**vor** dem Audit-Eintrag geschrieben: Wer die Versionsprüfung gewinnt, hält die Zeile bis zum Commit, und nur
er hängt an die Kette an. So vergeben nie zwei Transaktionen dieselbe laufende Nummer.
`GleichzeitigeAenderungIT` spielt genau diesen Fall gegen PostgreSQL nach.

Optimistisch heißt: Es wird nichts gesperrt, Konflikte werden erst beim Speichern erkannt. Das passt,
weil gleichzeitige Änderungen am selben Antrag selten sind. Pessimistisches Locking
(`SELECT ... FOR UPDATE`) würde jeden Zugriff sperren und andere warten lassen.

### Strategy-Pattern für die Förderregeln

Jede Regel implementiert das Interface `Foerderregel` und ist eine eigene `@Component`. Spring
übergibt alle Regeln als `List<Foerderregel>` an den `FoerderpruefungService`. Eine neue Regel
bedeutet **eine neue Klasse**, bestehender Code ändert sich nicht (Open-Closed-Prinzip). Die
Prüfung bricht nicht beim ersten Fehler ab, sondern liefert immer alle Regelergebnisse mit Begründung.

### Validierung vs. Förderregeln

Bean Validation prüft nur das **Format** einer Anfrage (Pflichtfelder, Längen, Zahlenformat) → 400.
Ob ein Antrag **förderfähig** ist, entscheiden die Regeln. Ein formal korrekter Antrag über 5.000 €
wird also gespeichert, ist aber nicht förderfähig.

---

## Die fiktiven Förderregeln

> **Alle Regeln sind FIKTIV** und nur für dieses Demonstrationsprojekt ausgedacht.

| Regel | Bedingung |
|-------|-----------|
| `KreditbetragRegel` | Kreditbetrag zwischen 10.000 € und 2.000.000 € (inklusive) |
| `KmuRegel` | weniger als 250 Mitarbeitende **und** Jahresumsatz bis 50 Mio. € |
| `StandortRegel` | Sitz in Niedersachsen |
| `BranchenRegel` | Branche nicht auf der Ausschlussliste (`GLUECKSSPIEL`, `WAFFEN`) |
| `LaufzeitRegel` | Laufzeit 2 bis 20 Jahre, höchstens 3 tilgungsfreie Jahre, tilgungsfreie Jahre kleiner als die Laufzeit |

Ein Antrag ist förderfähig, wenn **alle** Regeln erfüllt sind.

---

## Container, CI und Sicherheitsscans

**Container:** Das `Dockerfile` baut mehrstufig (Maven-Image zum Bauen, nur JRE zum Ausführen) und
startet die Anwendung als **Nicht-Root-Benutzer** (UID 10001). Zugangsdaten kommen nur über
Umgebungsvariablen (`DB_URL`, `DB_USER`, `DB_PASSWORD`), nicht aus dem Image.

```bash
docker build -t foerderkredit-service .
```

**GitHub Actions** (`.github/workflows/`):

| Workflow | Inhalt |
|----------|--------|
| `ci.yml` | `./mvnw verify` (alle Tests inkl. Testcontainers), SBOM im Format CycloneDX als Artefakt |
| `codeql.yml` | Statische Codeanalyse mit CodeQL (bei Pull Requests, auf `main` und wöchentlich) |
| `sicherheitsscans.yml` | Secret-Scan (gitleaks), Abhängigkeits-Scan (Trivy auf `pom.xml`), Dependency Review bei Pull Requests, Image-Scan (Trivy) und Prüfung, dass der Container nicht als root läuft |

**Modulgrenzen:** `ModulgrenzenTest` nutzt Spring Modulith. Jedes Paket unter
`de.gueler.foerderkredit` ist ein Modul. Der Test schlägt fehl bei Zyklen zwischen Modulen.

**Entwicklungsumgebung:** `.devcontainer/` richtet in GitHub Codespaces JDK 21 und Docker ein,
sodass auch ohne lokale Installation gebaut und getestet werden kann.

---

## Entwicklung mit KI

Dieses Projekt wurde mit Unterstützung von Claude Code (KI-Assistent von Anthropic) entwickelt.
Die KI schreibt Code, Tests und Dokumentation nach meinen Vorgaben (siehe `CLAUDE.md`).
Verantwortlich für Auswahl, Prüfung und Verständnis bin ich.

Claude Code hat den Code geschrieben, ich habe die Arbeit gesteuert und entschieden, was in `main`
kommt. Dafür gibt es feste Regeln (`CLAUDE.md`): Tests werden nie gelöscht oder abgeschwächt, Zahlen
stammen nur aus echten Läufen, pro Meilenstein ein Pull Request, den ich selbst mergen muss.

Was sich nachprüfen lässt: Jeder Pull Request nennt die echten Testzahlen, begründet jede Änderung an
bestehenden Tests und listet offene Punkte. Die Tilgungsplan-Werte im Test sind von Hand nachgerechnet.
Bei den Sicherheitstests wurde eine Regel absichtlich kaputt gemacht (`denyAll` zu `permitAll`), und die
Tests wurden rot. Die CI prüft zusätzlich mit CodeQL, gitleaks und Trivy. Eine CodeQL-Meldung zur
abgeschalteten CSRF-Prüfung musste ich bewusst bewerten (die API nutzt nur Bearer-Token, keine Cookies).

Ich bin Fachinformatiker für Anwendungsentwicklung und lerne Java und Spring noch. Deshalb steht in
`LERNNOTIZEN.md` zu jedem Meilenstein eine einfache Erklärung mit Vergleich zu C#/.NET oder TypeScript
und fünf Interviewfragen. Fehler im Code sind trotzdem möglich.

Regeln, die ich der KI mitgebe: Tests werden nie gelöscht oder abgeschwächt, um einen Build grün zu
machen; Messwerte und Testzahlen stammen nur aus echten Läufen; pro Meilenstein ein Branch und ein
Pull Request, den ich selbst prüfe und mergen.

---

## Bekannte Grenzen

Dies ist ein **Lern- und Portfolio-Projekt**. Es ist nicht für den Betrieb in einer Bank gedacht und
erhebt keinen Anspruch auf aufsichtsrechtliche Konformität. Alle Programme, Personen und Banken sind
frei erfunden.

Stand nach Meilenstein M12 (Feinschliff) fehlen noch:

- **Im Standardlauf kein Datenbank-Schutz für das Audit-Log:** Nur wer die Anwendung mit dem Benutzer
  `foerderkredit_app` startet (siehe „Starten“), bekommt die Rechtebeschränkung. Der Standardlauf nutzt aus
  Bequemlichkeit den Besitzer der Tabellen. Die Kettenprüfung gilt in beiden Fällen.
- **Audit-Kette: Schlüssel im selben Betrieb:** Der HMAC-Schlüssel liegt als Umgebungsvariable beim Betreiber der
  Anwendung. Wer ihn kennt, kann Ketten fälschen. Keine Schlüsselrotation, kein externer Zeitstempel.
- **Altbestand ohne Schutz:** Audit-Einträge von vor M9 haben keinen HMAC (`vor_kette`).
- **Vier-Augen nur über Benutzernamen:** Zwei Konten derselben realen Person würden es umgehen. Das lässt
  sich fachlich nur über die Benutzerverwaltung lösen.
- **Förderprogramme nur per Migration änderbar:** Es gibt keine Verwaltungsoberfläche. Die Programmgrenzen
  (Höchstbetrag, Laufzeit) prüft die Anlage mit 422; die fünf allgemeinen Förderregeln gelten zusätzlich.
- **Auszahlung ist simuliert:** Der Zahlungsdienst zahlt nichts, er merkt sich Zahlungen nur im Speicher
  (nach einem Neustart weiß er nichts mehr). Ein echter Dienst bräuchte eine echte Idempotenz auf seiner Seite.
- **Outbox hält die Transaktion während des Zahlungsaufrufs offen:** Bei einem langsamen Dienst blockiert die gesperrte
  Zeile andere nicht (`SKIP LOCKED`), die Datenbankverbindung bleibt aber belegt. Zustellung ist „mindestens einmal“.
- **Fehlgeschlagene Auszahlungen:** Nach 5 Versuchen gibt es keine automatische Wiederaufnahme und keine Oberfläche dafür.
- **IBAN-Schlüssel nur aus Umgebungsvariablen:** Keine Rotation per Werkzeug (alte IBANs bleiben mit der alten
  Schlüsselversion lesbar, es gibt aber kein Umschlüsseln), kein Schlüsselverwaltungssystem. Nur IBANs mit gültiger Prüfziffer, keine Bankprüfung.
- **Idempotenz-Einträge werden nicht aufgeräumt** (kein Ablauf nach z. B. 24 Stunden).
- **Rate Limiting:** Festes Zeitfenster (an der Fensterkante sind kurzzeitig bis zu doppelt so viele Anfragen möglich),
  kostet eine Datenbank-Schreiboperation pro Anfrage, bei Datenbankproblemen wird durchgelassen. Anfragen mit ungültigem Token
  beantwortet schon die Token-Prüfung (vor dem Zähler). Die IP-Erkennung hinter einem Proxy setzt `SERVER_FORWARD_HEADERS_STRATEGY=native` voraus.
- **Betrieb:** Der Management-Port (8081) ist ohne Anmeldung offen und darf nie veröffentlicht werden. Es gibt kein Prometheus-Export, keine
  Dashboards, keine Alarme und keinen verteilten Trace; die Korrelations-ID verbindet nur die Logzeilen einer Anfrage.
  Dass das JSON-Log die Korrelations-ID als Feld enthält, ist durch die Dokumentation von Spring Boot (MDC wird übernommen), aber nicht durch einen eigenen Test belegt.
- **Lasttest nur klein und lokal:** Ein Skript, eine Instanz, alles auf einer Maschine, 40 Sekunden. Keine Aussage über Skalierung auf mehrere Instanzen.
- **Zwei Instanzen nur lokal geprüft:** Das Compose-Profil `app` konnte hier nicht als Images gebaut werden (nicht verifiziert).
  Geprüft wurde: Compose-Datei ist gültig, und zwei echte Instanzen (zwei Java-Prozesse, eine Datenbank) teilen sich den Rate-Limit-Zähler.
  Die nginx-Konfiguration wurde nicht ausgeführt (Docker-Hub-Limit beim Laden des Images).
- **Frontend: Token nur im Speicher, ohne Refresh:** Nach dem Neuladen oder Ablauf (5 Minuten) wird über die laufende Keycloak-Sitzung neu angemeldet;
  ein 401 löst eine neue Anmeldung aus, nicht gespeicherte Eingaben gehen dabei verloren. Kein Refresh-Token.
- **Frontend: Rollenregeln doppelt:** Die Knopf-Logik (`rechte.ts`) kopiert die Backend-Regeln und muss von Hand nachgezogen werden.
- **Frontend: Playwright-Test nur lokal:** Er lief lokal gegen echtes Keycloak, Backend und PostgreSQL, ist aber nicht in der CI. Es gibt keine
  Komponententests der Seiten und keine Barrierefreiheitsprüfung über Sichtprüfung hinaus.
- **CORS nur für GET/POST:** Reicht für die jetzigen Endpunkte; neue Methoden müssen in `corsQuelle` ergänzt werden.
- **Keycloak nur im Dev-Modus:** `start-dev`, H2-Datenbank, Demo-Passwörter, HTTP statt HTTPS. Für
  echten Betrieb wäre ein gehärteter Identity Provider nötig. Der Passwort-Flow des Demo-Clients
  ist nur für lokale Tests gedacht.
- **Mandant = Keycloak-Gruppe:** Die Hausbank kommt aus einer Gruppe `hausbank-…` im Token. Ein Berater
  ohne oder mit mehreren Gruppen wird abgewiesen. Eine fachliche Verwaltung von Hausbanken gibt es nicht.
- **Docker-Image nur in der CI gebaut:** Lokal war der Image-Bau in der Entwicklungsumgebung nicht
  möglich (Docker Hub Rate Limit, Container ohne Zugang zu Maven Central). In GitHub Actions wird das
  Image gebaut, mit Trivy gescannt und auf Nicht-Root geprüft (grün). Das Basis-Image enthielt
  Schwachstellen (glibc, shadow, ein Go-Programm), die das Dockerfile jetzt durch Updates bzw.
  Entfernen behebt. Neue Funde sind jederzeit möglich, deshalb läuft der Scan auch wöchentlich.
- **Dependency Review erfordert Einstellung:** Der Job schlägt fehl, solange im Repository der
  "Dependency graph" nicht aktiviert ist (Settings > Advanced Security).
- **Action-Versionen nicht festgenagelt:** Die GitHub Actions sind über Tags eingebunden, nicht über
  Commit-Hashes. Bei `trivy-action` gab es 2026 einen Angriff auf Tags, daher ist dort eine
  geschützte Version (0.35.0) gewählt. Besser wäre Festnageln auf geprüfte Hashes.

Diese Punkte sind für die Meilensteine M11 und M12 bzw. gar nicht geplant.
