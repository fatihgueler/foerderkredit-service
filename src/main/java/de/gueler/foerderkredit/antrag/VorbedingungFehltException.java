package de.gueler.foerderkredit.antrag;

/** Der If-Match-Header fehlt (HTTP 428 Precondition Required). */
public class VorbedingungFehltException extends RuntimeException {

    public VorbedingungFehltException() {
        super("Der Header If-Match mit dem ETag des Antrags fehlt. Bitte den Antrag zuerst lesen "
                + "und das ETag aus der Antwort mitschicken.");
    }
}
