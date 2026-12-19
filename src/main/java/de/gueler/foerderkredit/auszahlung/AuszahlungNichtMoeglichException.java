package de.gueler.foerderkredit.auszahlung;

/** Die Auszahlung passt nicht zum Zustand des Antrags (HTTP 409). */
public class AuszahlungNichtMoeglichException extends RuntimeException {

    public AuszahlungNichtMoeglichException(String message) {
        super(message);
    }
}
