package de.gueler.foerderkredit.iban;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Prüft, maskiert, ver- und entschlüsselt IBANs.
 *
 * <p>Verschlüsselung: AES-256-GCM. GCM verschlüsselt UND schützt gegen Veränderung (Auth-Tag).
 * Pro Verschlüsselung wird ein neuer zufälliger 12-Byte-Nonce erzeugt (nie wiederverwenden!).
 * Gespeichert wird {@code nonce || ciphertext+tag}. Als "zusätzlich authentifizierte Daten" (AAD) dient
 * die Antrags-ID: kopiert jemand die verschlüsselte IBAN in einen anderen Antrag, schlägt die
 * Entschlüsselung fehl.
 */
@Component
@EnableConfigurationProperties(IbanEinstellungen.class)
public class IbanSchutz {

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int SCHLUESSEL_BYTES = 32;

    private final SecureRandom zufall = new SecureRandom();
    private final Map<Integer, SecretKey> schluessel = new HashMap<>();
    private final int aktuelleVersion;

    public IbanSchutz(IbanEinstellungen einstellungen) {
        einstellungen.schluessel().forEach((version, base64) -> {
            if (base64 == null || base64.isBlank()) {
                return; // nicht gesetzte Schlüsselversion (z. B. IBAN_SCHLUESSEL_2 ohne Rotation)
            }
            byte[] roh;
            try {
                roh = Base64.getDecoder().decode(base64.trim());
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("IBAN-Schlüssel Version " + version + " ist kein gültiges Base64.");
            }
            if (roh.length != SCHLUESSEL_BYTES) {
                throw new IllegalStateException("IBAN-Schlüssel Version " + version + " muss genau "
                        + SCHLUESSEL_BYTES + " Byte (256 Bit) lang sein, z. B. erzeugt mit: openssl rand -base64 32");
            }
            schluessel.put(version, new SecretKeySpec(roh, "AES"));
        });
        if (!schluessel.containsKey(einstellungen.aktuelleVersion())) {
            throw new IllegalStateException("Kein IBAN-Schlüssel für die aktuelle Version "
                    + einstellungen.aktuelleVersion() + " konfiguriert (foerderkredit.iban.schluessel.<version>, "
                    + "z. B. IBAN_SCHLUESSEL_1).");
        }
        this.aktuelleVersion = einstellungen.aktuelleVersion();
    }

    /** Ergebnis der Verschlüsselung: was in die Datenbank kommt. */
    public record Verschluesselt(byte[] daten, int schluesselVersion, String maske) {
        @Override
        public String toString() {
            return "Verschluesselt[maske=" + maske + ", version=" + schluesselVersion + "]";
        }
    }

    public Verschluesselt verschluessele(String iban, UUID antragId) {
        String normal = normalisiere(iban);
        byte[] nonce = new byte[NONCE_BYTES];
        zufall.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, schluessel.get(aktuelleVersion), new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(antragId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] chiffre = cipher.doFinal(normal.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] ergebnis = new byte[NONCE_BYTES + chiffre.length];
            System.arraycopy(nonce, 0, ergebnis, 0, NONCE_BYTES);
            System.arraycopy(chiffre, 0, ergebnis, NONCE_BYTES, chiffre.length);
            return new Verschluesselt(ergebnis, aktuelleVersion, maskiere(normal));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("IBAN konnte nicht verschlüsselt werden", e);
        }
    }

    public String entschluessele(byte[] daten, int schluesselVersion, UUID antragId) {
        SecretKey key = schluessel.get(schluesselVersion);
        if (key == null) {
            throw new IllegalStateException("Kein Schlüssel für IBAN-Schlüsselversion " + schluesselVersion);
        }
        if (daten == null || daten.length <= NONCE_BYTES) {
            throw new IllegalStateException("Verschlüsselte IBAN ist zu kurz");
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key,
                    new GCMParameterSpec(TAG_BITS, Arrays.copyOfRange(daten, 0, NONCE_BYTES)));
            cipher.updateAAD(antragId.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] klar = cipher.doFinal(daten, NONCE_BYTES, daten.length - NONCE_BYTES);
            return new String(klar, java.nio.charset.StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            // Absichtlich ohne Details: falscher Schlüssel, falsche Antrags-ID oder verändert sehen gleich aus.
            throw new IllegalStateException("IBAN konnte nicht entschlüsselt werden (Daten verändert oder falscher Schlüssel)");
        }
    }

    /**
     * Fingerabdruck einer IBAN (HMAC-SHA-256 mit dem aktuellen Schlüssel), z. B. um zu erkennen, ob zwei
     * Anfragen dieselbe IBAN enthalten, ohne die IBAN selbst zu speichern. Ohne den Schlüssel nicht
     * umkehrbar oder per Durchprobieren erratbar.
     */
    public String fingerabdruck(String iban) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(schluessel.get(aktuelleVersion).getEncoded(), "HmacSHA256"));
            mac.update("iban-fingerabdruck-v1:".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(
                    mac.doFinal(normalisiere(iban).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Fingerabdruck konnte nicht berechnet werden", e);
        }
    }

    /** Entfernt Leerzeichen und macht Großbuchstaben. */
    public static String normalisiere(String iban) {
        return iban == null ? "" : iban.replace(" ", "").toUpperCase(Locale.ROOT);
    }

    /** Formal gültig: 15 bis 34 Zeichen, Länderkürzel, Prüfziffern, Modulo-97-Prüfung. */
    public static boolean istGueltig(String iban) {
        String n = normalisiere(iban);
        if (!n.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")) {
            return false;
        }
        if (n.startsWith("DE") && n.length() != 22) {
            return false;
        }
        String umgestellt = n.substring(4) + n.substring(0, 4);
        StringBuilder zahl = new StringBuilder();
        for (char c : umgestellt.toCharArray()) {
            zahl.append(Character.digit(c, 36));
        }
        return new BigInteger(zahl.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
    }

    /**
     * Zeigt nur die ersten und letzten 4 Zeichen, gruppiert wie eine IBAN (4er-Gruppen von vorn):
     * {@code DE89 **** **** **** **30 00}.
     */
    public static String maskiere(String iban) {
        String n = normalisiere(iban);
        if (n.length() < 9) {
            return "****";
        }
        String mitte = "*".repeat(n.length() - 8);
        String roh = n.substring(0, 4) + mitte + n.substring(n.length() - 4);
        StringBuilder gruppiert = new StringBuilder();
        for (int i = 0; i < roh.length(); i += 4) {
            if (i > 0) {
                gruppiert.append(' ');
            }
            gruppiert.append(roh, i, Math.min(i + 4, roh.length()));
        }
        return gruppiert.toString();
    }
}
