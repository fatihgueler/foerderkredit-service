# Lernnotizen – Förderkredit-Service

Pro Meilenstein: was gebaut wurde, warum so entschieden wurde, und typische Interviewfragen
mit kurzer Musterantwort. Ziel: jede Zeile im Code erklären können.

---

## M1 – Projektgerüst, Datenbank, Antrag anlegen und lesen

### Was gebaut wurde
- **Maven-Projekt mit Wrapper** (`mvnw`, `mvnw.cmd`): Der Wrapper lädt die passende Maven-Version
  selbst herunter. Man braucht nur ein JDK 21, keine globale Maven-Installation.
- **`pom.xml`** mit Spring Boot 3.5 als Parent. Der Parent legt die Versionen aller Bibliotheken fest,
  die zusammenpassen. Nur springdoc braucht eine eigene Versionsnummer.
- **`docker-compose.yml`** mit PostgreSQL 16 für die lokale Entwicklung.
- **Flyway-Migration `V1__antrag_anlegen.sql`**: legt die Tabelle `antrag` an.
- **Paket `antrag`**: Enums (`Rechtsform`, `Branche`, `Bundesland`, `AntragStatus`), Entity `Antrag`,
  `AntragRepository`, DTOs als `record`s, `AntragService`, `AntragController`.
- **Paket `common`**: `GlobalExceptionHandler`, der alle Fehler als RFC-9457-`ProblemDetail`
  mit deutscher Meldung beantwortet.
- **Tests**: `AntragControllerTest` (MockMvc), `AntragServiceTest` (Mockito), `AntragRepositoryIT`
  (Testcontainers, wird ohne Docker übersprungen), `AntragTestdaten` (Test-Data-Builder).

### Warum so entschieden
- **Flyway statt `ddl-auto=update`**: Das Schema steht versioniert in SQL-Dateien im Git.
  Jede Änderung ist nachvollziehbar und läuft auf jedem Rechner und in Produktion gleich.
  Hibernate prüft mit `validate` nur, ob Entity und Tabelle zusammenpassen, und startet sonst nicht.
  In einer Bank will man nie, dass ein Framework „heimlich“ Tabellen ändert.
- **Entity und DTO getrennt**: Die Entity `Antrag` ist das Datenbankmodell. Nach außen gehen nur
  `AntragResponse`/`AntragAnlegenRequest`. So kann der Client z. B. nicht selbst `status` oder `id`
  setzen, und Datenbankänderungen brechen die API nicht.
- **Keine Setter in der Entity**: Der Status ändert sich nur über `wechsleStatus(...)`. So kann
  niemand aus Versehen den Kreditbetrag eines eingereichten Antrags überschreiben.
- **Validierung ≠ Förderregeln**: Bean Validation prüft nur das Format (Pflichtfeld, Länge,
  Zahlenformat) → 400. Ob ein Antrag förderfähig ist, entscheiden die Regeln in M2. Ein Antrag
  über 5.000 € wird also gespeichert, ist aber später nicht förderfähig.
- **Wrapper-Typen im Request** (`Integer` statt `int`): Fehlt ein Feld im JSON, wäre ein `int`
  einfach `0` und man würde den Fehler nicht bemerken. `Integer` ist dann `null`, und `@NotNull` greift.
- **`BigDecimal` + `NUMERIC(15,2)`** für Geld: exakt, keine Rundungsfehler wie bei `double`.
  `setScale(2)` im Konstruktor sorgt dafür, dass ein Betrag immer genau 2 Nachkommastellen hat.
- **Enums als Text (`EnumType.STRING`)**: In der Datenbank steht `NIEDERSACHSEN`, nicht `8`.
  Würde jemand die Reihenfolge im Enum ändern, wären Zahlenwerte (ORDINAL) plötzlich falsch.
- **`open-in-view: false`**: Datenbankzugriffe passieren nur in den `@Transactional`-Service-Methoden,
  nicht versteckt später beim JSON-Schreiben.
- **Eigenes `AntragSeiteResponse`** statt Springs `Page` zurückzugeben: Das JSON-Format der Liste
  bestimmen wir selbst und es ändert sich nicht bei einem Spring-Update.
- **Konstruktor-Injection**: Abhängigkeiten sind `final`, die Klasse ist ohne Spring im Unit-Test
  erzeugbar (siehe `AntragServiceTest` mit `@InjectMocks`).

### Interviewfragen
1. **„Warum geben Sie die Entity nicht direkt als JSON zurück?“**
   Weil Datenbankmodell und API sich unabhängig ändern sollen. Außerdem könnte ein Client sonst Felder
   wie `status` oder `id` mitschicken und setzen. Mit DTOs bestimme ich genau, was rein- und rausgeht.
2. **„Was passiert, wenn jemand die Entity ändert, aber keine Flyway-Migration schreibt?“**
   Die Anwendung startet nicht, weil `ddl-auto=validate` beim Start feststellt, dass Spalte oder Typ
   fehlen. Der Fehler fällt also sofort auf (spätestens im Integrationstest in der CI) und nicht erst
   in Produktion.
3. **„Was ist der Unterschied zwischen 400 bei Validierung und einem nicht förderfähigen Antrag?“**
   400 heißt: Die Anfrage ist formal kaputt, z. B. Pflichtfeld fehlt. Ein nicht förderfähiger Antrag
   ist formal korrekt und wird gespeichert; er erfüllt nur fachliche Regeln nicht. Das ist ein
   fachliches Ergebnis, kein technischer Fehler.

---

## M2 – Regel-Engine und Prüf-Endpoint

### Was gebaut wurde
- **Interface `Foerderregel`** mit genau einer Methode `RegelErgebnis pruefe(Antrag antrag)`.
- **Fünf FIKTIVE Regeln**, jede eine eigene `@Component`: `KreditbetragRegel`, `KmuRegel`,
  `StandortRegel`, `BranchenRegel`, `LaufzeitRegel`.
- **`FoerderpruefungService`** bekommt von Spring alle Regeln als `List<Foerderregel>`, wendet
  alle an und bildet das Gesamtergebnis `foerderfaehig` (nur `true`, wenn ALLE Regeln erfüllt sind).
- **Endpoint** `POST /api/antraege/{id}/pruefung` liefert alle Einzelergebnisse plus Gesamtergebnis.
- **Tests**: je Regel erfüllt/nicht erfüllt inkl. Grenzwerte (z. B. 9.999,99 € / 10.000,00 €,
  249 / 250 Mitarbeitende), Engine-Test mit Lambda-Regeln, Registrierungstest (findet Spring alle 5?),
  Controller-Test.

### Warum so entschieden
- **Strategy-Pattern**: Jede Regel ist eine austauschbare „Strategie“ hinter demselben Interface.
  Die Engine kennt keine konkrete Regel. Neue Regel = neue Klasse mit `@Component`, fertig.
  Es gibt keinen großen `if/else`-Block, der mit jeder Regel wächst (Open-Closed-Prinzip:
  offen für Erweiterung, geschlossen für Änderung).
- **Alle Regeln prüfen statt beim ersten Fehler abbrechen**: Der Sachbearbeiter sieht sofort alle
  Mängel und kann in einer einzigen Rückfrage alles klären.
- **`compareTo` statt `equals` bei `BigDecimal`**: `new BigDecimal("10000.0").equals(new BigDecimal("10000.00"))`
  ist `false`, weil `equals` auch die Anzahl der Nachkommastellen vergleicht. `compareTo` vergleicht
  nur den Wert. In Tests nutze ich deshalb `isEqualByComparingTo`.
- **Begründung als Text**: Banken müssen Entscheidungen nachvollziehbar begründen. Jede Regel sagt
  deshalb nicht nur ja/nein, sondern auch warum.
- **Sortierung nach Regelname**: Die Reihenfolge, in der Spring Beans liefert, ist nicht garantiert.
  Durch Sortieren sieht die API-Antwort immer gleich aus.
- **`POST` für die Prüfung**: Es ist eine fachliche Aktion („Prüfung durchführen“), nicht nur das
  Lesen einer Ressource. Die Prüfung ändert in diesem Projekt (noch) nichts in der Datenbank.

### Interviewfragen
1. **„Wie würden Sie eine sechste Regel hinzufügen?“**
   Eine neue Klasse anlegen, die `Foerderregel` implementiert und mit `@Component` markiert ist,
   plus Unit-Test. Sonst ändert sich nichts; Spring nimmt sie automatisch in die Liste auf.
   Den `RegelRegistrierungTest` würde ich um den neuen Klassennamen ergänzen.
2. **„Wie testen Sie die Engine, ohne von den echten Regeln abhängig zu sein?“**
   `Foerderregel` hat nur eine Methode, ist also ein funktionales Interface. Im Test übergebe ich
   Lambdas wie `a -> RegelErgebnis.nichtErfuellt("A", "...")` und prüfe nur die Engine-Logik.
3. **„Warum sind die Regeln nicht in der Datenbank konfiguriert?“**
   Für dieses Projekt reicht Code: Regeln sind getestet, versioniert und im Code-Review sichtbar.
   Würden Fachbereiche Grenzwerte oft selbst ändern wollen, könnte man die Werte (z. B. 2 Mio. €)
   in eine Konfiguration auslagern. Das wäre aber eine Anforderung, die es hier nicht gibt.

---

## M3 – Tilgungsplan-Rechner und Endpoint

### Was gebaut wurde
- **`TilgungsplanRechner`**: reine Java-Klasse ohne Spring. Berechnet ein Annuitätendarlehen mit
  monatlichen Raten, tilgungsfreier Anlaufzeit und Rundungsausgleich in der letzten Rate.
- **Records `Rate` und `Tilgungsplan`** (Monat, Datum, Zins-, Tilgungsanteil, Rate, Restschuld; Summen).
- **`TilgungsplanService`** holt den Antrag und legt das Datum der ersten Rate fest
  (1. des Monats nach Antragstellung). **Endpoint** `GET /api/antraege/{id}/tilgungsplan`.
- **422 Unprocessable Entity**, wenn mit den Antragsdaten kein Plan möglich ist
  (z. B. tilgungsfreie Jahre ≥ Laufzeit).
- **Tests**: von Hand nachgerechnetes Beispiel (100.000 €, 4 %, 10 Jahre, 1 Jahr tilgungsfrei),
  Grenzfälle (0 tilgungsfreie Jahre, 0,001 % Zins, 0 % Zins, Kleinstbetrag), parametrisierte
  Invarianten-Tests, Controller- und Service-Test.

### So funktioniert die Rechnung (einfach erklärt)
1. Monatszins `i` = Jahreszins / 100 / 12.
2. In der Anlaufzeit zahlt man jeden Monat nur `Restschuld * i` an Zinsen; die Schuld bleibt gleich.
3. Danach ist die Rate jeden Monat gleich hoch (Annuität): `A = K * i * q^n / (q^n - 1)` mit
   `q = 1 + i` und `n` = Anzahl Monate mit Tilgung. Bei 0 % Zins einfach `K / n`.
4. Jeden Monat: Zins = Restschuld * i (gerundet), Tilgung = A − Zins, neue Restschuld = alt − Tilgung.
   Weil die Restschuld sinkt, sinken die Zinsen, und der Tilgungsanteil wächst.
5. Weil auf Cent gerundet wird, bleibt am Ende ein kleiner Rest übrig. Die letzte Rate tilgt deshalb
   genau die Restschuld, und die Restschuld ist exakt 0,00.

### Warum so entschieden
- **`BigDecimal` statt `double`**: `0.1 + 0.2` ergibt mit `double` `0.30000000000000004`, weil
  `double` Zahlen binär speichert. Bei Geld darf kein Cent verloren gehen. `BigDecimal` rechnet
  dezimal und exakt.
- **`MathContext.DECIMAL128`** (34 Stellen) für Zwischenergebnisse: Der Monatszins 0,04/12 ist
  periodisch (0,00333…) und lässt sich nicht exakt darstellen. Ohne `MathContext` würde
  `divide` eine `ArithmeticException` werfen. 34 Stellen sind viel genauer als nötig.
- **`RoundingMode.HALF_UP`** (kaufmännisch: ab 5 aufrunden), und zwar nur dort, wo ein Betrag
  im Plan erscheint. Zwischenschritte werden nicht gerundet, damit sich keine Fehler aufsummieren.
- **Rechner ohne Spring**: Keine Datenbank, keine Beans. Der Test ist ein einfaches `new`, läuft
  in Millisekunden und testet nur die Mathematik.
- **Erwartete Werte unabhängig nachgerechnet**: Wenn ich die Erwartung aus meinem eigenen Code
  übernehme, testet der Test nichts. Die ersten Monate sind mit dem Taschenrechner nachvollziehbar,
  Gesamtzinsen und letzte Rate habe ich zusätzlich mit Python `decimal` nachgerechnet.
- **Datum = 1. des Monats nach Antragstellung**: So ist der Plan für einen Antrag immer gleich, egal
  wann man ihn abruft. Das ist eine vereinfachende Annahme, die im Code dokumentiert ist.
- **`.min(restschuld)`** bei der Tilgung: Bei winzigen Beträgen (z. B. 2,00 € auf 240 Monate) wird
  die Annuität aufgerundet (0,0083 → 0,01). Ohne diese Grenze würde mehr getilgt als offen ist und die
  Restschuld negativ. Ein Test (`wirdBeiKleinstbetragNieNegativ`) sichert das ab.

### Interviewfragen
1. **„Warum kommt in der letzten Rate ein anderer Betrag heraus als in den anderen?“**
   Weil jede Rate auf Cent gerundet wird, entsteht über 108 Monate eine kleine Differenz. Die letzte
   Rate tilgt genau die Restschuld, damit die Schuld exakt 0,00 ist. Das ist bei Banken üblich
   („Schlussrate“). Im Beispiel: 1.103,68 € statt 1.104,10 €.
2. **„Was ist der Unterschied zwischen `setScale(2, HALF_UP)` und `round(new MathContext(2))`?“**
   `setScale(2)` legt die Anzahl der Nachkommastellen fest (Cent). `MathContext(2)` legt die Anzahl
   der *signifikanten* Stellen fest: 1234,56 würde zu 1200. Für Geldbeträge braucht man `setScale`.
3. **„Wie haben Sie sichergestellt, dass Ihre Berechnung stimmt?“**
   Erstens ein Beispiel von Hand nachgerechnet (Rechenweg im Testkommentar), zweitens die Werte
   unabhängig mit einem anderen Werkzeug geprüft, drittens Invarianten getestet, die immer gelten
   müssen: Summe Tilgung = Kreditbetrag, Restschuld am Ende 0,00, nie negativ, Summe der Raten =
   Zinsen + Tilgung.

---

## M4 – Workflow, Statuswechsel, Audit-Log und Historie

### Was gebaut wurde
- **Zustandsautomat in `AntragStatus`**: `erlaubteFolgestatus()` (ein `switch` über alle Status),
  `darfWechselnZu(...)`, `istFinal()`.
- **Flyway `V2__audit_eintrag_anlegen.sql`**: Tabelle `audit_eintrag` mit Fremdschlüssel auf `antrag`.
- **Paket `audit`**: `AuditEintrag` (unveränderliche Entity), `AuditRepository` (nur `save` + Lesen),
  `AuditService`, `HistorieController` (`GET /api/antraege/{id}/historie`).
- **Paket `workflow`**: `StatuswechselService`, `StatuswechselController`
  (`POST /api/antraege/{id}/statuswechsel`), `UngueltigerStatuswechselException` (409),
  `NichtFoerderfaehigException` (422).
- **Tests**: `ZustandsautomatTest` (alle 8 erlaubten Übergänge, Prüfung aller 36 Kombinationen,
  7 benannte verbotene Übergänge, finale Status), Service-Tests mit Mockito, Controller-Tests für
  400/404/409/422, Audit-Tests.

### Warum so entschieden
- **Übergänge zentral im Enum**: Es gibt genau eine Stelle, an der steht, was erlaubt ist. Der
  `switch` hat keinen `default`. Fügt jemand einen neuen Status hinzu, kompiliert der Code nicht, bis
  dessen Übergänge festgelegt sind. So kann man keinen Status „vergessen“.
- **Enum im Paket `antrag`, Logik im Paket `workflow`**: Die Entity `Antrag` braucht den Status als
  Feld. Läge das Enum in `workflow`, würden sich `antrag` und `workflow` gegenseitig kennen
  (Paketzyklus). So zeigen alle Abhängigkeiten in eine Richtung: `workflow → regeln/audit → antrag`.
- **409 Conflict** für verbotene Übergänge: Die Anfrage ist formal richtig, passt aber nicht zum
  *aktuellen Zustand* der Ressource. Genau dafür ist 409 gedacht.
- **422 Unprocessable Entity** für „nicht förderfähig“: Anfrage verstanden und formal richtig, aber
  fachlich nicht ausführbar. Die Antwort nennt die nicht erfüllten Regeln.
- **Eine Transaktion für Statuswechsel und Audit**: `@Transactional` auf `wechsleStatus`.
  `AuditService.protokolliere` hat `Propagation.MANDATORY`: Ohne laufende Transaktion wirft Spring
  sofort einen Fehler. Damit kann niemand den Audit-Eintrag versehentlich in einer eigenen
  Transaktion schreiben. Fliegt irgendwo eine Exception, wird beides zurückgerollt
  (manuell gegen PostgreSQL geprüft: nach einem 422 gibt es keinen zusätzlichen Audit-Eintrag).
- **Kein `save()` beim Statuswechsel**: Der geladene Antrag ist innerhalb der Transaktion von JPA
  verwaltet („managed“). Hibernate merkt die Änderung und schreibt sie beim Commit (Dirty Checking).
- **Revisionssicheres Audit-Log** über drei Ebenen: `@Immutable` (Hibernate schreibt keine Updates),
  keine Setter, und `AuditRepository extends Repository` statt `JpaRepository`, damit es gar keine
  `delete`-Methode gibt.
- **`antragId` als einfache UUID-Spalte** im Audit statt `@ManyToOne`: Der Audit-Eintrag ist ein
  einfacher Datensatz, er soll keine Objekte nachladen. Die Datenbank sichert den Bezug trotzdem
  über den Fremdschlüssel.
- **Die Prüfung beim Bewilligen läuft erneut**: Wir verlassen uns nicht auf ein früheres Ergebnis von
  `/pruefung`. Entscheidend ist der Stand im Moment der Bewilligung.

### Interviewfragen
1. **„Was passiert, wenn das Schreiben des Audit-Eintrags fehlschlägt?“**
   Die Exception verlässt die `@Transactional`-Methode, Spring rollt die ganze Transaktion zurück.
   Der Status bleibt also unverändert. Es kann keinen Statuswechsel ohne Audit-Eintrag geben.
2. **„Warum `Propagation.MANDATORY` und nicht das Standard-`REQUIRED`?“**
   `REQUIRED` würde ohne bestehende Transaktion still eine *neue* starten. Dann könnte jemand
   `protokolliere` außerhalb eines Statuswechsels aufrufen, und Audit und Status wären nicht mehr
   gekoppelt. `MANDATORY` macht diese Annahme ausdrücklich und erzwingt sie.
3. **„Zwei Sachbearbeiter ändern gleichzeitig denselben Antrag. Was passiert?“**
   Seit M6 abgesichert: Optimistic Locking mit einer `@Version`-Spalte. Der zweite Commit scheitert
   an der Versionsprüfung, wird komplett zurückgerollt (inkl. Audit-Eintrag), und der Client bekommt
   409. Details siehe M6.

---

## M5 – Integrationstest, GitHub Actions, README

### Was gebaut wurde
- **`AntragLebenszyklusIT`**: startet die ganze Anwendung (`@SpringBootTest`) gegen eine echte
  PostgreSQL 16 im Docker-Container (Testcontainers). Ablauf: Antrag anlegen → prüfen →
  `IN_PRUEFUNG` → `BEWILLIGT` → Historie hat genau 2 Einträge → weiterer Wechsel ergibt 409.
  Zwei weitere Fälle: Rollback bei 422 und Tilgungsplan aus der Datenbank.
- **GitHub-Actions-Workflow** `.github/workflows/ci.yml`: führt `./mvnw -B verify` bei jedem Push und
  Pull Request aus. Dort ist Docker vorhanden, daher laufen dort auch die Integrationstests.
- **`README.md`** mit Architekturdiagramm (Mermaid), Startanleitung, curl-Beispielen, Teststrategie
  und fachlichen Entscheidungen.

### Warum so entschieden
- **Testcontainers statt H2-In-Memory-Datenbank**: H2 verhält sich in Details anders als PostgreSQL
  (Datentypen, SQL-Dialekt). Ein Test gegen H2 kann grün sein, obwohl es in Produktion knallt.
  Mit Testcontainers testen wir gegen dieselbe Datenbank-Version wie in `docker-compose.yml`.
- **`disabledWithoutDocker = true`**: Ohne Docker wird der Test übersprungen statt rot. Wer nur
  schnell die Unit-Tests laufen lassen will, braucht kein Docker. In der CI laufen sie immer.
- **`*Test` vs. `*IT`**: Surefire führt schnelle Unit-Tests in der Phase `test` aus, Failsafe die
  langsamen Integrationstests in `integration-test`/`verify`. So bekommt man schnelles Feedback.
- **`@DynamicPropertySource`**: Der Container bekommt einen zufälligen Port. Diese Methode trägt die
  echte JDBC-URL zur Laufzeit in die Spring-Konfiguration ein.
- **MockMvc im Integrationstest**: Wir testen den echten HTTP-Ablauf inklusive JSON, Validierung,
  Fehlerbehandlung und Transaktionen, ohne einen echten Port öffnen zu müssen.
- **CI mit dem Maven Wrapper**: Die CI baut genau so wie der Entwickler lokal. `cache: maven` spart
  das erneute Herunterladen aller Abhängigkeiten bei jedem Lauf.

### Interviewfragen
1. **„Was ist der Unterschied zwischen Ihren `@WebMvcTest`s und dem Integrationstest?“**
   `@WebMvcTest` lädt nur die Web-Schicht, der Service ist ein Mock. Das ist schnell und testet
   JSON, Validierung und Statuscodes. Der Integrationstest lädt alles bis zur echten Datenbank und
   prüft, dass die Teile zusammenspielen, z. B. dass Status und Audit gemeinsam gespeichert oder
   gemeinsam zurückgerollt werden.
2. **„Warum testen Sie nicht alles als Integrationstest?“**
   Integrationstests sind langsam und zeigen bei einem Fehler schlecht, *wo* er liegt. Die Logik
   (Tilgung, Regeln, Zustandsautomat) teste ich deshalb mit vielen schnellen Unit-Tests und nur den
   Gesamtablauf mit wenigen Integrationstests (Testpyramide).
3. **„Wie stellen Sie sicher, dass niemand kaputten Code in den Hauptzweig bringt?“**
   Die GitHub Action führt bei jedem Push und Pull Request `./mvnw verify` aus, also alle Tests.
   In GitHub kann man zusätzlich eine Branch-Protection-Regel setzen, sodass ein Pull Request nur
   gemergt werden darf, wenn die CI grün ist.

---

## M6 – Optimistic Locking (gleichzeitige Änderungen)

*Erweiterung über die ursprüngliche Spezifikation hinaus, auf eigenen Wunsch.*

### Was gebaut wurde
- **Flyway `V3__antrag_version.sql`**: neue Spalte `version BIGINT NOT NULL DEFAULT 0` in `antrag`.
- **`@Version private long version`** in der Entity `Antrag` (plus Getter, kein Setter).
- **`GlobalExceptionHandler`**: `OptimisticLockingFailureException` → **409 „Gleichzeitige Änderung“**.
- **Tests**: `GleichzeitigeAenderungIT` (zwei Bearbeiter, echter Konflikt gegen PostgreSQL,
  Version zählt hoch) und ein 409-Test in `StatuswechselControllerTest`.

### Das Problem (Lost Update), einfach erklärt
1. Bearbeiterin A öffnet den Antrag: Status `EINGEREICHT`.
2. Bearbeiter B öffnet denselben Antrag, nimmt ihn in Prüfung und speichert: `IN_PRUEFUNG`.
3. A hat noch den alten Stand und zieht den Antrag zurück. Ohne Schutz würde A's Speichern
   B's Änderung einfach überschreiben, und niemand merkt es.

### Wie `@Version` das verhindert
- Beim Laden merkt sich Hibernate die Version (z. B. `0`).
- Beim Speichern schreibt Hibernate:
  `UPDATE antrag SET status = ?, version = 1 WHERE id = ? AND version = 0`
- Hat B inzwischen gespeichert, steht in der Datenbank schon `version = 1`. A's UPDATE trifft
  **0 Zeilen**. Hibernate erkennt das und wirft eine Exception, Spring übersetzt sie in eine
  `ObjectOptimisticLockingFailureException`.
- Die Exception fliegt beim **Commit** von A's Transaktion. Deshalb wird alles darin
  zurückgerollt, auch A's Audit-Eintrag. In der Datenbank steht nur B's Änderung.
- Der `GlobalExceptionHandler` macht daraus 409 mit der Bitte, neu zu laden.

### Warum so entschieden
- **Optimistisch statt pessimistisch**: Optimistisch sperrt nichts und prüft erst beim Speichern.
  Das ist schnell und passt, weil Konflikte am selben Antrag selten sind. Pessimistisch
  (`SELECT ... FOR UPDATE`) sperrt die Zeile beim Lesen, alle anderen müssen warten. Das lohnt
  sich nur, wenn Konflikte häufig sind oder ein Konflikt sehr teuer wäre.
- **409 Conflict**: Die Anfrage war in Ordnung, passt aber nicht mehr zum aktuellen Zustand der
  Ressource. Der Client kann neu laden und es erneut versuchen. 500 wäre falsch, weil der Server
  korrekt funktioniert hat.
- **`DEFAULT 0` in der Migration**: Bestehende Anträge bekommen sofort einen gültigen Startwert.
  So läuft die Migration auch auf einer Datenbank mit Daten (lokal geprüft).
- **Kein Setter für `version`**: Den Wert verwaltet nur Hibernate. Würde man ihn von Hand
  setzen, wäre die Prüfung wertlos.
- **Der Test ohne Threads**: Echte Parallelität mit Threads ist im Test unzuverlässig (mal gewinnt
  der eine, mal der andere). Stattdessen öffnet der Test A's Transaktion, lässt B in einer
  *neuen* Transaktion (`PROPAGATION_REQUIRES_NEW`) komplett durchlaufen und macht dann mit A
  weiter. Das Ergebnis ist bei jedem Lauf gleich.

### Interviewfragen
1. **„Wann genau merkt das System den Konflikt?“**
   Erst beim Schreiben, also wenn Hibernate beim Commit das `UPDATE ... WHERE version = ?`
   ausführt und 0 Zeilen getroffen werden. Vorher weiß niemand, dass es einen Konflikt gibt.
2. **„Was passiert mit dem Audit-Eintrag der gescheiterten Transaktion?“**
   Er wird mit zurückgerollt, weil er in derselben Transaktion geschrieben wurde
   (`Propagation.MANDATORY`). Im Audit-Log steht also nie ein Statuswechsel, der gar nicht
   stattgefunden hat. Das prüft `GleichzeitigeAenderungIT`.
3. **„Schützt das auch, wenn A den Antrag vor einer Stunde im Browser geöffnet hat?“**
   Nur zum Teil. `@Version` schützt Transaktionen, die sich zeitlich überschneiden. Zwischen zwei
   HTTP-Requests schützt hier der Zustandsautomat: Ist der Status inzwischen ein anderer, kann
   der Übergang verboten sein (409). Vollständig wäre es, die Version an den Client zu geben
   (z. B. als `ETag`) und beim Statuswechsel mitzuschicken (`If-Match`). Das wäre die nächste
   Ausbaustufe.

---

## Feinschliff – API-Dokumentation und CI

- **`@OpenAPIDefinition`** an `FoerderkreditApplication`: eigener Titel, Version und Beschreibung in der
  Swagger-UI statt „OpenAPI definition v0“.
- **`@ApiResponse`** an jedem Endpoint: Neben dem Erfolgsfall (200 bzw. 201) sind alle möglichen
  Fehlercodes (400, 404, 409, 422) mit Beschreibung und `application/problem+json` dokumentiert.
  Wer die API nutzt, sieht so ohne Code-Lesen, welche Fehler kommen können.
- **GitHub Actions auf `@v5`**: Die v4-Versionen liefen noch auf dem veralteten Node 20.

**Interviewfrage:** *„Warum dokumentieren Sie Fehlercodes in der OpenAPI-Beschreibung?“*
Die API-Doku ist ein Vertrag mit den Nutzern der Schnittstelle (z. B. ein Frontend-Team). Wenn dort
nur der Erfolgsfall steht, muss jeder selbst herausfinden, was bei Fehlern passiert. Mit dokumentierten
Fehlern und einheitlichem Format (ProblemDetail) kann ein Client gezielt darauf reagieren.

---

## M7 – Fundament: Spring Boot 4, Container, CI-Scans, Modulgrenzen

*Vergleich: Das ist wie ein „Framework-Major-Update“ in .NET (z. B. .NET 6 → 8) oder ein
Wechsel von React 17 auf 18: Die Fachlogik bleibt, aber Pakete und Namen wandern.*

### Was gebaut wurde
- **Ist-Stand gemessen**: `./mvnw verify` vor jeder Änderung: 137 Unit-Tests und 7 Integrationstests, alle grün.
- **`CLAUDE.md`**: die Arbeitsregeln im Repository (Stil, Branches, Tests nie abschwächen, usw.).
- **Spring Boot 3.5.16 → 4.2.1** (springdoc 2.8 → 3.3, Testcontainers 1 → 2).
- **`ModulgrenzenTest`** mit Spring Modulith.
- **`Dockerfile`** (mehrstufig, Nicht-Root) und `.dockerignore`.
- **CI**: CodeQL, gitleaks, Trivy (Abhängigkeiten und Image), Dependency Review, SBOM (CycloneDX).
- **`.devcontainer/`** für GitHub Codespaces.

### Warum Spring Boot 4?
Spring Boot 3.5 bekommt seit dem 30.06.2026 keine kostenlosen Sicherheits-Updates mehr. Wer es
weiter nutzt, bekommt neue Sicherheitslücken in Spring nicht mehr gepatcht. Für ein Banking-Projekt
ist das nicht tragbar. Gewählt wurde die neueste stabile Version aus Maven Central (4.2.1),
und springdoc 3.3.0, weil dessen Parent auf Boot 4.2 aufbaut.

Was bei der Umstellung kaputtging (und warum):
1. **Starter heißen anders**: `spring-boot-starter-web` → `spring-boot-starter-webmvc`;
   Flyway hat einen eigenen Starter. Boot ist jetzt in kleinere Module zerlegt.
2. **Jackson 3**: Das Paket heißt jetzt `tools.jackson` statt `com.fasterxml.jackson`, und
   `getFieldName()` heißt `getPropertyName()`. Betroffen: `GlobalExceptionHandler`.
3. **`PropertyReferenceException`** zog in ein anderes Paket (`org.springframework.data.core`).
4. **Test-Annotationen** (`@WebMvcTest`, `@DataJpaTest`, …) liegen in neuen Paketen und
   brauchen eigene Test-Starter. Es wurden nur Imports geändert, keine Testinhalte.
5. **Testcontainers 2**: Die Artefakte heißen `testcontainers-junit-jupiter` und `testcontainers-postgresql`.

Ein Stolperstein: Nach dem Hochziehen zeigte `mvn verify` seltsame `NoSuchMethod`-Fehler. Ursache
waren noch alte, mit Spring 6 kompilierte Klassen in `target/`. Erst `mvn clean verify` zeigte die
echten Fehler. (Vergleich: wie ein altes `bin/obj`-Verzeichnis in .NET, das man löschen muss.)

### Modulgrenzen mit Spring Modulith
Jedes Unterpaket von `de.gueler.foerderkredit` ist ein Modul. `ApplicationModules.of(...).verify()`
prüft per Test, dass es keine Zyklen gibt und niemand an der öffentlichen Schnittstelle eines
anderen Moduls vorbei greift. Das Ergebnis war grün, das bestätigt das Architekturbild in der
README. (Vergleich: ArchUnit-Regeln in .NET, oder ESLint-Regeln gegen verbotene Imports in TypeScript.)

### Container
- **Mehrstufig**: Stufe 1 baut mit Maven, Stufe 2 enthält nur JRE und JAR. Im fertigen Image sind
  kein Quellcode und kein Maven. Das macht es kleiner und bietet weniger Angriffsfläche.
- **Nicht-Root**: Der Prozess läuft als Benutzer 10001. Bricht jemand in die Anwendung ein,
  hat er keine Root-Rechte im Container.
- **Schichten**: Bibliotheken ändern sich selten, der eigene Code oft. Getrennte Schichten
  sparen Zeit beim erneuten Bauen.

### CI-Scans (was prüft was?)
| Scan | Findet |
|------|--------|
| CodeQL | unsichere Muster im eigenen Code (z. B. SQL-Injection) |
| gitleaks | versehentlich eingecheckte Passwörter oder Schlüssel, auch in alter Historie |
| Trivy (`pom.xml`) | bekannte Sicherheitslücken in Bibliotheken |
| Trivy (Image) | Lücken im Betriebssystem und in Bibliotheken des Images (fand 6 echte Funde im Basis-Image) |
| Dependency Review | neue verwundbare Abhängigkeiten in einem Pull Request |
| SBOM (CycloneDX) | Stückliste: welche Bibliotheken in welcher Version stecken (102 Komponenten) |

### Was beim ersten CI-Lauf schiefging (und was es lehrt)
- **Falsche Action-Version**: Den Tag `trivy-action@0.33.1` gibt es nicht. Ich hatte die Version
  vermutet und aus der Entwicklungsumgebung nicht prüfen können. Lehre: Versionen von
  Sicherheits-Tools immer nachschlagen, nicht raten. Dabei zeigte sich ein Angriff von März 2026:
  Bei dieser Action wurden fast alle Tags auf Schadcode umgebogen. Nur geschützte Releases
  (0.35.0) waren sicher. Daher die Empfehlung, Actions per Commit-Hash festzunageln.
- **Echte Funde im Image**: Der Image-Scan fand 6 Schwachstellen (HIGH) im Basis-Image
  (glibc, shadow, ein ungenutztes Go-Programm `pebble`). Fix: `apt-get upgrade` im Dockerfile und
  `pebble` entfernen. Danach war der Scan grün. Die Java-Bibliotheken selbst hatten 0 Funde.
- **Dependency Review**: scheitert, weil im Repository der "Dependency graph" nicht aktiviert ist.
  Das ist eine Einstellung auf GitHub, kein Code.
- **Lokal nicht baubar**: Docker Hub Rate Limit und fehlender Netzzugang der Container.

### Interviewfragen
1. **„Warum haben Sie Spring Boot aktualisiert?“**
   Boot 3.5 ist seit 30.06.2026 ohne Open-Source-Support, neue Sicherheitslücken würden nicht mehr
   gepatcht. Ein Banking-Backend sollte nur unterstützte Versionen einsetzen.
2. **„Was ging beim Update kaputt?“**
   Starter-Namen, Jackson 3 (neues Paket), ein verschobener Spring-Data-Typ, Test-Annotationen und
   die Testcontainers-Artefakte. Keine Fachlogik, keine Testinhalte.
3. **„Wozu ein Modulith-Test?“**
   Er hält die Paketstruktur ehrlich: Zyklen oder Zugriffe an der Schnittstelle vorbei lassen den
   Build fehlschlagen. So bleibt der Monolith modular, ohne ihn in Microservices zu zerlegen.
4. **„Warum läuft der Container nicht als root?“**
   Least Privilege: Ein Angreifer, der die Anwendung übernimmt, soll im Container möglichst wenig
   dürfen. Die CI prüft das zusätzlich mit `docker inspect`.
5. **„Was ist eine SBOM und wofür braucht man sie?“**
   Eine maschinenlesbare Liste aller Bibliotheken samt Versionen. Wird eine neue Sicherheitslücke
   bekannt, lässt sich damit sofort prüfen, ob und wo man betroffen ist.


---

## M8 – Sicherheit: Anmeldung, Rollen, Mandanten, ETag

*Vergleich: Das ist wie in ASP.NET Core `AddAuthentication().AddJwtBearer()` plus
`[Authorize(Roles = "...")]`, oder in einer TypeScript-API ein Express-Middleware, die das JWT prüft.*

### Was gebaut wurde
- **Keycloak** (läuft in `docker-compose`) meldet Benutzer an und stellt Tokens aus. Der Realm mit
  Demo-Benutzern liegt als Datei in `keycloak/`.
- **Resource Server**: Unser Backend meldet niemanden an. Es bekommt nur ein Token und prüft es.
- **Rollen** (4 Stück) und **Standard „alles verboten“**: Nur was ausdrücklich erlaubt ist, geht.
- **Der Bearbeiter kommt aus dem Token**, nicht mehr aus dem Request.
- **Mandantentrennung**: Ein Berater sieht nur Anträge seiner Hausbank.
- **ETag / If-Match**: Schutz davor, auf einem veralteten Stand zu arbeiten.
- **Sicherheits-Header** (strenge CSP, `no-referrer`, HSTS …).

### Was ist ein JWT und was prüft das Backend?
Ein JWT ist ein Text aus drei Teilen: Kopf, Inhalt („Claims“: wer, welche Rollen, bis wann) und
**Signatur**. Keycloak signiert mit einem privaten Schlüssel. Das Backend holt den öffentlichen
Schlüssel und prüft:
1. **Signatur**: Wurde der Inhalt verändert? Dann passt die Signatur nicht mehr.
2. **Issuer**: Kommt das Token von *unserem* Keycloak?
3. **Audience**: Ist das Token für *diese* API ausgestellt (`foerderkredit-api`)? Sonst könnte man ein
   Token einer anderen Anwendung bei uns benutzen.
4. **Ablauf**: Das Token gilt nur 5 Minuten.
Fehlt eine Prüfung, ist die Tür offen. Darum gibt es zu jeder Prüfung einen Test mit einem absichtlich
gefälschten Token (`JwtValidierungTest`). Sogar `alg=none` (Token ganz ohne Signatur) wird abgelehnt.
(Vergleich: In .NET sind das `ValidateIssuer`, `ValidateAudience`, `ValidateLifetime` in `TokenValidationParameters`.)

### 401, 403 oder 404?
- **401**: Ich weiß nicht, wer du bist (kein/ungültiges Token).
- **403**: Ich weiß, wer du bist, aber du darfst das nicht (falsche Rolle).
- **404 bei fremden Anträgen**: absichtlich *nicht* 403. Sonst könnte ein Angreifer durch Probieren
  herausfinden, welche IDs existieren.

### Warum wird die Reihenfolge der Prüfungen so gewählt?
Im Statuswechsel: erst laden mit Mandantenprüfung (404), dann Rolle (403), dann If-Match (428/412),
dann Zustandsautomat (409). Wer fremde Daten nicht sehen darf, soll auch nichts über deren Zustand erfahren.

### ETag und If-Match in einfachen Worten
Zwei Sachbearbeiter öffnen denselben Antrag. Einer speichert. Der andere hat noch den alten Stand und
würde ohne Schutz blind überschreiben. Der Server gibt beim Lesen einen **ETag** (hier die
Versionsnummer, z. B. `"3"`). Beim Ändern muss der Client ihn als **If-Match** zurückschicken.
- fehlt er: **428** („ich verlange eine Vorbedingung“)
- stimmt er nicht mehr: **412** („Vorbedingung nicht erfüllt“)
Das ist die Web-Version von `rowversion` in EF Core / .NET oder einer `version`-Spalte in TypeScript-ORMs.
Hinter dem ETag steckt `@Version` aus M6, das auch gleichzeitige Transaktionen schützt.

### Stolpersteine
- Spring Security 7 / Boot 4: Das Paket von `DelegatingOAuth2TokenValidator` ist `oauth2.core`.
- Ein Bean-Namenskonflikt `jwtDecoder` im Test: gelöst mit `@Primary` und anderem Namen.
- Der Keycloak-Realm lieferte zuerst keine Rollen im Token: Eigene „Client Scopes“ ersetzen die
  eingebauten. Darum hat der eigene Scope Mapper für Rollen, Benutzername und Audience.
- Ein **Mutationstest** (Sicherheitsregel absichtlich kaputt machen, Tests müssen rot werden) zeigte,
  dass `ZugriffsrechteIT` wirklich etwas prüft: 8 von 45 Tests schlugen erwartungsgemäß fehl.

### 5 Interviewfragen
1. **Was ist der Unterschied zwischen Authentifizierung und Autorisierung?** Wer bist du (Token, 401) –
   was darfst du (Rolle, 403).
2. **Warum prüft man bei einem JWT die Audience?** Damit ein für eine andere API ausgestelltes Token
   hier nicht funktioniert (Token-Weiterverwendung).
3. **Warum liefert ein fremder Antrag 404 statt 403?** Um nicht zu verraten, dass die ID existiert
   (Enumeration verhindern).
4. **Wofür dient If-Match, und was bedeuten 412 und 428?** Schutz vor „Lost Update“ durch veraltete
   Stände; 428 = Header fehlt, 412 = Stand veraltet.
5. **Warum darf der Bearbeiter nicht im Request stehen?** Sonst kann jeder sich als jemand anderes ausgeben;
   der Audit-Eintrag wäre wertlos. Er muss aus dem geprüften Token kommen.

---

## M9 – Bankprozess: Vier-Augen-Prinzip, Förderprogramme, Audit-Kette

*Vergleich: Das Vier-Augen-Prinzip ist wie ein „Pull Request braucht eine andere Person als den Autor“ in
GitHub. Die Audit-Kette ist wie ein `git`-Verlauf: Jeder Commit enthält den Hash des Vorgängers, daher fällt
eine nachträgliche Änderung auf.*

### Was gebaut wurde
- Neuer Status **WARTET_AUF_FREIGABE**. Bewilligt wird nur noch von dort, nicht mehr direkt aus der Prüfung.
- **Vier-Augen-Prinzip**: Wer geprüft hat, darf nicht freigeben, auch mit beiden Rollen.
- **Förderprogramme** (3 erfundene) in der Datenbank. Der Zins kommt aus dem Programm und wird in den Antrag kopiert.
- **Audit-Kette**: laufende Nummer, HMAC, Prüf-Endpoint für den Revisor, Rechtebeschränkung in der Datenbank.

### Vier-Augen-Prinzip einfach erklärt
Zwei getrennte Schritte: *prüfen* (Sachbearbeiter) und *freigeben* (Freigeber). Die Anwendung sieht im
Audit-Log nach, ob der Benutzername schon einen Prüfschritt bei diesem Antrag gemacht hat. Wenn ja: **403**.
Der Name kommt aus dem Token, nicht aus dem Request, deshalb lässt er sich nicht einfach behaupten.
Ein Test mit dem Benutzer `sachbearbeiter-freigeber` (hat beide Rollen) beweist, dass die Rolle allein nicht reicht.

### Warum wird der Zins „eingefroren“?
Im Antrag steht eine **Kopie** des Zinssatzes. Wird das Programm später teurer, bleibt der alte Antrag gleich.
Sonst würde sich ein schon zugesagter Kredit nachträglich verändern. (Vergleich: Preis im Warenkorb gegen Preis
im Katalog; in einer Bestellung speichert man den Preis zum Kaufzeitpunkt.) Der Antragsteller kann den Zins
nicht mehr schicken: Das Feld wird ignoriert.

### Die HMAC-Kette Schritt für Schritt
1. Jeder Eintrag bekommt eine Nummer (1, 2, 3 …) je Antrag.
2. Der HMAC wird aus **allen Feldern + dem HMAC des Vorgängers** berechnet, mit einem geheimen Schlüssel.
3. Ändert jemand einen Eintrag per SQL, stimmt dessen HMAC nicht mehr (er kennt den Schlüssel nicht).
4. Löscht jemand einen Eintrag, fehlt eine Nummer. Fehlt der letzte, passt der Status des Antrags nicht mehr.

*HMAC* heißt: ein Hash mit Passwort. Ohne das Passwort kann niemand einen gültigen Wert erzeugen. Ein normaler
Hash (SHA-256 allein) könnte jeder neu berechnen. Der Schlüssel steht nicht in der Datenbank, sonst hätte ein
Angreifer mit Datenbankzugriff auch den Schlüssel.

Kleines Detail mit großer Wirkung: Beim Zusammenbauen der Eingabe steht vor jedem Feld seine **Länge**. Sonst wären
„Kommentar `a`, Bearbeiter `b|c`“ und „Kommentar `a|b`, Bearbeiter `c`“ dasselbe, und man könnte Inhalte
verschieben, ohne dass der HMAC sich ändert.

### Zwei Schlösser für das Audit-Log
- **Datenbankbenutzer der App** darf nur `SELECT` und `INSERT` (Migration V8). Flyway läuft als Besitzer.
  (Vergleich: In .NET würde man der Connection-String-Identität nur `db_datareader` und Insert-Rechte geben.)
- **Kette** erkennt Änderungen, die trotzdem passieren (z. B. ein Admin mit direktem SQL-Zugriff).

### Gleichzeitig freigeben: was passiert bei 20 Leuten?
Alle schicken denselben `If-Match`. Der Antrag wird **zuerst** geschrieben (Versionsprüfung). Genau einer gewinnt
(200). Alle anderen bekommen 409 oder 412. Erst der Gewinner hängt seinen Eintrag an die Kette, deshalb gibt es
keine doppelte Nummer. Der Test `ParalleleFreigabeIT` startet 20 Threads gleichzeitig; er lief dreimal
hintereinander grün. Die Reihenfolge „erst Antrag, dann Audit“ ist wichtig: Andersherum würde der Verlierer einen `500`
(doppelte Nummer) statt `409` bekommen, weil der Audit-Eintrag vor der Versionsprüfung geschrieben würde.

### Stolpersteine
- Die alten Audit-Zeilen haben keinen HMAC. Die Migration markiert sie mit `vor_kette` und die Prüfung zählt sie nur.
- `antrag` darf `audit` nicht aufrufen (`audit` kennt `antrag` schon). Lösung: ein **Ereignis** (`AntragAngelegtEvent`).
  (Vergleich: ein Domain Event in DDD oder ein `EventEmitter` in TypeScript.)
- Erwartete Zahlen im Tilgungsplan-Test änderten sich, weil der Zins jetzt 2,1 % statt 4 % ist. Ich habe sie
  unabhängig in Python nachgerechnet; dieselbe Rechnung ergibt für 4 % die alten Werte (1104,10 / 23242,34).
- Tests, die nie rot werden, beweisen nichts. Deshalb wurde der Schutz absichtlich entfernt (Rechte `UPDATE`
  und `DELETE` vergeben, HMAC-Vergleich abgeschaltet): Danach wurden 4 Tests rot, wie erwartet.

### 5 Interviewfragen
1. **Was ist das Vier-Augen-Prinzip und wie erzwingt ihr es technisch?** Zwei Schritte, zwei Personen. Die API
   prüft im Audit-Log anhand des Benutzernamens aus dem Token, ob dieselbe Person schon geprüft hat (403).
2. **Warum friert ihr den Zinssatz im Antrag ein?** Damit spätere Änderungen am Programm bestehende Zusagen nicht
   verändern; der Antrag ist ein Vertragsstand.
3. **Was ist der Unterschied zwischen einem Hash und einem HMAC?** HMAC hat einen geheimen Schlüssel. Ohne ihn kann
   niemand gültige Werte berechnen, ein bloßer Hash kann jeder neu bilden.
4. **Wie erkennt ihr das Löschen des letzten Audit-Eintrags?** Die Nummerierung zeigt keine Lücke, aber der letzte
   Eintrag passt nicht mehr zum Status des Antrags. Das ist eine Grenze: Wer Status und Einträge gemeinsam
   zurücksetzt, fällt so nicht auf.
5. **Wie verhindert ihr zwei gleiche laufende Nummern bei Gleichzeitigkeit?** Versionsprüfung des Antrags zuerst
   (nur ein Gewinner schreibt weiter) und `UNIQUE (antrag_id, lfd_nr)` als zweite Sicherung.

---

## M10 – Auszahlung und Skalierung: IBAN, Idempotenz, Outbox, Rate Limit

*Vergleich: Der Idempotency-Key ist wie eine Bestellnummer: Schickt man dieselbe Bestellung zweimal ab, wird sie nur
einmal gebucht. Die Outbox ist wie ein Postausgang-Ordner: Man legt den Brief und die Buchung gleichzeitig ab, und
ein Bote trägt die Briefe später aus (in .NET z. B. ein `BackgroundService`, in TypeScript ein Job-Worker).*

### Was gebaut wurde
- **IBAN verschlüsselt** (AES-256-GCM): in der Datenbank nur Bytes, in der API nur maskiert (`DE89 **** … 30 00`).
- **Idempotency-Key** beim Anlegen (optional) und bei der Auszahlung (Pflicht).
- **Auszahlung per Outbox**: Anfrage legt Auszahlung und Nachricht in *einer* Transaktion an, ein Worker führt aus.
- **Neuer Status AUSGEZAHLT**, den nur der Worker setzt (nie ein Benutzer über `/statuswechsel`).
- **Rate Limiting** (Zähler in PostgreSQL) und **Größenlimits** (Body 413, Header 8 KB).
- **Zwei API-Instanzen** hinter nginx im Compose-Profil `app`.

### Verschlüsselung
GCM verschlüsselt und prüft zugleich, ob jemand die Daten verändert hat. Pro IBAN gibt es einen neuen zufälligen
**Nonce** (12 Byte); den nie wiederverwenden. Die Antrags-ID geht als „zusätzliche Daten“ ein: Kopiert man die
verschlüsselte IBAN in einen anderen Antrag, scheitert die Entschlüsselung. Mit der **Schlüsselversion** kann man später
einen neuen Schlüssel einführen, ohne alte IBANs unlesbar zu machen. Der Schlüssel steht nur in der Umgebung, nie im Repository.

### Wie der Idempotency-Key bei 20 gleichzeitigen Anfragen funktioniert
Alle 20 machen `INSERT … ON CONFLICT DO NOTHING` auf dieselbe Zeile (`PRIMARY KEY`). PostgreSQL lässt eine Anfrage
gewinnen; die anderen **warten**, bis sie committet hat, und lesen dann ihr Ergebnis. Es gibt also keinen Wettlauf in
unserem Java-Code, die Datenbank ist der Schiedsrichter. Scheitert der Gewinner, wird seine Zeile zurückgerollt und der
nächste wird Gewinner. (Vergleich: ein `UNIQUE`-Index in SQL Server mit `IGNORE_DUP_KEY`.)

### Outbox: warum nicht einfach direkt zahlen?
Würde man erst die Datenbank ändern und dann den Zahlungsdienst aufrufen (oder umgekehrt), könnte dazwischen etwas
abstürzen, und beides wäre nicht mehr im Gleichklang. Mit der Outbox wird *nur die Absicht* in derselben Transaktion
gespeichert. Der Worker holt Nachrichten mit `FOR UPDATE SKIP LOCKED` ab: „sperre eine freie Zeile, überspringe die, die
ein anderer gerade bearbeitet“. So können mehrere Instanzen parallel arbeiten, ohne dieselbe Nachricht zu nehmen.
Die Zustellung ist „mindestens einmal“, deshalb muss der Zahlungsdienst gleiche Auszahlungs-IDs idempotent behandeln.
Bei Fehlern wartet der Worker 10 s, 20 s, 40 s, 80 s (Backoff) und gibt nach 5 Versuchen auf (`FEHLER`).

### Stolpersteine
- **Version nach dem Speichern der IBAN:** Das Setzen der IBAN nach dem ersten `save` zählte die Version hoch, die Antwort
  zeigte aber noch die alte. Ergebnis: das erste `If-Match` bekam 412. Fix: nach dem Setzen sofort schreiben (`flush`), dann antworten.
  Aufgefallen durch die neuen Integrationstests, nicht durch Nachdenken.
- **Rate-Limit-Filter ist absichtlich kein Bean:** Sonst hängt Spring Boot ihn zusätzlich vor die Sicherheitskette, wo noch
  niemand angemeldet ist.
- **Modulgrenzen:** `iban`, `idempotenz` und `begrenzung` kennen keine anderen Module; `auszahlung` baut auf `antrag`,
  `audit` und `idempotenz` auf. So gibt es keine Zyklen.
- Pflicht-Variablen in `docker-compose.yml` (`${X:?}`) hätten schon `docker compose up` ohne Profil blockiert; deshalb leere Standardwerte.
- Beim Test mit zwei echten Prozessen fiel das Minutenfenster mitten in den Test: Zähler in zwei Zeilen. Das ist das bekannte
  Verhalten fester Fenster, kein Fehler.

### 5 Interviewfragen
1. **Was bedeutet Idempotenz und wie erreicht ihr sie?** Gleiche Anfrage mehrfach = gleiche Wirkung. Client schickt einen Schlüssel,
   die Datenbank erzwingt per `PRIMARY KEY`, dass nur eine Anfrage ausführt; Wiederholungen bekommen das gespeicherte Ergebnis.
2. **Was ist das Transactional-Outbox-Muster und welches Problem löst es?** Zustandsänderung und Nachricht in einer Transaktion
   speichern, später zustellen. Vermeidet „Datenbank geändert, Nachricht verloren“ (und umgekehrt) ohne verteilte Transaktion.
3. **Wozu `FOR UPDATE SKIP LOCKED`?** Mehrere Worker holen Zeilen ab, ohne zu warten oder dieselbe zu nehmen.
4. **Warum AES-GCM und was ist ein Nonce?** GCM schützt Vertraulichkeit und Unverändertheit. Der Nonce macht gleiche Klartexte
   zu verschiedenen Chiffraten; mit demselben Schlüssel darf er nie doppelt vorkommen.
5. **Warum liegen die Rate-Limit-Zähler in der Datenbank und nicht im Speicher?** Bei mehreren Instanzen gälte sonst das Limit je
   Instanz; mit gemeinsamer Datenbank gilt es für alle. Preis: ein Schreibzugriff pro Anfrage; Alternative wäre Redis oder ein Proxy-Limit.

## M11 – Frontend: React, Anmeldung mit PKCE, CORS

### Was gebaut wurde
Eine Oberfläche in `frontend/` (React + TypeScript + Vite). Sie ruft dieselbe REST-API auf wie `curl`, nur mit einem Token aus
einer echten Anmeldung bei Keycloak. Im Backend kam nur CORS dazu.

### Vergleich zu dem, was du kennst
- **React-Komponenten** sind Funktionen, die HTML (JSX) zurückgeben. Wie Razor Components in Blazor, nur ohne `@code`-Block: Zustand steckt in `useState`.
- **`useLaden`** (eigener Hook) ist wie ein kleiner `HttpClient`-Wrapper mit Ladezustand und Fehler, den jede Seite wiederverwendet.
- **TypeScript-Typen** (`typen.ts`) spiegeln die Java-Records. Zur Laufzeit prüft TypeScript nichts: kommt anderes JSON, merkt man es erst beim Zugriff.
- **Vite** ist der Dev-Server und Bündler (wie `dotnet watch` plus Build in einem). **Vitest** ist das xUnit, **Playwright** steuert einen echten Browser (wie Selenium, aber stabiler).

### PKCE einfach erklärt
Ein Browser-Programm kann kein Geheimnis verstecken, jeder kann den Code lesen. Darum:
1. Der Browser erfindet pro Anmeldung ein Zufallswort (`code_verifier`) und schickt nur dessen SHA-256-Hash (`code_challenge`) zu Keycloak.
2. Nach dem Login kommt der Browser mit einem kurzlebigen `code` zurück.
3. Beim Eintauschen des Codes gegen das Token muss er das Zufallswort selbst zeigen. Keycloak hasht es und vergleicht.
Wer den Code unterwegs abfängt, kennt das Zufallswort nicht und kann nichts damit anfangen. Zusätzlich prüft der `state`, dass die Antwort zu *unserer* Anfrage gehört.
Ich habe PKCE selbst geschrieben (`pkce.ts`, `auth.ts`), damit ich jede Zeile erklären kann; der Test nutzt den Testvektor aus RFC 7636.

### CORS einfach erklärt
Der Browser lässt eine Seite von `localhost:5173` nicht einfach die API auf `localhost:8080` lesen (Same-Origin-Policy). Das Backend muss
mit Headern sagen, welche Herkunft erlaubt ist. Vor Aufrufen mit `Authorization` fragt der Browser zuerst per `OPTIONS` (Preflight), und
der trägt kein Token, darum muss er ohne Anmeldung beantwortet werden. Wichtig: CORS schützt den *Browser des Benutzers*, es ist
**keine** Zugriffskontrolle. `curl` ignoriert es. Deshalb erlauben wir nur bekannte Herkünfte und kein `*`.

### Stolpersteine
- **Token nur im Speicher:** Nach dem Neuladen ist es weg. Keycloak kennt die Sitzung noch und meldet sofort wieder an, aber der Benutzer
  landete dabei immer auf `/`. Fix: Zielpfad vor der Weiterleitung in `sessionStorage` merken, danach wiederherstellen (nur Pfade, die mit
  einem einzelnen `/` beginnen, sonst wäre es eine offene Weiterleitung).
- **Fachregeln im Test:** Der erste Playwright-Lauf scheiterte zweimal an *echten* Regeln des Backends (Laufzeit passt nicht zum Programm, Standort
  nur Niedersachsen). Das Backend hat richtig geantwortet; der Test brauchte gültige Daten.
- **Header-Liste im CORS-Test:** Spring liefert `authorization, if-match, …` klein geschrieben mit Leerzeichen; der Test vergleicht jetzt so.
- **`shadcn` installierte ein falsches Paket (`cn`):** Importe auf `@/lib/utils` umgestellt, Paket wieder entfernt.
- **Umlaute im Token:** Ein JWT ist UTF-8; `atob` allein liefert Bytes. Darum wird erst in UTF-8 dekodiert (Test mit „jörg“).

### 5 Interviewfragen
1. **Warum Authorization Code mit PKCE und nicht der Passwort-Flow?** Die Anwendung sieht das Passwort nie; PKCE ersetzt das fehlende Client-Geheimnis eines Browser-Programms.
2. **Was ist der Unterschied zwischen CORS und Zugriffsschutz?** CORS ist eine Browser-Regel für fremde Herkünfte. Jeder andere Client ignoriert sie. Der Schutz der Daten ist die Token-Prüfung im Backend.
3. **Warum wird das Token nicht in `localStorage` gespeichert?** Jedes Skript auf der Seite (XSS) könnte es lesen. Im Speicher ist es schwerer zu stehlen; Preis: nach dem Neuladen wird neu angemeldet.
4. **Reicht es, Knöpfe nach Rolle auszublenden?** Nein, das ist nur Komfort. Die Prüfung muss im Backend passieren (403), denn die Oberfläche kann man umgehen.
5. **Wie vermeidet die Oberfläche doppelte Auszahlungen?** Sie schickt einen `Idempotency-Key`, der bis zum Erfolg gleich bleibt, und `If-Match` mit der gelesenen Version bei Statuswechseln; das Backend erzwingt beides.

## M12 – Feinschliff: Logs, Metriken, Lasttest

### Korrelations-ID und strukturierte Logs
Ohne ID sind Logzeilen verschiedener Anfragen durcheinander gemischt. Der Filter hängt jeder Anfrage eine ID an den **MDC**
(„Mapped Diagnostic Context“: eine Art Variable pro Thread, die der Logger in jede Zeile schreibt). Vergleich: in .NET ist das
`ILogger.BeginScope(...)` bzw. `Activity`/TraceId, in Node ein `AsyncLocalStorage`. Wichtig: Threads werden wiederverwendet, darum
räumt der Filter im `finally` wieder auf (ein Test prüft das). Strukturierte Logs (JSON) lassen sich nach Feldern durchsuchen statt per Textsuche.
Eine vom Client mitgeschickte ID prüft der Filter, sonst könnte jemand mit `\r\n` falsche Logzeilen erzeugen (Log Injection).

### Metriken und der Management-Port
Actuator liefert Health und Metriken (Micrometer, vergleichbar mit `System.Diagnostics.Metrics` in .NET). Ich habe sie auf einen
eigenen Port gelegt, damit sie nie versehentlich über die öffentliche API erreichbar sind. Dabei fiel auf: Meine Regel „alles verboten“
galt auch dort (401), also kam eine eigene Sicherheitskette nur für Actuator-Endpunkte dazu. Auf Port 8080 trifft sie nie zu.
Zähler: ein `Counter` mit Tag (`ergebnis=ausgezahlt`) ist eine Zahl, die nur hochgezählt wird; Prometheus & Co. rechnen daraus Raten aus.

### Lasttest richtig lesen
- **Durchsatz** = Anfragen pro Sekunde, **Perzentile** (p95/p99) = „95 % der Anfragen waren schneller als …“. Der Mittelwert versteckt Ausreißer.
- Mit **Rate Limit an** sah der Lauf „schneller“ aus (2.106/s), weil fast alles sofort mit 429 abgelehnt wurde. Das ist kein Leistungsgewinn.
  Für die Kapazität zählt der Lauf ohne Limit (929/s, p95 44 ms) – und das nur für diese eine Maschine, auf der auch k6, Datenbank und Keycloak liefen.
- Das Limit zählt pro Minutenfenster; ein 40-Sekunden-Lauf kann zwei Fenster überspannen (darum 720 statt 360 erlaubte Anfragen).

### Stolpersteine
- Erst der Test zeigte, dass der Management-Port ohne eigene Kette 401 lieferte.
- Der erste Screenshot-Lauf scheiterte am Feldnamen `neuerStatus` (ich hatte `zielStatus` angenommen); das Backend meldete es klar im 400-Fehler.
- k6 wollte zuerst eine UUID-Bibliothek aus dem Internet laden. Das habe ich durch eine kleine eigene Funktion ersetzt.

### 5 Interviewfragen
1. **Wozu eine Korrelations-ID?** Alle Logzeilen einer Anfrage finden, auch über Dienste und Instanzen hinweg.
2. **Warum muss der MDC im `finally` geleert werden?** Threads kommen aus einem Pool; sonst erscheint die ID der letzten Anfrage in der nächsten.
3. **Was ist Log Injection und wie schützt man sich?** Eingaben mit Zeilenumbrüchen erzeugen falsche Logzeilen. Eingaben prüfen/ersetzen oder strukturiert (JSON) loggen.
4. **Warum p95 statt Durchschnitt?** Wenige sehr langsame Anfragen verschwinden im Mittelwert, treffen aber echte Benutzer.
5. **Warum liegt Actuator auf einem eigenen Port?** Metriken können Interna verraten; der Port wird nicht veröffentlicht, sodass er nur dem Betrieb zugänglich ist.

## Deployment auf Railway (Demo)

### Was passiert beim Deployen
Railway holt den Code aus GitHub, baut ihn mit dem **Dockerfile** (wie `docker build` bei dir lokal) und startet den Container.
Jeder der vier Dienste hat eigene **Umgebungsvariablen**. Vergleich: wie `appsettings.Production.json`/Secrets in .NET oder `.env` in Node, nur
dass sie nicht im Code stehen. Dienste erreichen sich über ein **privates Netz** (`*.railway.internal`); nur `api`, `keycloak` und `frontend` haben eine öffentliche Adresse.

### Stolpersteine
- **`secret(43, "A-Za-z0-9")` ist kein Bereich:** Railway nimmt die Zeichen wörtlich, also auch das `-`. Mein IBAN-Schlüssel war dadurch kein gültiges Base64
  und die API startete nicht. Die Logs sagten es klar (`ist kein gültiges Base64`). Fix: alle Zeichen ausschreiben. Ein 502 heißt hier: Container läuft nicht oder hört nicht am Port.
- **„SUCCESS“ heißt nur „Container gestartet“:** Erst ein echter Aufruf (und der Playwright-Test) zeigt, ob alles zusammenarbeitet.
- **Vite backt Adressen beim Bauen ein:** `VITE_API_URL` muss vor dem Build feststehen; darum zuerst die Domains erzeugen, dann bauen.
- **Issuer muss exakt stimmen:** Das Token enthält die öffentliche Keycloak-Adresse (`KC_HOSTNAME`), das Backend prüft genau diese. Die Schlüssel (JWKS) holt es dagegen über das private Netz.
- **Bekannte Passwörter gehören nicht ins Netz:** Das Realm-File lokal hat `demo-passwort`. Im Netz ersetzt das Dockerfile es durch eine Variable.

### 5 Interviewfragen
1. **Warum gehören Secrets nicht ins Repository?** Wer Zugriff auf das Repo hat (oder die Historie), hätte sie für immer. Sie kommen aus der Umgebung des Betreibers.
2. **Was ist der Unterschied zwischen privatem und öffentlichem Netz bei Diensten?** Die Datenbank und die Schlüsselabfrage laufen intern; nur was Nutzer brauchen, ist öffentlich.
3. **Warum muss das Backend CORS für die Frontend-Adresse erlauben?** Browser blockieren sonst Aufrufe von einer anderen Herkunft.
4. **Was bedeutet „Dev-Modus“ bei Keycloak und warum nicht für Produktion?** Eingebaute Datenbank, weniger Härtung, Daten weg beim Neustart.
5. **Wie prüfst du, ob ein Deployment wirklich funktioniert?** Nicht nur Status „grün“: Logs lesen und einen echten Ablauf durchspielen (hier Playwright gegen die Live-Adressen).
