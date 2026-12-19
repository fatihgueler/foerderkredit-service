package de.gueler.foerderkredit.idempotenz;

/** Der Idempotency-Key hat ein ungültiges Format (HTTP 400). */
public class UngueltigerIdempotenzSchluesselException extends RuntimeException {

    public UngueltigerIdempotenzSchluesselException() {
        super("Der Idempotency-Key ist ungültig: erlaubt sind 8 bis 100 Zeichen aus Buchstaben, Ziffern und - _ . :");
    }
}
