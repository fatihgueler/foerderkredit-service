package de.gueler.foerderkredit.antrag;

import org.springframework.transaction.annotation.Propagation;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Anlegen und Lesen von Anträgen. */
@Service
public class AntragService {

    private final AntragRepository antragRepository;

    // Konstruktor-Injection: Spring übergibt das Repository. Kein @Autowired nötig,
    // wenn es nur einen Konstruktor gibt. Das Feld kann dadurch final sein.
    public AntragService(AntragRepository antragRepository) {
        this.antragRepository = antragRepository;
    }

    @Transactional
    public AntragResponse anlegen(AntragAnlegenRequest request, Benutzer benutzer) {
        // Die Hausbank kommt aus dem Token, nie aus dem Request.
        if (benutzer.hausbankId() == null) {
            throw new KeineBerechtigungException("Anträge können nur für eine Hausbank angelegt werden.");
        }
        Antrag antrag = new Antrag(
                benutzer.hausbankId(),
                request.antragstellerName(),
                request.rechtsform(),
                request.branche(),
                request.bundesland(),
                request.mitarbeiterAnzahl(),
                request.jahresumsatz(),
                request.kreditbetrag(),
                request.laufzeitJahre(),
                request.tilgungsfreieJahre(),
                request.sollzinsProzent(),
                request.verwendungszweck());
        Antrag gespeichert = antragRepository.save(antrag);
        return AntragResponse.von(gespeichert);
    }

    @Transactional(readOnly = true)
    public AntragResponse lade(UUID id, Benutzer benutzer) {
        return AntragResponse.von(findeAntrag(id, benutzer));
    }

    /** Liefert alle Anträge oder, wenn {@code status} gesetzt ist, nur die mit diesem Status. */
    @Transactional(readOnly = true)
    public AntragSeiteResponse suche(AntragStatus status, Pageable pageable, Benutzer benutzer) {
        Page<Antrag> seite;
        if (benutzer.istHausbankBerater()) {
            // Mandantentrennung: ein Berater bekommt nie Anträge anderer Hausbanken, auch nicht in der Liste.
            seite = (status == null)
                    ? antragRepository.findByHausbankId(benutzer.hausbankId(), pageable)
                    : antragRepository.findByHausbankIdAndStatus(benutzer.hausbankId(), status, pageable);
        } else {
            seite = (status == null)
                    ? antragRepository.findAll(pageable)
                    : antragRepository.findByStatus(status, pageable);
        }
        return AntragSeiteResponse.von(seite.map(AntragResponse::von));
    }

    /**
     * Lädt die Entity für andere Fachpakete (Regeln, Tilgung, Workflow, Audit).
     *
     * <p>Wirft {@link AntragNichtGefundenException} (404), wenn es die ID nicht gibt ODER der Antrag
     * einer anderen Hausbank gehört. Absichtlich dieselbe Antwort: Mit 403 würde man verraten,
     * dass es diese Antrags-ID gibt.
     */
    @Transactional(readOnly = true)
    public Antrag findeAntrag(UUID id, Benutzer benutzer) {
        Antrag antrag = antragRepository.findById(id)
                .orElseThrow(() -> new AntragNichtGefundenException(id));
        if (benutzer.istHausbankBerater() && !antrag.getHausbankId().equals(benutzer.hausbankId())) {
            throw new AntragNichtGefundenException(id);
        }
        return antrag;
    }

    /**
     * Schreibt offene Änderungen sofort in die Datenbank. Dabei zählt Hibernate die Version hoch,
     * sodass die Antwort die NEUE Version (für den ETag) enthält. Ein gleichzeitiger Konflikt fällt
     * dadurch schon hier auf und nicht erst beim Commit.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void schreibeAenderungen() {
        antragRepository.flush();
    }
}
