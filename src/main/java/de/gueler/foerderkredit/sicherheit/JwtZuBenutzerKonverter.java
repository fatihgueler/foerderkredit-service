package de.gueler.foerderkredit.sicherheit;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * Übersetzt ein bereits geprüftes Token (Signatur, Issuer, Audience, Ablauf sind schon kontrolliert)
 * in unseren {@link Benutzer}.
 *
 * <p>Gelesen werden: {@code preferred_username}, {@code realm_access.roles} und {@code groups}
 * (Gruppen, die mit {@value #HAUSBANK_GRUPPENPRAEFIX} beginnen, sind die Hausbank).
 */
public class JwtZuBenutzerKonverter implements Converter<Jwt, BenutzerAuthentication> {

    static final String HAUSBANK_GRUPPENPRAEFIX = "hausbank-";

    @Override
    public BenutzerAuthentication convert(Jwt token) {
        String kennung = token.getClaimAsString("preferred_username");
        if (kennung == null || kennung.isBlank()) {
            throw new InvalidBearerTokenException("Im Token fehlt der Benutzername.");
        }

        Set<Rolle> rollen = leseRollen(token);
        String hausbankId = leseHausbank(token);

        // Ein Berater ohne Hausbank könnte nicht einem Mandanten zugeordnet werden.
        // Lieber ablehnen, als ihm versehentlich fremde Anträge zu zeigen.
        if (rollen.contains(Rolle.HAUSBANK_BERATER) && hausbankId == null) {
            throw new InvalidBearerTokenException("Dem Berater ist keine Hausbank zugeordnet.");
        }

        Benutzer benutzer = new Benutzer(kennung, hausbankId, rollen);
        List<SimpleGrantedAuthority> authorities = rollen.stream()
                .map(rolle -> new SimpleGrantedAuthority(rolle.authority()))
                .toList();
        return new BenutzerAuthentication(benutzer, token, authorities);
    }

    private static Set<Rolle> leseRollen(Jwt token) {
        Set<Rolle> rollen = EnumSet.noneOf(Rolle.class);
        Object realmAccess = token.getClaim("realm_access");
        if (realmAccess instanceof Map<?, ?> map && map.get("roles") instanceof List<?> namen) {
            for (Object name : namen) {
                if (name instanceof String text) {
                    Rolle.ausName(text).ifPresent(rollen::add);
                }
            }
        }
        return rollen;
    }

    private static String leseHausbank(Jwt token) {
        List<String> gruppen = token.getClaimAsStringList("groups");
        if (gruppen == null) {
            return null;
        }
        List<String> hausbanken = gruppen.stream()
                .filter(gruppe -> gruppe.startsWith(HAUSBANK_GRUPPENPRAEFIX))
                .toList();
        if (hausbanken.size() > 1) {
            throw new InvalidBearerTokenException("Das Token enthält mehrere Hausbanken.");
        }
        return hausbanken.isEmpty() ? null : hausbanken.get(0);
    }
}
