package de.gueler.foerderkredit.iban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Unit-Test ohne Spring: Verschlüsselung, Maskierung und Prüfziffer. */
class IbanSchutzTest {

    /** Öffentliche Beispiel-IBAN aus der IBAN-Dokumentation (kein echtes Konto). */
    private static final String IBAN = "DE89370400440532013000";

    private static String schluessel(int fuellwert) {
        byte[] b = new byte[32];
        Arrays.fill(b, (byte) fuellwert);
        return Base64.getEncoder().encodeToString(b);
    }

    private static IbanSchutz schutz(int aktuell, Map<Integer, String> schluessel) {
        return new IbanSchutz(new IbanEinstellungen(aktuell, schluessel));
    }

    @Test
    void verschluesselnUndEntschluesselnErgibtDieOriginalIban() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1)));
        UUID id = UUID.randomUUID();

        IbanSchutz.Verschluesselt v = schutz.verschluessele("de89 3704 0044 0532 0130 00", id);

        assertThat(schutz.entschluessele(v.daten(), v.schluesselVersion(), id)).isEqualTo(IBAN);
        assertThat(v.schluesselVersion()).isEqualTo(1);
    }

    @Test
    void chiffreEnthaeltDieIbanNichtImKlartext() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1)));
        byte[] daten = schutz.verschluessele(IBAN, UUID.randomUUID()).daten();

        assertThat(new String(daten, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("DE89");
        assertThat(new String(daten, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("0532013000");
    }

    @Test
    void gleicheIbanErgibtJedesMalAnderesChiffratWegenZufaelligemNonce() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1)));
        UUID id = UUID.randomUUID();

        assertThat(schutz.verschluessele(IBAN, id).daten()).isNotEqualTo(schutz.verschluessele(IBAN, id).daten());
    }

    @Test
    void veraendertesChiffratWirdAbgelehnt() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1)));
        UUID id = UUID.randomUUID();
        IbanSchutz.Verschluesselt v = schutz.verschluessele(IBAN, id);
        byte[] kaputt = v.daten().clone();
        kaputt[kaputt.length - 1] ^= 1;

        assertThatThrownBy(() -> schutz.entschluessele(kaputt, 1, id)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void chiffratEinesAnderenAntragsLaesstSichNichtEntschluesseln() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1)));
        IbanSchutz.Verschluesselt v = schutz.verschluessele(IBAN, UUID.randomUUID());

        assertThatThrownBy(() -> schutz.entschluessele(v.daten(), 1, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void schluesselRotationAlteIbanBleibtMitAltemSchluesselLesbar() {
        UUID id = UUID.randomUUID();
        IbanSchutz alt = schutz(1, Map.of(1, schluessel(1)));
        IbanSchutz.Verschluesselt v1 = alt.verschluessele(IBAN, id);

        IbanSchutz neu = schutz(2, Map.of(1, schluessel(1), 2, schluessel(2)));
        IbanSchutz.Verschluesselt v2 = neu.verschluessele(IBAN, id);

        assertThat(v1.schluesselVersion()).isEqualTo(1);
        assertThat(v2.schluesselVersion()).isEqualTo(2);
        assertThat(neu.entschluessele(v1.daten(), 1, id)).isEqualTo(IBAN);
        assertThat(neu.entschluessele(v2.daten(), 2, id)).isEqualTo(IBAN);
        // Mit dem falschen Schlüssel klappt es nicht.
        assertThatThrownBy(() -> neu.entschluessele(v2.daten(), 1, id)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void leereSchluesselVersionWirdIgnoriert() {
        IbanSchutz schutz = schutz(1, Map.of(1, schluessel(1), 2, ""));
        assertThat(schutz.verschluessele(IBAN, UUID.randomUUID()).schluesselVersion()).isEqualTo(1);
    }

    @Test
    void startAbbruchBeiFehlenderOderFalscherSchluessellaenge() {
        assertThatThrownBy(() -> schutz(1, Map.of())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> schutz(1, Map.of(1, Base64.getEncoder().encodeToString(new byte[16]))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("256 Bit");
        assertThatThrownBy(() -> schutz(1, Map.of(1, "kein base64!!")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> schutz(2, Map.of(1, schluessel(1)))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void fehlermeldungenUndToStringVerratenNieDenSchluessel() {
        String s = schluessel(7);
        IbanEinstellungen e = new IbanEinstellungen(1, Map.of(1, s));
        assertThat(e.toString()).doesNotContain(s);
        assertThat(schutz(1, Map.of(1, s)).verschluessele(IBAN, UUID.randomUUID()).toString())
                .contains("DE89 **** **** **** **30 00")
                .doesNotContain("0532013000");
    }

    @Test
    void maskiertNurErsteUndLetzteVierZeichen() {
        assertThat(IbanSchutz.maskiere(IBAN)).isEqualTo("DE89 **** **** **** **30 00");
        assertThat(IbanSchutz.maskiere("de89 3704 0044 0532 0130 00")).isEqualTo("DE89 **** **** **** **30 00");
        assertThat(IbanSchutz.maskiere("DE1")).isEqualTo("****");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DE89370400440532013000", "de89 3704 0044 0532 0130 00",
            "GB82WEST12345698765432", "FR1420041010050500013M02606"})
    void erkenntGueltigeIbans(String iban) {
        assertThat(IbanSchutz.istGueltig(iban)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "DE89370400440532013001", "DE8937040044053201300", "XX", "1234567890",
            "DE89 3704 0044 0532 0130 0A", "DE89370400440532013000; DROP TABLE antrag"})
    void lehntUngueltigeIbansAb(String iban) {
        assertThat(IbanSchutz.istGueltig(iban)).isFalse();
    }
}
