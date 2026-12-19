package de.gueler.foerderkredit.sicherheit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class JwtZuBenutzerKonverterTest {

    private final TestTokens tokens = new TestTokens();
    private final JwtZuBenutzerKonverter konverter = new JwtZuBenutzerKonverter();

    private BenutzerAuthentication konvertiere(TestTokens.Builder builder) {
        Jwt jwt = tokens.decoder().decode(builder.bauen());
        return konverter.convert(jwt);
    }

    @Test
    void uebersetztBenutzernameRollenUndHausbank() {
        BenutzerAuthentication anmeldung = konvertiere(tokens.token()
                .benutzername("berater-nord").rollen("HAUSBANK_BERATER", "offline_access").gruppen("hausbank-nord"));

        Benutzer benutzer = (Benutzer) anmeldung.getPrincipal();
        assertThat(benutzer.kennung()).isEqualTo("berater-nord");
        assertThat(benutzer.hausbankId()).isEqualTo("hausbank-nord");
        // Unbekannte Rollen wie "offline_access" werden ignoriert.
        assertThat(benutzer.rollen()).containsExactly(Rolle.HAUSBANK_BERATER);
        assertThat(anmeldung.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_HAUSBANK_BERATER");
    }

    @Test
    void foerderbankBenutzerHabenKeineHausbank() {
        Benutzer benutzer = (Benutzer) konvertiere(tokens.token().rollen("FOERDERBANK_FREIGEBER")).getPrincipal();

        assertThat(benutzer.hausbankId()).isNull();
    }

    @Test
    void ignoriertGruppenOhneHausbankPraefix() {
        Benutzer benutzer = (Benutzer) konvertiere(tokens.token()
                .rollen("REVISOR").gruppen("irgendeine-gruppe")).getPrincipal();

        assertThat(benutzer.hausbankId()).isNull();
    }

    @Test
    void lehntBeraterOhneHausbankAb() {
        assertThatThrownBy(() -> konvertiere(tokens.token().rollen("HAUSBANK_BERATER")))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void lehntBeraterMitMehrerenHausbankenAb() {
        assertThatThrownBy(() -> konvertiere(tokens.token()
                .rollen("HAUSBANK_BERATER").gruppen("hausbank-nord", "hausbank-sued")))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void lehntTokenOhneBenutzernamenAb() {
        assertThatThrownBy(() -> konvertiere(tokens.token().benutzername("")))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void tokenOhneBekannteRolleErgibtBenutzerOhneRechte() {
        Benutzer benutzer = (Benutzer) konvertiere(tokens.token().rollen("offline_access")).getPrincipal();

        assertThat(benutzer.rollen()).isEmpty();
    }
}
