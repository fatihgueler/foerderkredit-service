package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.antrag.AntragStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Ein Eintrag im Audit-Log: wer hat wann einen Antrag von welchem in welchen Status gesetzt.
 *
 * <p>Revisionssicher heißt: Ein Eintrag wird einmal geschrieben und danach nie geändert oder gelöscht.
 * Dafür sorgen mehrere Schichten:
 * <ul>
 *   <li>{@code @Immutable}, keine Setter, {@link AuditRepository} ohne {@code delete} (Anwendungscode),</li>
 *   <li>der Datenbankbenutzer der Anwendung hat auf dieser Tabelle nur INSERT und SELECT (Migration V8),</li>
 *   <li>die HMAC-Kette ({@link AuditHmac}) macht jede Änderung durch andere Wege (z. B. direkt in der
 *       Datenbank) erkennbar.</li>
 * </ul>
 */
@Entity
@Immutable
@Table(name = "audit_eintrag")
public class AuditEintrag {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "antrag_id", nullable = false, updatable = false)
    private UUID antragId;

    /** Laufende Nummer je Antrag, beginnend bei 1. */
    @Column(name = "lfd_nr", nullable = false, updatable = false)
    private int lfdNr;

    /** NULL beim ersten Eintrag (Antrag angelegt): Es gibt keinen Vorstatus. */
    @Enumerated(EnumType.STRING)
    @Column(name = "von_status", updatable = false, length = 30)
    private AntragStatus vonStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "nach_status", nullable = false, updatable = false, length = 30)
    private AntragStatus nachStatus;

    @Column(name = "kommentar", updatable = false, length = 500)
    private String kommentar;

    @Column(name = "bearbeiter", nullable = false, updatable = false, length = 100)
    private String bearbeiter;

    @Column(name = "zeitpunkt", nullable = false, updatable = false)
    private Instant zeitpunkt;

    /** HMAC über diesen Eintrag und den Vorgänger. NULL nur bei Einträgen "vor Einführung der Kette". */
    @Column(name = "hmac", updatable = false, length = 64)
    private String hmac;

    @Column(name = "vor_kette", nullable = false, updatable = false)
    private boolean vorKette;

    /** Nur für JPA/Hibernate. */
    protected AuditEintrag() {
    }

    /** Ein neuer Eintrag der Kette (immer mit HMAC). */
    public AuditEintrag(UUID antragId, int lfdNr, AntragStatus vonStatus, AntragStatus nachStatus,
                        String kommentar, String bearbeiter, Instant zeitpunkt, String hmac) {
        this.antragId = antragId;
        this.lfdNr = lfdNr;
        this.vonStatus = vonStatus;
        this.nachStatus = nachStatus;
        this.kommentar = kommentar;
        this.bearbeiter = bearbeiter;
        this.zeitpunkt = zeitpunkt;
        this.hmac = hmac;
        this.vorKette = false;
    }

    public UUID getId() {
        return id;
    }

    public UUID getAntragId() {
        return antragId;
    }

    public int getLfdNr() {
        return lfdNr;
    }

    public AntragStatus getVonStatus() {
        return vonStatus;
    }

    public AntragStatus getNachStatus() {
        return nachStatus;
    }

    public String getKommentar() {
        return kommentar;
    }

    public String getBearbeiter() {
        return bearbeiter;
    }

    public Instant getZeitpunkt() {
        return zeitpunkt;
    }

    public String getHmac() {
        return hmac;
    }

    public boolean istVorKette() {
        return vorKette;
    }
}
