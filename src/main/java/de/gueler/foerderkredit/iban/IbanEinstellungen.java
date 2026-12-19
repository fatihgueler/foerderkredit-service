package de.gueler.foerderkredit.iban;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Schlüssel für die IBAN-Verschlüsselung (AES-256). Jeder Schlüssel hat eine Versionsnummer, die
 * mit jeder verschlüsselten IBAN gespeichert wird. So kann man später einen neuen Schlüssel
 * einführen (Rotation), ohne alte IBANs unlesbar zu machen.
 *
 * @param aktuelleVersion Version, mit der neu verschlüsselt wird
 * @param schluessel      Version -> Base64-kodierter 32-Byte-Schlüssel (aus Umgebungsvariablen, nie im Repository)
 */
@ConfigurationProperties("foerderkredit.iban")
public record IbanEinstellungen(int aktuelleVersion, Map<Integer, String> schluessel) {

    public IbanEinstellungen {
        schluessel = schluessel == null ? Map.of() : Map.copyOf(schluessel);
    }

    /** Verhindert, dass ein Schlüssel versehentlich im Log oder in einem Fehler landet. */
    @Override
    public String toString() {
        return "IbanEinstellungen[aktuelleVersion=" + aktuelleVersion + ", schluessel=<" + schluessel.size()
                + " versteckt>]";
    }
}
