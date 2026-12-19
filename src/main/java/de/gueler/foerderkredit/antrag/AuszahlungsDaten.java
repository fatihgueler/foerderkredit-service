package de.gueler.foerderkredit.antrag;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Was der Auszahlungs-Worker über einen Antrag wissen muss. Enthält die ENTSCHLÜSSELTE IBAN und darf
 * deshalb nie ausgegeben oder geloggt werden: {@link #toString()} zeigt sie nicht.
 */
public record AuszahlungsDaten(UUID antragId, AntragStatus status, BigDecimal betrag, String iban) {

    @Override
    public String toString() {
        return "AuszahlungsDaten[antragId=" + antragId + ", status=" + status + ", betrag=" + betrag
                + ", iban=" + (iban == null ? "-" : "<verborgen>") + "]";
    }
}
