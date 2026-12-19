package de.gueler.foerderkredit.antrag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class EntityTagTest {

    @Test
    void erzeugtEtagAusDerVersion() {
        assertThat(EntityTag.fuer(7)).isEqualTo("7");
    }

    @Test
    void akzeptiertPassendesIfMatch() {
        assertThatCode(() -> EntityTag.pruefe("\"3\"", 3)).doesNotThrowAnyException();
    }

    @Test
    void akzeptiertLeerzeichenRundUmDenWert() {
        assertThatCode(() -> EntityTag.pruefe("  \"3\" ", 3)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void verlangtIfMatchWennLeer(String wert) {
        assertThatThrownBy(() -> EntityTag.pruefe(wert, 0)).isInstanceOf(VorbedingungFehltException.class);
    }

    @Test
    void verlangtIfMatchWennNull() {
        assertThatThrownBy(() -> EntityTag.pruefe(null, 0)).isInstanceOf(VorbedingungFehltException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"3", "W/\"3\"", "*", "\"abc\"", "\"-1\"", "\"3\", \"4\"", "\"\"", "\"1234567890123456789012\""})
    void lehntUngueltigeFormateAb(String wert) {
        assertThatThrownBy(() -> EntityTag.pruefe(wert, 3)).isInstanceOf(UngueltigerIfMatchException.class);
    }

    @Test
    void meldetVeralteteVersionMitAktuellerVersion() {
        assertThatThrownBy(() -> EntityTag.pruefe("\"2\"", 5))
                .isInstanceOfSatisfying(VeralteteVersionException.class,
                        ex -> assertThat(ex.getAktuelleVersion()).isEqualTo(5));
    }

    @Test
    void lehntAuchZukuenftigeVersionAb() {
        assertThatThrownBy(() -> EntityTag.pruefe("\"9\"", 5)).isInstanceOf(VeralteteVersionException.class);
    }
}
