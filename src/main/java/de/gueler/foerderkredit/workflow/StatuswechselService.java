package de.gueler.foerderkredit.workflow;

import de.gueler.foerderkredit.antrag.Antrag;
import de.gueler.foerderkredit.antrag.AntragResponse;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.antrag.EntityTag;
import de.gueler.foerderkredit.audit.AuditService;
import de.gueler.foerderkredit.regeln.FoerderpruefungService;
import de.gueler.foerderkredit.regeln.PruefungsErgebnis;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Führt einen Statuswechsel durch und protokolliert ihn im Audit-Log. */
@Service
public class StatuswechselService {

    private final AntragService antragService;
    private final FoerderpruefungService foerderpruefungService;
    private final AuditService auditService;

    public StatuswechselService(AntragService antragService,
                                FoerderpruefungService foerderpruefungService,
                                AuditService auditService) {
        this.antragService = antragService;
        this.foerderpruefungService = foerderpruefungService;
        this.auditService = auditService;
    }

    /**
     * Ablauf in EINER Transaktion:
     * <ol>
     *   <li>Antrag laden (404, wenn unbekannt oder von einer fremden Hausbank).</li>
     *   <li>Darf diese Rolle den Zielstatus setzen? (403, wenn nicht)</li>
     *   <li>Kennt der Client die aktuelle Version? If-Match (428 fehlt, 400 ungültig, 412 veraltet).</li>
     *   <li>Übergang gegen den Zustandsautomaten prüfen (409, wenn verboten).</li>
     *   <li>Bei BEWILLIGT: Vier-Augen-Prinzip (403, wenn derselbe Benutzer geprüft hat),
     *       dann Förderregeln prüfen (422, wenn nicht förderfähig).</li>
     *   <li>Status setzen und schreiben (Versionsprüfung), dann Audit-Eintrag an die Kette hängen.
     *       Bearbeiter ist der angemeldete Benutzer.</li>
     * </ol>
     * Wirft einer der Schritte eine Exception, rollt Spring die Transaktion zurück:
     * Es gibt dann weder einen Statuswechsel noch einen Audit-Eintrag.
     */
    @Transactional
    public AntragResponse wechsleStatus(UUID antragId, StatuswechselRequest request,
                                        String ifMatch, Benutzer benutzer) {
        Antrag antrag = antragService.findeAntrag(antragId, benutzer);
        AntragStatus vonStatus = antrag.getStatus();
        AntragStatus nachStatus = request.neuerStatus();

        StatuswechselBerechtigung.pruefe(benutzer, nachStatus);
        EntityTag.pruefe(ifMatch, antrag.getVersion());

        if (!vonStatus.darfWechselnZu(nachStatus)) {
            throw new UngueltigerStatuswechselException(vonStatus, nachStatus);
        }

        if (nachStatus == AntragStatus.BEWILLIGT) {
            // Vier-Augen-Prinzip: Wer den Antrag geprüft hat, darf ihn nie selbst freigeben,
            // auch nicht mit zusätzlicher Freigeber-Rolle.
            if (auditService.hatGeprueft(antragId, benutzer.kennung())) {
                throw new KeineBerechtigungException("Vier-Augen-Prinzip: Wer den Antrag geprüft hat, "
                        + "darf ihn nicht selbst freigeben.");
            }
            PruefungsErgebnis pruefung = foerderpruefungService.pruefe(antrag);
            if (!pruefung.foerderfaehig()) {
                throw new NichtFoerderfaehigException(pruefung);
            }
        }

        // Kein save() nötig: Der Antrag ist in dieser Transaktion von JPA "verwaltet".
        // Hibernate erkennt die Änderung und schreibt sie beim Commit (Dirty Checking).
        antrag.wechsleStatus(nachStatus);

        // ZUERST den Antrag schreiben: Die Versionsprüfung ist der Schiedsrichter bei gleichzeitigen
        // Änderungen. Wer verliert, scheitert hier mit einem Konflikt (409). Wer gewinnt, hält die Zeile
        // bis zum Commit gesperrt; erst danach hängt er seinen Eintrag an die Audit-Kette. So vergeben
        // nie zwei Transaktionen dieselbe laufende Nummer. Die Version ist nun hochgezählt, die Antwort
        // trägt das neue ETag.
        antragService.schreibeAenderungen();
        auditService.protokolliere(antragId, vonStatus, nachStatus, request.kommentar(), benutzer.kennung());
        return AntragResponse.von(antrag);
    }
}
