package de.gueler.foerderkredit.auszahlung;

import java.util.UUID;

/** Zum Antrag gibt es (noch) keine Auszahlung (HTTP 404). */
public class AuszahlungNichtGefundenException extends RuntimeException {

    public AuszahlungNichtGefundenException(UUID antragId) {
        super("Für den Antrag " + antragId + " wurde keine Auszahlung angefordert.");
    }
}
