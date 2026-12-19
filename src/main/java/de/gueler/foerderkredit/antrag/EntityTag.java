package de.gueler.foerderkredit.antrag;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ETag und If-Match für Anträge. Das ETag IST die Versionsnummer ({@code @Version}) des Antrags,
 * in Anführungszeichen, z. B. {@code "3"}.
 *
 * <p>Ablauf: Der Client liest den Antrag und merkt sich das ETag. Beim Ändern schickt er es als
 * {@code If-Match} zurück. Hat inzwischen jemand anderes geändert, passt die Version nicht mehr
 * (412 Precondition Failed). Das schützt auch dann, wenn zwischen Lesen und Ändern Stunden liegen,
 * anders als {@code @Version} allein, das nur gleichzeitige Transaktionen erkennt.
 */
public final class EntityTag {

    // Nur starke ETags der Form "123". Weder W/"123" (schwach) noch * (beliebig) sind erlaubt,
    // weil bei einer Änderung genau EINE bekannte Version gemeint sein muss.
    private static final Pattern STARKES_ETAG = Pattern.compile("^\"(\\d{1,18})\"$");

    private EntityTag() {
    }

    /** Das ETag für einen Antrag in dieser Version (ohne Anführungszeichen, die ergänzt Spring). */
    public static String fuer(long version) {
        return Long.toString(version);
    }

    /**
     * Prüft den If-Match-Header gegen die aktuelle Version.
     *
     * @throws VorbedingungFehltException      Header fehlt (428)
     * @throws UngueltigerIfMatchException     Header hat kein gültiges Format (400)
     * @throws VeralteteVersionException       Version passt nicht mehr (412)
     */
    public static void pruefe(String ifMatch, long aktuelleVersion) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new VorbedingungFehltException();
        }
        Matcher treffer = STARKES_ETAG.matcher(ifMatch.trim());
        if (!treffer.matches()) {
            throw new UngueltigerIfMatchException(ifMatch);
        }
        long erwartet = Long.parseLong(treffer.group(1));
        if (erwartet != aktuelleVersion) {
            throw new VeralteteVersionException(erwartet, aktuelleVersion);
        }
    }
}
