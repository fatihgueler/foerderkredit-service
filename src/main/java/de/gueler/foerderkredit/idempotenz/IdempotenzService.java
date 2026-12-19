package de.gueler.foerderkredit.idempotenz;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotency-Key: dieselbe Anfrage mit demselben Schlüssel wird nur EINMAL ausgeführt.
 *
 * <p>Ablauf (alles in der Transaktion der eigentlichen Änderung):
 * <ol>
 *   <li>{@link #reserviere}: {@code INSERT ... ON CONFLICT DO NOTHING}. Hat die Zeile gerade uns gehört
 *       (1 Zeile eingefügt), führt der Aufrufer die Änderung aus und ruft {@link #schliesseAb} auf.</li>
 *   <li>Gab es den Schlüssel schon, liefert {@code reserviere} die gespeicherte Ergebnis-ID zurück
 *       (Wiederholung). Läuft die erste Anfrage noch, wartet der INSERT in der Datenbank, bis sie
 *       committet; so kann es auch bei 20 gleichzeitigen Anfragen nur einen Gewinner geben.</li>
 *   <li>Rollt der Gewinner zurück (Fehler), verschwindet auch seine Zeile, und der nächste wartende
 *       Aufruf wird zum neuen Gewinner.</li>
 * </ol>
 * Der Schlüssel gilt je angemeldetem Benutzer und Operation (zwei Benutzer können denselben Schlüssel
 * verwenden, ohne sich zu stören).
 */
@Service
public class IdempotenzService {

    /** Erlaubt sind 8 bis 100 Zeichen aus Buchstaben, Ziffern und {@code - _ . :} (z. B. eine UUID). */
    private static final Pattern GUELTIG = Pattern.compile("[A-Za-z0-9._:-]{8,100}");

    private final JdbcTemplate jdbc;

    public IdempotenzService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Prüft den Header-Wert.
     *
     * @param pflicht {@code true}: Fehlt der Schlüssel, ist das ein Fehler (428)
     * @return der Schlüssel oder leer, wenn er optional ist und fehlt
     */
    public Optional<String> pruefeSchluessel(String headerWert, boolean pflicht) {
        if (headerWert == null || headerWert.isBlank()) {
            if (pflicht) {
                throw new IdempotenzSchluesselFehltException();
            }
            return Optional.empty();
        }
        String wert = headerWert.trim();
        if (!GUELTIG.matcher(wert).matches()) {
            throw new UngueltigerIdempotenzSchluesselException();
        }
        return Optional.of(wert);
    }

    /** Ergebnis von {@link #reserviere}: entweder wir führen aus, oder es gibt schon ein Ergebnis. */
    public record Reservierung(boolean neu, UUID vorhandeneErgebnisId) {
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Reservierung reserviere(String kennung, String operation, String schluessel, String anfrageInhalt) {
        String hash = sha256(anfrageInhalt);
        int eingefuegt = jdbc.update("""
                INSERT INTO idempotenz_eintrag (kennung, operation, schluessel, anfrage_hash, erstellt_am)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT DO NOTHING""",
                kennung, operation, schluessel, hash, java.sql.Timestamp.from(Instant.now()));
        if (eingefuegt == 1) {
            return new Reservierung(true, null);
        }
        // Der Konflikt tritt erst auf, wenn die andere Transaktion committet hat; die Zeile ist also sichtbar.
        var zeile = jdbc.queryForMap("""
                SELECT anfrage_hash, ergebnis_id FROM idempotenz_eintrag
                WHERE kennung = ? AND operation = ? AND schluessel = ?""", kennung, operation, schluessel);
        if (!hash.equals(zeile.get("anfrage_hash"))) {
            throw new IdempotenzKonfliktException();
        }
        return new Reservierung(false, (UUID) zeile.get("ergebnis_id"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void schliesseAb(String kennung, String operation, String schluessel, UUID ergebnisId) {
        jdbc.update("""
                UPDATE idempotenz_eintrag SET ergebnis_id = ?
                WHERE kennung = ? AND operation = ? AND schluessel = ?""", ergebnisId, kennung, operation, schluessel);
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
