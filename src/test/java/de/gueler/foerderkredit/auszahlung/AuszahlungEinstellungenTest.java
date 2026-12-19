package de.gueler.foerderkredit.auszahlung;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class AuszahlungEinstellungenTest {

    private final AuszahlungEinstellungen einstellungen =
            new AuszahlungEinstellungen(true, Duration.ofSeconds(2), 5, Duration.ofSeconds(10));

    @Test
    void wartezeitVerdoppeltSichMitJedemFehlversuch() {
        assertThat(einstellungen.wartezeitNachVersuch(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(einstellungen.wartezeitNachVersuch(2)).isEqualTo(Duration.ofSeconds(20));
        assertThat(einstellungen.wartezeitNachVersuch(3)).isEqualTo(Duration.ofSeconds(40));
        assertThat(einstellungen.wartezeitNachVersuch(4)).isEqualTo(Duration.ofSeconds(80));
    }

    @Test
    void wartezeitIstAufEineStundeBegrenzt() {
        assertThat(einstellungen.wartezeitNachVersuch(15)).isEqualTo(Duration.ofHours(1));
        assertThat(einstellungen.wartezeitNachVersuch(1000)).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void basisNullBedeutetSofortigeWiederholung() {
        var ohneWartezeit = new AuszahlungEinstellungen(true, Duration.ofSeconds(2), 5, Duration.ZERO);
        assertThat(ohneWartezeit.wartezeitNachVersuch(3)).isEqualTo(Duration.ZERO);
    }
}
