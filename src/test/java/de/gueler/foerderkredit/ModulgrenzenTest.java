package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Prüft die Modulgrenzen. Jedes Unterpaket von {@code de.gueler.foerderkredit}
 * (antrag, auszahlung, begrenzung, iban, idempotenz, regeln, tilgung, workflow, audit, sicherheit, common) gilt als Modul. Der Test schlägt fehl bei
 * Zyklen zwischen Modulen und bei Zugriffen auf Klassen, die nicht zur öffentlichen
 * Schnittstelle des anderen Moduls gehören.
 */
class ModulgrenzenTest {

    private final ApplicationModules module = ApplicationModules.of(FoerderkreditApplication.class);

    @Test
    void modulgrenzenWerdenEingehalten() {
        module.verify();
    }

    @Test
    void erkenntAlleFachlichenModule() {
        assertThat(module.stream().map(modul -> modul.getIdentifier().toString()))
                .containsExactlyInAnyOrder("antrag", "audit", "auszahlung", "begrenzung", "common", "iban", "idempotenz", "programm", "regeln", "sicherheit", "tilgung", "workflow");
    }
}
