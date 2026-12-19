# CLAUDE.md – Arbeitsregeln für dieses Repository

Dieses Projekt ist ein Portfolio-Projekt: Eine Hausbank beantragt Förderkredite, eine
Förderbank prüft, gibt frei und zahlt aus. **Alle Programme, Personen und Banken sind frei
erfunden.** Der Besitzer ist neu in Java/Spring und muss jeden Teil selbst erklären können.
Korrektheit und Nachvollziehbarkeit gehen vor Feature-Menge.

## Technik-Stand

- Java 21, Spring Boot 4.x, Maven Wrapper (`./mvnw`), PostgreSQL 16, Flyway, springdoc,
  Testcontainers, GitHub Actions, Spring Modulith (Modulgrenzen-Test); Frontend in `frontend/` (React, TypeScript, Vite, Tailwind, shadcn/ui, Vitest, Playwright)
- Paket `de.gueler.foerderkredit` mit `antrag`, `programm`, `regeln`, `tilgung`, `workflow`, `audit`, `sicherheit`, `iban`, `idempotenz`, `auszahlung`, `begrenzung`, `common`
- Die Anwendung braucht `AUDIT_HMAC_SCHLUESSEL` (>= 32 Zeichen) und `IBAN_SCHLUESSEL_1` (32 Byte, Base64), beide nie einchecken; Tests haben einen eigenen Testschlüssel
- Betrieb: Actuator (health, metrics) nur auf Management-Port 8081, Profil `json` für JSON-Logs, Korrelations-ID (`X-Correlation-Id`), k6-Skript in `lasttest/`
- Bauen und testen: `./mvnw verify` (Unit-Tests `*Test`, Integrationstests `*IT` mit Docker)

## Stil (beibehalten)

- Deutsche Fachbegriffe, Gliederung nach Fachlichkeit (nicht nach Schichten)
- `record`s als DTOs, Konstruktor-Injection, **kein Lombok**
- Deutsche Testnamen
- Statusübergänge stehen **nur** in `AntragStatus`
- Audit-Einträge werden in **derselben Transaktion** wie die Änderung geschrieben
- Geldbeträge nur mit `BigDecimal`

## Harte Regeln

1. Pro Auftrag genau **einen Meilenstein** bearbeiten, dann STOPP. Weiter erst nach "weiter".
2. Nur bauen, was der Auftrag nennt. Keine zusätzlichen Features, Abstraktionen oder Microservices.
3. Nur in diesem Repository arbeiten. Keine globalen Installationen, nichts mit Adminrechten.
4. Pro Meilenstein ein eigener Branch und ein Pull Request gegen `main`.
   **Niemals** direkt auf `main` pushen, **niemals** selbst mergen, **niemals** force-pushen.
5. Kleine Commits im bisherigen Stil (`feat(workflow): ...`), nach jedem Teilschritt pushen.
6. `V1` bis `V3` der Flyway-Migrationen **niemals** ändern. Schemaänderungen nur als neue Migration ab `V4`.
7. **Niemals** Tests löschen, überspringen oder abschwächen, damit der Build grün wird.
   Bestehende Tests nur anpassen, wenn der Auftrag das Verhalten ändert; jede Anpassung im PR begründen.
8. **Niemals** Secrets, echte Personendaten oder echte Firmennamen/Logos einchecken.
   Lokale Demo-Zugangsdaten klar als solche kennzeichnen.
9. **Niemals** Ergebnisse erfinden. Testzahlen und Messwerte nur aus echten Läufen.
10. Stopp und fragen vor: Löschen von Dateien, nicht genannten Abhängigkeiten, Deployment,
    oder wenn etwas nach 3 Versuchen fehlschlägt.
11. Fehlt eine Angabe, `{{PLATZHALTER}}` verwenden und am Ende auflisten.

## Dokumentation (deutsch, in jedem Meilenstein mitpflegen)

- `README.md`: aktuell halten, auch "Bewusst nicht verwendet", "Entwicklung mit KI",
  "Bekannte Grenzen". **Niemals** "BaFin-konform", "zertifiziert" oder
  "produktionsreif für Banken" behaupten.
- `LERNNOTIZEN.md`: im bestehenden Aufbau fortsetzen, sehr einfach erklärt, mit Vergleich zu
  C#/.NET oder TypeScript.

## Sicherheitsziele (umgesetzt in M11: CORS nur für konfigurierte Herkünfte, Frontend mit PKCE; in M8: Rollen, Keycloak/Resource Server, Standard "alles verboten", Bearbeiter aus Token, Mandantentrennung, ETag/If-Match; in M9: Vier-Augen-Prinzip, Audit-Kette mit HMAC; in M10: IBAN verschlüsselt, Idempotency-Key, Outbox, Rate Limiting, Größenlimits)

Rollen `HAUSBANK_BERATER`, `FOERDERBANK_SACHBEARBEITER`, `FOERDERBANK_FREIGEBER`, `REVISOR`;
OAuth2 Resource Server (Keycloak); Standard "alles verboten"; Bearbeiter nur aus dem Token;
Mandantentrennung (fremde Anträge liefern 404); ETag/If-Match (428/412); Vier-Augen-Prinzip;
Audit-Kette mit HMAC; IBAN verschlüsselt; Idempotency-Key; Transactional Outbox.
