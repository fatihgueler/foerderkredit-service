package de.gueler.foerderkredit.programm;

import java.math.BigDecimal;

/** Antwort-DTO für GET /api/foerderprogramme. */
public record FoerderprogrammResponse(
        String code,
        String name,
        BigDecimal zinssatzProzent,
        BigDecimal hoechstbetrag,
        int minLaufzeitJahre,
        int maxLaufzeitJahre
) {

    public static FoerderprogrammResponse von(Foerderprogramm programm) {
        return new FoerderprogrammResponse(programm.getCode(), programm.getName(), programm.getZinssatzProzent(),
                programm.getHoechstbetrag(), programm.getMinLaufzeitJahre(), programm.getMaxLaufzeitJahre());
    }
}
