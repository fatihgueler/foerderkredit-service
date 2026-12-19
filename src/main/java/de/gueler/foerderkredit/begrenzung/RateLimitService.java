package de.gueler.foerderkredit.begrenzung;

import java.sql.Timestamp;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Zählt Anfragen je Schlüssel und Zeitfenster in PostgreSQL ("festes Fenster": z. B. 60 Anfragen pro Minute,
 * die Zählung beginnt mit jeder vollen Minute neu).
 *
 * <p>Das Hochzählen ist EIN Statement ({@code INSERT ... ON CONFLICT DO UPDATE ... RETURNING}). Es ist
 * atomar: Auch viele gleichzeitige Anfragen (und mehrere API-Instanzen) zählen nichts doppelt oder verlieren
 * nichts.
 *
 * <p><b>Bewusste Entscheidung:</b> Ist die Datenbank für den Zähler nicht erreichbar, lässt der Filter die
 * Anfrage durch ("fail open") und schreibt eine Warnung. Ein Ausfall des Zählers soll nicht die ganze API
 * lahmlegen; ohne Datenbank scheitern die Anfragen ohnehin an der eigentlichen Arbeit.
 */
@Service
@EnableConfigurationProperties(BegrenzungsEinstellungen.class)
public class RateLimitService {

    private static final Logger LOG = LoggerFactory.getLogger(RateLimitService.class);

    private final JdbcTemplate jdbc;
    private final BegrenzungsEinstellungen einstellungen;

    public RateLimitService(JdbcTemplate jdbc, BegrenzungsEinstellungen einstellungen) {
        this.jdbc = jdbc;
        this.einstellungen = einstellungen;
    }

    /** Ergebnis einer Prüfung: erlaubt oder nicht, und wie lange bis das Fenster zu Ende ist. */
    public record Entscheidung(boolean erlaubt, long sekundenBisZurueckgesetzt) {
    }

    public Entscheidung pruefe(String schluessel, int limit) {
        long fensterSekunden = Math.max(1, einstellungen.fenster().toSeconds());
        long jetzt = Instant.now().getEpochSecond();
        long start = jetzt - (jetzt % fensterSekunden);
        long rest = Math.max(1, start + fensterSekunden - jetzt);
        try {
            Integer anzahl = jdbc.queryForObject("""
                    INSERT INTO ratelimit_zaehler (schluessel, fenster_start, anzahl)
                    VALUES (?, ?, 1)
                    ON CONFLICT (schluessel, fenster_start) DO UPDATE SET anzahl = ratelimit_zaehler.anzahl + 1
                    RETURNING anzahl""", Integer.class, schluessel, Timestamp.from(Instant.ofEpochSecond(start)));
            return new Entscheidung(anzahl != null && anzahl <= limit, rest);
        } catch (RuntimeException e) {
            LOG.warn("Rate-Limit-Zähler nicht verfügbar, Anfrage wird durchgelassen: {}", e.getClass().getSimpleName());
            return new Entscheidung(true, rest);
        }
    }

    /** Löscht Zähler vergangener Fenster, damit die Tabelle nicht wächst. */
    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT10M")
    public void raeumeAuf() {
        try {
            Instant grenze = Instant.now().minus(einstellungen.fenster().multipliedBy(2)).minusSeconds(60);
            int geloescht = jdbc.update("DELETE FROM ratelimit_zaehler WHERE fenster_start < ?", Timestamp.from(grenze));
            if (geloescht > 0) {
                LOG.debug("{} alte Rate-Limit-Zähler gelöscht", geloescht);
            }
        } catch (RuntimeException e) {
            LOG.warn("Aufräumen der Rate-Limit-Zähler fehlgeschlagen: {}", e.getClass().getSimpleName());
        }
    }
}
