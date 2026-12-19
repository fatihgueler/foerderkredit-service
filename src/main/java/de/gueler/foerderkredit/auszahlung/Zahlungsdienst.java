package de.gueler.foerderkredit.auszahlung;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Schnittstelle zum (hier nur simulierten) Zahlungsdienst der Förderbank.
 *
 * <p>Wichtig: Der Aufruf muss <em>idempotent</em> sein. Die Outbox liefert "mindestens einmal" aus:
 * Bricht der Worker nach der Zahlung, aber vor dem Speichern ab, ruft er den Dienst noch einmal mit
 * derselben {@code auszahlungId} auf. Der Dienst darf dann nicht ein zweites Mal zahlen.
 */
public interface Zahlungsdienst {

    /** @throws ZahlungsdienstException bei einem (vorübergehenden) Fehler; der Worker versucht es später erneut */
    Zahlungsergebnis zahle(UUID auszahlungId, String iban, BigDecimal betrag);

    record Zahlungsergebnis(String referenz) {
    }

    class ZahlungsdienstException extends RuntimeException {
        public ZahlungsdienstException(String message) {
            super(message);
        }
    }
}
