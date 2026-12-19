package de.gueler.foerderkredit.auszahlung;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Ruft den Outbox-Worker regelmäßig auf. Mit {@code foerderkredit.auszahlung.worker-aktiv=false} abschaltbar. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "foerderkredit.auszahlung.worker-aktiv", havingValue = "true", matchIfMissing = true)
public class OutboxPlaner {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxPlaner.class);

    private final OutboxVerarbeiter verarbeiter;

    public OutboxPlaner(OutboxVerarbeiter verarbeiter) {
        this.verarbeiter = verarbeiter;
    }

    @Scheduled(fixedDelayString = "${foerderkredit.auszahlung.worker-intervall:PT2S}")
    public void lauf() {
        try {
            verarbeiter.verarbeiteAlleFaelligen();
        } catch (RuntimeException e) {
            // Ein Fehler darf den Planer nicht beenden; beim nächsten Intervall geht es weiter.
            LOG.error("Outbox-Lauf fehlgeschlagen: {}", e.getClass().getSimpleName());
        }
    }
}
