package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.antrag.AntragAngelegtEvent;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Schreibt und liest das Audit-Log (eine HMAC-Kette je Antrag). */
@Service
public class AuditService {

    private final AuditRepository auditRepository;
    private final AntragService antragService;
    private final AuditHmac auditHmac;

    public AuditService(AuditRepository auditRepository, AntragService antragService, AuditHmac auditHmac) {
        this.auditRepository = auditRepository;
        this.antragService = antragService;
        this.auditHmac = auditHmac;
    }

    /**
     * Protokolliert einen Statuswechsel und hängt ihn an die Kette des Antrags an.
     *
     * <p>{@code Propagation.MANDATORY}: Diese Methode MUSS innerhalb einer bereits laufenden
     * Transaktion aufgerufen werden, sonst wirft Spring eine Exception. Damit ist garantiert,
     * dass Statuswechsel und Audit-Eintrag in derselben Transaktion landen: Entweder werden beide
     * gespeichert oder keins von beiden.
     *
     * <p>Die laufende Nummer ergibt sich aus dem letzten Eintrag. Zwei gleichzeitige Schreiber für
     * denselben Antrag kann es nicht geben: Der Aufrufer ändert vorher die Zeile des Antrags
     * (Versionsprüfung, siehe StatuswechselService); wer verliert, kommt hier gar nicht an. Als zweite
     * Sicherung verbietet {@code UNIQUE (antrag_id, lfd_nr)} doppelte Nummern.
     *
     * @param vonStatus null beim Anlegen des Antrags
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void protokolliere(UUID antragId, AntragStatus vonStatus, AntragStatus nachStatus,
                              String kommentar, String bearbeiter) {
        Optional<AuditEintrag> letzter = auditRepository.findFirstByAntragIdOrderByLfdNrDesc(antragId);
        int lfdNr = letzter.map(e -> e.getLfdNr() + 1).orElse(1);
        // Einträge "vor der Kette" haben keinen HMAC: Die Kette beginnt dann mit dem ANFANG-Marker.
        String vorherHmac = letzter.map(AuditEintrag::getHmac).orElse(AuditHmac.ANFANG);
        if (vorherHmac == null) {
            vorherHmac = AuditHmac.ANFANG;
        }
        // PostgreSQL speichert Mikrosekunden. Würden wir hier genauer rechnen, passte der HMAC später nicht.
        Instant zeitpunkt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String hmac = auditHmac.berechne(antragId, lfdNr, vonStatus, nachStatus, kommentar, bearbeiter,
                zeitpunkt, vorherHmac);
        auditRepository.save(new AuditEintrag(antragId, lfdNr, vonStatus, nachStatus, kommentar, bearbeiter,
                zeitpunkt, hmac));
    }

    /** Erster Eintrag jeder Kette: der Antrag wurde angelegt. Läuft in der Transaktion des Anlegens. */
    @EventListener
    public void beiAntragAngelegt(AntragAngelegtEvent ereignis) {
        protokolliere(ereignis.antragId(), null, AntragStatus.EINGEREICHT, "Antrag angelegt",
                ereignis.bearbeiter());
    }

    /**
     * Hat dieser Benutzer den Antrag schon bearbeitet, also in Prüfung genommen, eine Rückfrage gestellt
     * oder ihn zur Freigabe weitergegeben? Grundlage des Vier-Augen-Prinzips: Wer geprüft hat,
     * darf nicht selbst freigeben.
     */
    @Transactional(readOnly = true)
    public boolean hatGeprueft(UUID antragId, String bearbeiter) {
        return auditRepository.existsByAntragIdAndBearbeiterAndNachStatusIn(antragId, bearbeiter,
                Set.of(AntragStatus.IN_PRUEFUNG, AntragStatus.RUECKFRAGE, AntragStatus.WARTET_AUF_FREIGABE));
    }

    /** Alle Einträge eines Antrags, ältester zuerst. 404, wenn es den Antrag nicht gibt. */
    @Transactional(readOnly = true)
    public List<AuditEintragResponse> historie(UUID antragId, Benutzer benutzer) {
        // Prüft, dass der Antrag existiert. Sonst wäre die Antwort eine leere Liste statt 404.
        antragService.findeAntrag(antragId, benutzer);
        return auditRepository.findByAntragIdOrderByLfdNrAsc(antragId).stream()
                .map(AuditEintragResponse::von)
                .toList();
    }
}
