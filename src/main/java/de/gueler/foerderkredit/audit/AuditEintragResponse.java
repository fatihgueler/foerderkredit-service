package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.antrag.AntragStatus;
import java.time.Instant;
import java.util.UUID;

/**
 * Antwort-DTO für einen Eintrag der Historie. Der HMAC gehört nicht dazu: Er ist ein Prüfmerkmal und
 * wird nur serverseitig von der Kettenprüfung ausgewertet.
 *
 * @param vonStatus null beim ersten Eintrag (Antrag angelegt)
 * @param vorKette  true bei Einträgen aus der Zeit vor Einführung der Kette (nicht manipulationsgeschützt)
 */
public record AuditEintragResponse(
        UUID id,
        UUID antragId,
        int lfdNr,
        AntragStatus vonStatus,
        AntragStatus nachStatus,
        String kommentar,
        String bearbeiter,
        Instant zeitpunkt,
        boolean vorKette
) {

    public static AuditEintragResponse von(AuditEintrag eintrag) {
        return new AuditEintragResponse(
                eintrag.getId(),
                eintrag.getAntragId(),
                eintrag.getLfdNr(),
                eintrag.getVonStatus(),
                eintrag.getNachStatus(),
                eintrag.getKommentar(),
                eintrag.getBearbeiter(),
                eintrag.getZeitpunkt(),
                eintrag.istVorKette());
    }
}
