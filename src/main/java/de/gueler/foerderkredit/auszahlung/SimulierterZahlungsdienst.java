package de.gueler.foerderkredit.auszahlung;

import de.gueler.foerderkredit.iban.IbanSchutz;
import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Simulierter Zahlungsdienst: kein Netzwerk, keine echte Zahlung. Er merkt sich nur im Speicher, was er
 * "bezahlt" hat, und ist idempotent (gleiche Auszahlungs-ID = gleiche Referenz, keine zweite Zahlung).
 * Für Tests kann er eine einstellbare Zahl Fehlschläge vor dem Erfolg liefern.
 *
 * <p>Geloggt wird nur die maskierte IBAN.
 */
@Component
public class SimulierterZahlungsdienst implements Zahlungsdienst {

    private static final Logger LOG = LoggerFactory.getLogger(SimulierterZahlungsdienst.class);

    private final Map<UUID, String> bezahlt = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> aufrufe = new ConcurrentHashMap<>();
    private volatile int fehlschlaegeVorErfolg = 0;

    @Override
    public Zahlungsergebnis zahle(UUID auszahlungId, String iban, BigDecimal betrag) {
        int aufruf = aufrufe.computeIfAbsent(auszahlungId, id -> new AtomicInteger()).incrementAndGet();
        if (aufruf <= fehlschlaegeVorErfolg) {
            LOG.info("Simulierter Zahlungsdienst: Fehlschlag {} für Auszahlung {}", aufruf, auszahlungId);
            throw new ZahlungsdienstException("Zahlungsdienst vorübergehend nicht erreichbar (simuliert)");
        }
        String referenz = bezahlt.computeIfAbsent(auszahlungId, id -> {
            LOG.info("Simulierter Zahlungsdienst: zahle {} EUR auf {} (Auszahlung {})",
                    betrag, IbanSchutz.maskiere(iban), id);
            return "SIM-" + id.toString().substring(0, 8).toUpperCase();
        });
        return new Zahlungsergebnis(referenz);
    }

    // ---- nur für Tests ----

    /** Die nächsten Aufrufe je Auszahlung schlagen so oft fehl, bevor der Dienst Erfolg meldet. */
    public void setzeFehlschlaegeVorErfolg(int anzahl) {
        this.fehlschlaegeVorErfolg = anzahl;
    }

    /** Wie viele verschiedene Auszahlungen wirklich "bezahlt" wurden. */
    public int anzahlBezahlt() {
        return bezahlt.size();
    }

    public boolean istBezahlt(UUID auszahlungId) {
        return bezahlt.containsKey(auszahlungId);
    }

    public void zuruecksetzen() {
        bezahlt.clear();
        aufrufe.clear();
        fehlschlaegeVorErfolg = 0;
    }
}
