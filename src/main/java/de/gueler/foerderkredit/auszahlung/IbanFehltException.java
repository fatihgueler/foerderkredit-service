package de.gueler.foerderkredit.auszahlung;

/** Für die Auszahlung ist keine IBAN hinterlegt (HTTP 422). */
public class IbanFehltException extends RuntimeException {

    public IbanFehltException() {
        super("Für diesen Antrag ist keine IBAN hinterlegt. Ohne IBAN kann nicht ausgezahlt werden.");
    }
}
