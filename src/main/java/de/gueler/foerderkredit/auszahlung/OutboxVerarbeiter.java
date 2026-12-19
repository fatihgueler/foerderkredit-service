package de.gueler.foerderkredit.auszahlung;

import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.antrag.AuszahlungsDaten;
import de.gueler.foerderkredit.audit.AuditService;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Holt fällige Nachrichten aus der Outbox ab und führt die Auszahlung aus.
 *
 * <p><b>Ein Durchlauf</b> ({@link #verarbeiteNaechste()}): In einer Transaktion wird EINE fällige Nachricht mit
 * {@code FOR UPDATE SKIP LOCKED} gesperrt. {@code SKIP LOCKED} heißt: Hat eine andere Instanz die Zeile schon
 * gesperrt, überspringt man sie, statt zu warten. So arbeiten beliebig viele Worker (auch auf mehreren
 * Servern) zusammen, ohne dieselbe Nachricht zweimal zu nehmen. Dann: Zahlungsdienst aufrufen, Antrag auf
 * AUSGEZAHLT setzen, Audit-Eintrag schreiben, Nachricht auf VERARBEITET setzen. Alles ein Commit.
 *
 * <p><b>Fehler</b>: Scheitert etwas, wird die Transaktion zurückgerollt und der Fehlversuch in einer neuen
 * Transaktion gezählt. Die Wartezeit bis zum nächsten Versuch verdoppelt sich (Backoff). Nach
 * {@code maxVersuche} Versuchen steht die Nachricht auf FEHLER, die Auszahlung auf FEHLGESCHLAGEN; der
 * Antrag bleibt BEWILLIGT.
 *
 * <p><b>Mindestens einmal</b>: Stürzt der Worker nach der Zahlung, aber vor dem Commit ab, wird die Nachricht
 * erneut abgeholt. Deshalb muss der {@link Zahlungsdienst} idempotent sein (gleiche Auszahlungs-ID).
 */
@Component
@EnableConfigurationProperties(AuszahlungEinstellungen.class)
public class OutboxVerarbeiter {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxVerarbeiter.class);
    static final String SYSTEM_BEARBEITER = "system-auszahlung";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final TransactionTemplate neueTx;
    private final AntragService antragService;
    private final AuditService auditService;
    private final Zahlungsdienst zahlungsdienst;
    private final AuszahlungEinstellungen einstellungen;
    private final MeterRegistry metriken;

    public OutboxVerarbeiter(JdbcTemplate jdbc, PlatformTransactionManager txManager, AntragService antragService,
                             AuditService auditService, Zahlungsdienst zahlungsdienst,
                             AuszahlungEinstellungen einstellungen, MeterRegistry metriken) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(txManager);
        this.neueTx = new TransactionTemplate(txManager);
        this.neueTx.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        this.antragService = antragService;
        this.auditService = auditService;
        this.zahlungsdienst = zahlungsdienst;
        this.einstellungen = einstellungen;
        this.metriken = metriken;
    }

    private void zaehle(String ergebnis) {
        metriken.counter("foerderkredit.auszahlung.verarbeitet", "ergebnis", ergebnis).increment();
    }

    /** Verarbeitet alle gerade fälligen Nachrichten. @return wie viele Nachrichten bearbeitet wurden */
    public int verarbeiteAlleFaelligen() {
        int anzahl = 0;
        while (verarbeiteNaechste()) {
            anzahl++;
        }
        return anzahl;
    }

    /** @return {@code true}, wenn eine Nachricht bearbeitet wurde (egal ob erfolgreich), {@code false} wenn keine fällig ist */
    public boolean verarbeiteNaechste() {
        UUID[] gesperrt = new UUID[1];
        try {
            Boolean bearbeitet = tx.execute(status -> {
                var zeilen = jdbc.queryForList("""
                        SELECT id, auszahlung_id FROM outbox_nachricht
                        WHERE status = 'OFFEN' AND naechster_versuch <= ?
                        ORDER BY naechster_versuch, erstellt_am
                        LIMIT 1 FOR UPDATE SKIP LOCKED""", Timestamp.from(Instant.now()));
                if (zeilen.isEmpty()) {
                    return false;
                }
                Map<String, Object> zeile = zeilen.get(0);
                UUID nachrichtId = (UUID) zeile.get("id");
                gesperrt[0] = nachrichtId;
                fuehreAus(nachrichtId, (UUID) zeile.get("auszahlung_id"));
                return true;
            });
            return Boolean.TRUE.equals(bearbeitet);
        } catch (RuntimeException e) {
            if (gesperrt[0] == null) {
                throw e; // Fehler schon beim Suchen (z. B. Datenbank nicht erreichbar): nicht schlucken
            }
            verbucheFehlversuch(gesperrt[0], e);
            return true;
        }
    }

    private void fuehreAus(UUID nachrichtId, UUID auszahlungId) {
        Map<String, Object> auszahlung = jdbc.queryForMap(
                "SELECT antrag_id, betrag FROM auszahlung WHERE id = ? FOR UPDATE", auszahlungId);
        UUID antragId = (UUID) auszahlung.get("antrag_id");
        AuszahlungsDaten daten = antragService.auszahlungsdaten(antragId);
        if (daten.iban() == null) {
            throw new IllegalStateException("Keine IBAN beim Antrag");
        }
        // Der Zahlungsdienst ist "draußen": Er ist nicht Teil unserer Transaktion und muss idempotent sein.
        Zahlungsdienst.Zahlungsergebnis ergebnis =
                zahlungsdienst.zahle(auszahlungId, daten.iban(), (BigDecimal) auszahlung.get("betrag"));

        // Erst den Antrag ändern (Versionsprüfung), dann den Audit-Eintrag anhängen (wie im Workflow).
        antragService.markiereAlsAusgezahlt(antragId);
        auditService.protokolliere(antragId, AntragStatus.BEWILLIGT, AntragStatus.AUSGEZAHLT,
                "Auszahlung ausgeführt, Referenz " + ergebnis.referenz(), SYSTEM_BEARBEITER);
        Timestamp jetzt = Timestamp.from(Instant.now());
        jdbc.update("UPDATE auszahlung SET status = 'AUSGEZAHLT', abgeschlossen_am = ?, zahlungsreferenz = ? WHERE id = ?",
                jetzt, ergebnis.referenz(), auszahlungId);
        jdbc.update("UPDATE outbox_nachricht SET status = 'VERARBEITET', versuche = versuche + 1, "
                + "verarbeitet_am = ?, letzter_fehler = NULL WHERE id = ?", jetzt, nachrichtId);
        zaehle("ausgezahlt");
        LOG.info("Auszahlung {} ausgeführt (Antrag {})", auszahlungId, antragId);
    }

    /** Zählt einen Fehlversuch in einer NEUEN Transaktion (die Arbeitstransaktion wurde zurückgerollt). */
    private void verbucheFehlversuch(UUID nachrichtId, RuntimeException fehler) {
        // Keine Details von unerwarteten Fehlern speichern: Sie könnten Daten enthalten.
        String meldung = fehler instanceof Zahlungsdienst.ZahlungsdienstException
                ? fehler.getMessage() : "Interner Fehler: " + fehler.getClass().getSimpleName();
        neueTx.executeWithoutResult(status -> {
            var zeilen = jdbc.queryForList(
                    "SELECT auszahlung_id, versuche FROM outbox_nachricht WHERE id = ? AND status = 'OFFEN' FOR UPDATE",
                    nachrichtId);
            if (zeilen.isEmpty()) {
                return; // inzwischen von jemand anderem erledigt
            }
            UUID auszahlungId = (UUID) zeilen.get(0).get("auszahlung_id");
            int versuche = ((Number) zeilen.get(0).get("versuche")).intValue() + 1;
            if (versuche >= einstellungen.maxVersuche()) {
                jdbc.update("UPDATE outbox_nachricht SET status = 'FEHLER', versuche = ?, letzter_fehler = ? WHERE id = ?",
                        versuche, meldung, nachrichtId);
                jdbc.update("UPDATE auszahlung SET status = 'FEHLGESCHLAGEN', abgeschlossen_am = ? WHERE id = ?",
                        Timestamp.from(Instant.now()), auszahlungId);
                UUID antragId = jdbc.queryForObject("SELECT antrag_id FROM auszahlung WHERE id = ?", UUID.class, auszahlungId);
                auditService.protokolliere(antragId, AntragStatus.BEWILLIGT, AntragStatus.BEWILLIGT,
                        "Auszahlung fehlgeschlagen nach " + versuche + " Versuchen (" + auszahlungId + ")", SYSTEM_BEARBEITER);
                zaehle("endgueltig_fehlgeschlagen");
                LOG.error("Auszahlung {} endgültig fehlgeschlagen nach {} Versuchen: {}", auszahlungId, versuche, meldung);
            } else {
                Instant naechster = Instant.now().plus(einstellungen.wartezeitNachVersuch(versuche));
                jdbc.update("UPDATE outbox_nachricht SET versuche = ?, naechster_versuch = ?, letzter_fehler = ? WHERE id = ?",
                        versuche, Timestamp.from(naechster), meldung, nachrichtId);
                zaehle("wiederholt");
                LOG.warn("Auszahlung {} Versuch {} fehlgeschlagen ({}), nächster Versuch {}",
                        auszahlungId, versuche, meldung, naechster);
            }
        });
    }
}
