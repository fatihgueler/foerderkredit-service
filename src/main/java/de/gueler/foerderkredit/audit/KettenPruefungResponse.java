package de.gueler.foerderkredit.audit;

import java.util.UUID;

/**
 * Ergebnis der Kettenprüfung.
 *
 * @param gueltig           true, wenn die ganze Kette stimmt
 * @param eintraegeGesamt   Anzahl aller Einträge des Antrags
 * @param davonVorKette     Einträge aus der Zeit vor der Kette (nicht prüfbar, siehe README)
 * @param geprueft          Einträge, deren HMAC erfolgreich geprüft wurde
 * @param ersteAbweichung   laufende Nummer, an der die Kette zum ersten Mal nicht stimmt (sonst null)
 * @param grund             Erklärung der ersten Abweichung (sonst null)
 */
public record KettenPruefungResponse(
        UUID antragId,
        boolean gueltig,
        int eintraegeGesamt,
        int davonVorKette,
        int geprueft,
        Integer ersteAbweichung,
        String grund
) {
}
