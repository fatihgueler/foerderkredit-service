package de.gueler.foerderkredit.antrag;

/** Der If-Match-Header hat kein gültiges Format (HTTP 400). Erlaubt ist z. B. {@code "3"}. */
public class UngueltigerIfMatchException extends RuntimeException {

    public UngueltigerIfMatchException(String wert) {
        super("Der Header If-Match ist ungültig. Erwartet wird das ETag in Anführungszeichen, z. B. \"3\".");
    }
}
