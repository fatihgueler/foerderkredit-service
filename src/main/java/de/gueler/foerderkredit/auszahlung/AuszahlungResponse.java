package de.gueler.foerderkredit.auszahlung;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Antwort-DTO einer Auszahlung. Die IBAN erscheint nur maskiert.
 *
 * @param status   ANGEFORDERT (in der Outbox), AUSGEZAHLT oder FEHLGESCHLAGEN (nach allen Versuchen)
 * @param versuche wie oft der Worker die Zahlung bisher versucht hat
 */
public record AuszahlungResponse(
        UUID id,
        UUID antragId,
        BigDecimal betrag,
        String status,
        String ibanMaske,
        String angefordertVon,
        Instant angefordertAm,
        Instant abgeschlossenAm,
        String zahlungsreferenz,
        int versuche
) {
}
