package de.gueler.foerderkredit.idempotenz;

/** Der Header Idempotency-Key fehlt, ist aber Pflicht (HTTP 428 Precondition Required). */
public class IdempotenzSchluesselFehltException extends RuntimeException {

    public IdempotenzSchluesselFehltException() {
        super("Der Header Idempotency-Key fehlt. Bitte eine zufällige, einmalige ID (z. B. eine UUID) mitschicken; "
                + "bei einer Wiederholung derselben Anfrage dieselbe ID verwenden.");
    }
}
