package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.antrag.AntragStatus;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Berechnet den HMAC-SHA-256 eines Audit-Eintrags. Eingang sind ALLE Felder des Eintrags plus der HMAC
 * des Vorgängers; so hängt jeder Eintrag am vorherigen (eine Kette, wie bei einer Blockchain).
 *
 * <p>Der Schlüssel kommt aus der Konfiguration ({@code AUDIT_HMAC_SCHLUESSEL}), nie aus der Datenbank.
 * Wer nur die Datenbank verändern kann, kann daher keine gültigen HMACs berechnen.
 */
@Component
public class AuditHmac {

    /** "Vorgänger" des ersten Eintrags einer Kette. */
    static final String ANFANG = "ANFANG";

    private static final String ALGORITHMUS = "HmacSHA256";
    private static final int MINDESTLAENGE = 32;

    private final byte[] schluessel;

    public AuditHmac(@Value("${foerderkredit.audit.hmac-schluessel}") String schluessel) {
        if (schluessel == null || schluessel.length() < MINDESTLAENGE) {
            throw new IllegalStateException("foerderkredit.audit.hmac-schluessel (AUDIT_HMAC_SCHLUESSEL) muss "
                    + "mindestens " + MINDESTLAENGE + " Zeichen lang sein, z. B. erzeugt mit: openssl rand -base64 48");
        }
        this.schluessel = schluessel.getBytes(StandardCharsets.UTF_8);
    }

    public String berechne(UUID antragId, int lfdNr, AntragStatus von, AntragStatus nach, String kommentar,
                           String bearbeiter, Instant zeitpunkt, String vorherHmac) {
        try {
            Mac mac = Mac.getInstance(ALGORITHMUS);
            mac.init(new SecretKeySpec(schluessel, ALGORITHMUS));
            mac.update(kodiere("v1", antragId, lfdNr, von, nach, kommentar, bearbeiter, zeitpunkt, vorherHmac));
            return HexFormat.of().formatHex(mac.doFinal());
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC konnte nicht berechnet werden", e);
        }
    }

    /** Zeitkonstanter Vergleich, damit die Antwortzeit nichts über den erwarteten Wert verrät. */
    public boolean gleich(String erwartet, String gespeichert) {
        if (gespeichert == null) {
            return false;
        }
        return MessageDigest.isEqual(erwartet.getBytes(StandardCharsets.UTF_8),
                gespeichert.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Eindeutige Kodierung: jedes Feld mit seiner Länge davor. Ohne Längen könnte man Felder
     * verschieben (Kommentar "a|b" und Bearbeiter "c" gegen Kommentar "a" und Bearbeiter "b|c"),
     * ohne dass sich der HMAC ändert. {@code null} (-1) und Leerstring (0) bleiben unterscheidbar.
     */
    private static byte[] kodiere(Object... felder) {
        StringBuilder text = new StringBuilder();
        for (Object feld : felder) {
            if (feld == null) {
                text.append("-1:");
            } else {
                String wert = feld.toString();
                text.append(wert.getBytes(StandardCharsets.UTF_8).length).append(':').append(wert);
            }
            text.append('\n');
        }
        return text.toString().getBytes(StandardCharsets.UTF_8);
    }
}
