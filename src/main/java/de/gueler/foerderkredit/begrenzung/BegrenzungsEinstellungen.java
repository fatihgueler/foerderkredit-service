package de.gueler.foerderkredit.begrenzung;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Grenzen gegen Überlastung und Missbrauch (Präfix {@code foerderkredit.begrenzung}).
 *
 * @param aktiv               false schaltet das Rate Limiting ab (die Größenlimits bleiben)
 * @param fenster             Länge eines Zeitfensters
 * @param lesenProFenster     erlaubte lesende Anfragen (GET) je Benutzer und Fenster
 * @param schreibenProFenster erlaubte schreibende Anfragen (POST usw.) je Benutzer und Fenster
 * @param anonymProFenster    erlaubte Anfragen ohne Anmeldung je IP-Adresse und Fenster
 * @param maxBodyBytes        größter erlaubter Request-Body in Byte (sonst 413)
 */
@ConfigurationProperties("foerderkredit.begrenzung")
public record BegrenzungsEinstellungen(
        @DefaultValue("true") boolean aktiv,
        @DefaultValue("PT1M") Duration fenster,
        @DefaultValue("300") int lesenProFenster,
        @DefaultValue("60") int schreibenProFenster,
        @DefaultValue("60") int anonymProFenster,
        @DefaultValue("65536") int maxBodyBytes) {
}
