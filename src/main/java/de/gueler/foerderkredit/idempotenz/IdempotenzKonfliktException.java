package de.gueler.foerderkredit.idempotenz;

/** Derselbe Idempotency-Key wurde mit einer anderen Anfrage benutzt (HTTP 422). */
public class IdempotenzKonfliktException extends RuntimeException {

    public IdempotenzKonfliktException() {
        super("Dieser Idempotency-Key wurde bereits mit einer anderen Anfrage verwendet. "
                + "Für eine neue Anfrage bitte einen neuen Schlüssel erzeugen.");
    }
}
