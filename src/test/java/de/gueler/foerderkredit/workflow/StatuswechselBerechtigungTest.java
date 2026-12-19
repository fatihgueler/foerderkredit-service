package de.gueler.foerderkredit.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.gueler.foerderkredit.antrag.AntragStatus;
import de.gueler.foerderkredit.sicherheit.Benutzer;
import de.gueler.foerderkredit.sicherheit.KeineBerechtigungException;
import de.gueler.foerderkredit.sicherheit.Rolle;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import org.junit.jupiter.api.Test;

class StatuswechselBerechtigungTest {

    private final Benutzer berater = TestBenutzer.benutzer(TestBenutzer.berater("hausbank-nord"));
    private final Benutzer sachbearbeiter = TestBenutzer.benutzer(TestBenutzer.sachbearbeiter());
    private final Benutzer freigeber = TestBenutzer.benutzer(TestBenutzer.freigeber());
    private final Benutzer revisor = TestBenutzer.benutzer(TestBenutzer.revisor());

    @Test
    void sachbearbeiterDarfPruefenAberNichtBewilligen() {
        assertThatCode(() -> StatuswechselBerechtigung.pruefe(sachbearbeiter, AntragStatus.IN_PRUEFUNG))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> StatuswechselBerechtigung.pruefe(sachbearbeiter, AntragStatus.BEWILLIGT))
                .isInstanceOf(KeineBerechtigungException.class);
    }

    @Test
    void freigeberDarfBewilligenAberNichtPruefen() {
        assertThatCode(() -> StatuswechselBerechtigung.pruefe(freigeber, AntragStatus.BEWILLIGT))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> StatuswechselBerechtigung.pruefe(freigeber, AntragStatus.IN_PRUEFUNG))
                .isInstanceOf(KeineBerechtigungException.class);
    }

    @Test
    void beraterDarfNurZurueckziehen() {
        assertThatCode(() -> StatuswechselBerechtigung.pruefe(berater, AntragStatus.ZURUECKGEZOGEN))
                .doesNotThrowAnyException();
        for (AntragStatus status : AntragStatus.values()) {
            if (status != AntragStatus.ZURUECKGEZOGEN) {
                assertThatThrownBy(() -> StatuswechselBerechtigung.pruefe(berater, status))
                        .as("Berater darf %s nicht setzen", status)
                        .isInstanceOf(KeineBerechtigungException.class);
            }
        }
    }

    @Test
    void revisorDarfKeinenStatusSetzen() {
        for (AntragStatus status : AntragStatus.values()) {
            assertThatThrownBy(() -> StatuswechselBerechtigung.pruefe(revisor, status))
                    .as("Revisor darf %s nicht setzen", status)
                    .isInstanceOf(KeineBerechtigungException.class);
        }
    }

    @Test
    void niemandDarfNachEingereichtWechseln() {
        assertThat(StatuswechselBerechtigung.erlaubteRollen(AntragStatus.EINGEREICHT)).isEmpty();
    }

    @Test
    void benutzerMitMehrerenRollenDarfWasEineDerRollenErlaubt() {
        Benutzer beides = new Benutzer("doppelt", null,
                java.util.Set.of(Rolle.FOERDERBANK_SACHBEARBEITER, Rolle.FOERDERBANK_FREIGEBER));

        assertThatCode(() -> StatuswechselBerechtigung.pruefe(beides, AntragStatus.IN_PRUEFUNG)).doesNotThrowAnyException();
        assertThatCode(() -> StatuswechselBerechtigung.pruefe(beides, AntragStatus.BEWILLIGT)).doesNotThrowAnyException();
    }
}
