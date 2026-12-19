package de.gueler.foerderkredit.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.gueler.foerderkredit.antrag.AntragStatus;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuditHmacTest {

    private static final String SCHLUESSEL = "ein-test-schluessel-mit-mehr-als-32-zeichen";
    private final AuditHmac hmac = new AuditHmac(SCHLUESSEL);
    private final UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final Instant zeit = Instant.parse("2026-11-01T10:00:00.123456Z");

    private String basis() {
        return hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit,
                AuditHmac.ANFANG);
    }

    @Test
    void liefertFuerDieselbenEingabenImmerDenselbenSha256HexWert() {
        assertThat(basis()).isEqualTo(basis()).matches("[0-9a-f]{64}");
    }

    @Test
    void jedesEinzelneFeldVeraendertDenHmac() {
        String ohne = basis();
        assertThat(hmac.berechne(UUID.randomUUID(), 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 2, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, AntragStatus.EINGEREICHT, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, null, AntragStatus.IN_PRUEFUNG, "Antrag angelegt", "berater-nord", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "anderer Text", "berater-nord", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-sued", zeit, AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit.plusNanos(1000), AuditHmac.ANFANG)).isNotEqualTo(ohne);
        assertThat(hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit, "abc")).isNotEqualTo(ohne);
    }

    @Test
    void anderesSchluesselMaterialErgibtAndereHmacs() {
        AuditHmac anderer = new AuditHmac("ein-ganz-anderer-schluessel-mit-ueber-32-zeichen");

        assertThat(anderer.berechne(id, 1, null, AntragStatus.EINGEREICHT, "Antrag angelegt", "berater-nord", zeit,
                AuditHmac.ANFANG)).isNotEqualTo(basis());
    }

    @Test
    void feldgrenzenSindEindeutigKodiert() {
        // Ohne Längenangabe wären "a|b"+"c" und "a"+"b|c" dasselbe. Hier muss der HMAC verschieden sein.
        String eins = hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "a\nb", "c", zeit, AuditHmac.ANFANG);
        String zwei = hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "a", "b\nc", zeit, AuditHmac.ANFANG);

        assertThat(eins).isNotEqualTo(zwei);
    }

    @Test
    void unterscheidetNullUndLeerenKommentar() {
        String mitNull = hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, null, "x", zeit, AuditHmac.ANFANG);
        String leer = hmac.berechne(id, 1, null, AntragStatus.EINGEREICHT, "", "x", zeit, AuditHmac.ANFANG);

        assertThat(mitNull).isNotEqualTo(leer);
    }

    @Test
    void vergleichtZeitkonstantUndLehntNullAb() {
        assertThat(hmac.gleich("abc", "abc")).isTrue();
        assertThat(hmac.gleich("abc", "abd")).isFalse();
        assertThat(hmac.gleich("abc", null)).isFalse();
    }

    @Test
    void verweigertDenStartMitZuKurzemSchluessel() {
        assertThatThrownBy(() -> new AuditHmac("zu-kurz")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mindestens 32");
        assertThatThrownBy(() -> new AuditHmac(null)).isInstanceOf(IllegalStateException.class);
    }
}
