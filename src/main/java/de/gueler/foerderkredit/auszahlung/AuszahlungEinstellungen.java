package de.gueler.foerderkredit.auszahlung;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Einstellungen für Auszahlung und Outbox-Worker.
 *
 * @param workerAktiv     false schaltet den zeitgesteuerten Worker ab (Tests rufen ihn dann selbst auf)
 * @param workerIntervall Pause zwischen zwei Worker-Läufen
 * @param maxVersuche     nach so vielen Fehlversuchen wird die Nachricht auf FEHLER gesetzt
 * @param backoffBasis    Wartezeit nach dem ersten Fehlversuch; sie verdoppelt sich mit jedem weiteren
 */
@ConfigurationProperties("foerderkredit.auszahlung")
public record AuszahlungEinstellungen(
        @DefaultValue("true") boolean workerAktiv,
        @DefaultValue("PT2S") Duration workerIntervall,
        @DefaultValue("5") int maxVersuche,
        @DefaultValue("PT10S") Duration backoffBasis) {

    private static final Duration OBERGRENZE = Duration.ofHours(1);

    /** Wartezeit nach dem n-ten Fehlversuch (n beginnt bei 1): Basis, 2x Basis, 4x Basis ... höchstens 1 Stunde. */
    public Duration wartezeitNachVersuch(int versuch) {
        long faktor = 1L << Math.min(Math.max(versuch - 1, 0), 20);
        Duration wartezeit = backoffBasis.multipliedBy(faktor);
        return wartezeit.compareTo(OBERGRENZE) > 0 ? OBERGRENZE : wartezeit;
    }
}
