package de.gueler.foerderkredit.sicherheit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/** Prüft die Token-Prüfkette mit ECHTEN Signaturen, aber ohne Keycloak. */
class JwtValidierungTest {

    private final TestTokens tokens = new TestTokens();
    private final JwtDecoder decoder = tokens.decoder();

    @Test
    void akzeptiertEinGueltigesToken() {
        Jwt jwt = decoder.decode(tokens.token().bauen());

        assertThat(jwt.getClaimAsString("preferred_username")).isEqualTo("sachbearbeiter");
    }

    @Test
    void lehntTokenMitFremderSignaturAb() {
        String gefaelscht = tokens.token().mitFremdemSchluessel().bauen();

        assertThatThrownBy(() -> decoder.decode(gefaelscht)).isInstanceOf(JwtException.class);
    }

    @Test
    void lehntTokenMitVeraendertemInhaltAb() {
        // Ein Angreifer tauscht den Inhalt (Payload) gegen Admin-Rechte, behält aber die alte Signatur.
        String echt = tokens.token().bauen();
        String[] teile = echt.split("\\.");
        String fremderInhalt = tokens.token().rollen("FOERDERBANK_FREIGEBER").bauen().split("\\.")[1];
        String manipuliert = teile[0] + "." + fremderInhalt + "." + teile[2];

        assertThatThrownBy(() -> decoder.decode(manipuliert)).isInstanceOf(JwtException.class);
    }

    @Test
    void lehntTokenVonFalschemAusstellerAb() {
        String token = tokens.token().issuer("http://boeser-aussteller/realms/foerderkredit").bauen();

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("iss");
    }

    @Test
    void lehntTokenFuerEineAndereAudienceAb() {
        String token = tokens.token().audience("andere-api").bauen();

        assertThatThrownBy(() -> decoder.decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("Audience");
    }

    @Test
    void lehntTokenOhneAudienceAb() {
        String token = tokens.token().audience().bauen();

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void akzeptiertTokenMitMehrerenAudiencesWennUnsereDabeiIst() {
        String token = tokens.token().audience("account", TestTokens.AUDIENCE).bauen();

        assertThat(decoder.decode(token).getAudience()).contains(TestTokens.AUDIENCE);
    }

    @Test
    void lehntAbgelaufenesTokenAb() {
        String token = tokens.token().abgelaufen().bauen();

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void lehntUnsigniertesTokenAb() {
        // alg=none: ohne Signatur. Der Decoder erwartet RS256 und darf das nie akzeptieren.
        String header = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes());
        String inhalt = tokens.token().bauen().split("\\.")[1];

        assertThatThrownBy(() -> decoder.decode(header + "." + inhalt + ".")).isInstanceOf(JwtException.class);
    }
}
