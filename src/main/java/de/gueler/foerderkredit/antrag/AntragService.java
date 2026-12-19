package de.gueler.foerderkredit.antrag;

import org.springframework.transaction.annotation.Propagation;
import de.gueler.foerderkredit.iban.IbanSchutz;
import de.gueler.foerderkredit.idempotenz.IdempotenzService;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import de.gueler.foerderkredit.programm.Foerderprogramm;
import de.gueler.foerderkredit.programm.FoerderprogrammService;
import de.gueler.foerderkredit.programm.ProgrammGrenzeVerletztException;
import java.util.List;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Anlegen und Lesen von Anträgen. */
@Service
public class AntragService {

    private final AntragRepository antragRepository;
    private final FoerderprogrammService foerderprogrammService;
    private final ApplicationEventPublisher ereignisse;
    private final IbanSchutz ibanSchutz;
    private final IdempotenzService idempotenz;

    // Konstruktor-Injection: Spring übergibt das Repository. Kein @Autowired nötig,
    // wenn es nur einen Konstruktor gibt. Das Feld kann dadurch final sein.
    public AntragService(AntragRepository antragRepository, FoerderprogrammService foerderprogrammService,
                         ApplicationEventPublisher ereignisse, IbanSchutz ibanSchutz,
                         IdempotenzService idempotenz) {
        this.antragRepository = antragRepository;
        this.foerderprogrammService = foerderprogrammService;
        this.ereignisse = ereignisse;
        this.ibanSchutz = ibanSchutz;
        this.idempotenz = idempotenz;
    }

    /** Antwort von {@link #anlegen(AntragAnlegenRequest, Benutzer, String)}: der Antrag und ob es eine Wiederholung war. */
    public record AnlegeErgebnis(AntragResponse antrag, boolean wiederholung) {
    }

    private static final String OPERATION_ANLEGEN = "ANTRAG_ANLEGEN";

    /** Anlegen ohne Idempotency-Key (z. B. für Tests und interne Aufrufe). */
    @Transactional
    public AntragResponse anlegen(AntragAnlegenRequest request, Benutzer benutzer) {
        return legeAn(request, benutzer);
    }

    /**
     * Anlegen mit optionalem Idempotency-Key. Wiederholt der Client dieselbe Anfrage mit demselben Schlüssel
     * (auch gleichzeitig), entsteht genau EIN Antrag; jede Wiederholung bekommt denselben Antrag zurück.
     */
    @Transactional
    public AnlegeErgebnis anlegen(AntragAnlegenRequest request, Benutzer benutzer, String idempotencyKeyHeader) {
        var schluessel = idempotenz.pruefeSchluessel(idempotencyKeyHeader, false);
        if (schluessel.isEmpty()) {
            return new AnlegeErgebnis(legeAn(request, benutzer), false);
        }
        var reservierung = idempotenz.reserviere(benutzer.kennung(), OPERATION_ANLEGEN, schluessel.get(),
                inhaltFuerFingerabdruck(request));
        if (!reservierung.neu()) {
            Antrag vorhanden = antragRepository.findById(reservierung.vorhandeneErgebnisId())
                    .orElseThrow(() -> new AntragNichtGefundenException(reservierung.vorhandeneErgebnisId()));
            return new AnlegeErgebnis(AntragResponse.von(vorhanden), true);
        }
        AntragResponse neu = legeAn(request, benutzer);
        idempotenz.schliesseAb(benutzer.kennung(), OPERATION_ANLEGEN, schluessel.get(), neu.id());
        return new AnlegeErgebnis(neu, false);
    }

    /** Inhalt der Anfrage für den Fingerabdruck. Die IBAN geht nur als HMAC ein, nie im Klartext. */
    private String inhaltFuerFingerabdruck(AntragAnlegenRequest r) {
        return String.join("|", r.antragstellerName(), String.valueOf(r.rechtsform()), String.valueOf(r.branche()),
                String.valueOf(r.bundesland()), String.valueOf(r.mitarbeiterAnzahl()),
                r.jahresumsatz().stripTrailingZeros().toPlainString(),
                r.kreditbetrag().stripTrailingZeros().toPlainString(),
                String.valueOf(r.laufzeitJahre()), String.valueOf(r.tilgungsfreieJahre()),
                r.foerderprogramm(), r.verwendungszweck(),
                r.iban() == null || r.iban().isBlank() ? "-" : ibanSchutz.fingerabdruck(r.iban()));
    }

    private AntragResponse legeAn(AntragAnlegenRequest request, Benutzer benutzer) {
        // Die Hausbank kommt aus dem Token, nie aus dem Request.
        if (benutzer.hausbankId() == null) {
            throw new KeineBerechtigungException("Anträge können nur für eine Hausbank angelegt werden.");
        }
        // Der Zinssatz kommt aus dem Programm (nie aus dem Request) und wird in den Antrag kopiert.
        Foerderprogramm programm = foerderprogrammService.finde(request.foerderprogramm());
        List<String> verstoesse = programm.verstoesseGegenGrenzen(request.kreditbetrag(), request.laufzeitJahre());
        if (!verstoesse.isEmpty()) {
            throw new ProgrammGrenzeVerletztException(verstoesse);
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
                programm.getCode(),
                programm.getZinssatzProzent(),
                request.verwendungszweck());
        Antrag gespeichert = antragRepository.save(antrag);
        if (request.iban() != null && !request.iban().isBlank()) {
            // Erst nach save(): Die Antrags-ID ist Teil der Verschlüsselung (AAD).
            IbanSchutz.Verschluesselt v = ibanSchutz.verschluessele(request.iban(), gespeichert.getId());
            gespeichert.hinterlegeIban(v.daten(), v.schluesselVersion(), v.maske());
            // Sofort schreiben: Hibernate zählt dabei die Version hoch, und die Antwort (ETag) soll die
            // tatsächliche Version in der Datenbank enthalten, nicht eine veraltete.
            antragRepository.flush();
        }
        // Das Audit-Modul schreibt daraufhin den ersten Eintrag der Kette (gleiche Transaktion).
        ereignisse.publishEvent(new AntragAngelegtEvent(gespeichert.getId(), benutzer.kennung()));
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

    /**
     * Für den Auszahlungs-Worker (kein Benutzer, daher keine Mandantenprüfung): Betrag, Status und die
     * entschlüsselte IBAN. Gibt es keine IBAN, ist {@code iban} {@code null}.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public AuszahlungsDaten auszahlungsdaten(UUID antragId) {
        Antrag antrag = antragRepository.findById(antragId)
                .orElseThrow(() -> new AntragNichtGefundenException(antragId));
        String iban = antrag.getIbanVerschluesselt() == null ? null
                : ibanSchutz.entschluessele(antrag.getIbanVerschluesselt(), antrag.getIbanSchluesselVersion(), antragId);
        return new AuszahlungsDaten(antragId, antrag.getStatus(), antrag.getKreditbetrag(), iban);
    }

    /**
     * Setzt den Antrag auf AUSGEZAHLT. Ob der Übergang erlaubt ist, entscheidet wie überall nur
     * {@link AntragStatus} (nur aus BEWILLIGT). Schreibt sofort in die Datenbank (Versionsprüfung).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void markiereAlsAusgezahlt(UUID antragId) {
        Antrag antrag = antragRepository.findById(antragId)
                .orElseThrow(() -> new AntragNichtGefundenException(antragId));
        if (!antrag.getStatus().darfWechselnZu(AntragStatus.AUSGEZAHLT)) {
            throw new IllegalStateException("Antrag " + antragId + " im Status " + antrag.getStatus()
                    + " kann nicht auf AUSGEZAHLT gesetzt werden");
        }
        antrag.wechsleStatus(AntragStatus.AUSGEZAHLT);
        antragRepository.flush();
    }
}
