package de.gueler.foerderkredit.auszahlung;

import de.gueler.foerderkredit.antrag.Antrag;
import de.gueler.foerderkredit.antrag.AntragService;
import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.audit.AuditService;
import de.gueler.foerderkredit.idempotenz.IdempotenzService;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Auszahlung anfordern und abfragen. Angefordert wird nur: Das Geld "fließt" später, wenn der
 * {@link OutboxVerarbeiter} die Nachricht abholt.
 */
@Service
public class AuszahlungService {

    static final String OPERATION = "AUSZAHLUNG_ANFORDERN";
    static final String TYP_AUSZAHLUNG = "AUSZAHLUNG_AUSFUEHREN";

    private final JdbcTemplate jdbc;
    private final AntragService antragService;
    private final IdempotenzService idempotenz;
    private final AuditService auditService;

    public AuszahlungService(JdbcTemplate jdbc, AntragService antragService, IdempotenzService idempotenz,
                             AuditService auditService) {
        this.jdbc = jdbc;
        this.antragService = antragService;
        this.idempotenz = idempotenz;
        this.auditService = auditService;
    }

    /** Ergebnis: die Auszahlung und ob es nur die Wiederholung einer früheren Anfrage war. */
    public record AnforderungsErgebnis(AuszahlungResponse auszahlung, boolean wiederholung) {
    }

    /**
     * Fordert die Auszahlung an. Der Idempotency-Key ist PFLICHT: Eine Auszahlung darf auch bei
     * Netzwerkfehlern, Doppelklicks und Wiederholungen nie zweimal entstehen.
     */
    @Transactional
    public AnforderungsErgebnis fordereAn(UUID antragId, Benutzer benutzer, String idempotencyKeyHeader) {
        String schluessel = idempotenz.pruefeSchluessel(idempotencyKeyHeader, true).orElseThrow();
        // Mandantentrennung und 404 für unbekannte Anträge, bevor irgendetwas reserviert wird.
        Antrag antrag = antragService.findeAntrag(antragId, benutzer);

        var reservierung = idempotenz.reserviere(benutzer.kennung(), OPERATION, schluessel, antragId.toString());
        if (!reservierung.neu()) {
            return new AnforderungsErgebnis(lade(reservierung.vorhandeneErgebnisId()), true);
        }

        if (antrag.getStatus() != AntragStatus.BEWILLIGT) {
            throw new AuszahlungNichtMoeglichException("Ausgezahlt werden kann nur ein bewilligter Antrag, "
                    + "dieser Antrag hat den Status " + antrag.getStatus() + ".");
        }
        if (antrag.getIbanVerschluesselt() == null) {
            throw new IbanFehltException();
        }

        UUID auszahlungId = UUID.randomUUID();
        Instant jetzt = Instant.now();
        // ON CONFLICT: pro Antrag nur eine Auszahlung. Zwei gleichzeitige Anforderungen mit verschiedenen
        // Schlüsseln: die zweite wartet auf die erste und bekommt dann 0 eingefügte Zeilen.
        int eingefuegt = jdbc.update("""
                INSERT INTO auszahlung (id, antrag_id, betrag, status, angefordert_von, angefordert_am)
                VALUES (?, ?, ?, 'ANGEFORDERT', ?, ?) ON CONFLICT (antrag_id) DO NOTHING""",
                auszahlungId, antragId, antrag.getKreditbetrag(), benutzer.kennung(), Timestamp.from(jetzt));
        if (eingefuegt == 0) {
            throw new AuszahlungNichtMoeglichException(
                    "Für diesen Antrag wurde bereits eine Auszahlung angefordert.");
        }
        // Die Outbox-Nachricht entsteht in DERSELBEN Transaktion wie die Auszahlung.
        jdbc.update("""
                INSERT INTO outbox_nachricht (id, typ, auszahlung_id, status, versuche, naechster_versuch, erstellt_am)
                VALUES (?, ?, ?, 'OFFEN', 0, ?, ?)""",
                UUID.randomUUID(), TYP_AUSZAHLUNG, auszahlungId, Timestamp.from(jetzt), Timestamp.from(jetzt));
        auditService.protokolliere(antragId, AntragStatus.BEWILLIGT, AntragStatus.BEWILLIGT,
                "Auszahlung angefordert (" + auszahlungId + ")", benutzer.kennung());
        idempotenz.schliesseAb(benutzer.kennung(), OPERATION, schluessel, auszahlungId);
        return new AnforderungsErgebnis(lade(auszahlungId), false);
    }

    /** Auszahlung zu einem Antrag (mit Mandantenprüfung über den Antrag). */
    @Transactional(readOnly = true)
    public AuszahlungResponse fuerAntrag(UUID antragId, Benutzer benutzer) {
        antragService.findeAntrag(antragId, benutzer);
        List<AuszahlungResponse> treffer = abfrage("WHERE a.antrag_id = ?", antragId);
        if (treffer.isEmpty()) {
            throw new AuszahlungNichtGefundenException(antragId);
        }
        return treffer.get(0);
    }

    private AuszahlungResponse lade(UUID auszahlungId) {
        return abfrage("WHERE a.id = ?", auszahlungId).get(0);
    }

    private List<AuszahlungResponse> abfrage(String where, UUID parameter) {
        return jdbc.query("""
                SELECT a.id, a.antrag_id, a.betrag, a.status, n.iban_maske, a.angefordert_von, a.angefordert_am,
                       a.abgeschlossen_am, a.zahlungsreferenz,
                       COALESCE((SELECT max(o.versuche) FROM outbox_nachricht o WHERE o.auszahlung_id = a.id), 0) AS versuche
                FROM auszahlung a JOIN antrag n ON n.id = a.antrag_id
                """ + where, (rs, i) -> new AuszahlungResponse(
                        rs.getObject("id", UUID.class), rs.getObject("antrag_id", UUID.class),
                        rs.getBigDecimal("betrag"), rs.getString("status"), rs.getString("iban_maske"),
                        rs.getString("angefordert_von"), rs.getTimestamp("angefordert_am").toInstant(),
                        rs.getTimestamp("abgeschlossen_am") == null ? null : rs.getTimestamp("abgeschlossen_am").toInstant(),
                        rs.getString("zahlungsreferenz"), rs.getInt("versuche")), parameter);
    }
}
