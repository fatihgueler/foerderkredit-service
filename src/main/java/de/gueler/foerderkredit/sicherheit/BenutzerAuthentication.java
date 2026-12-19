package de.gueler.foerderkredit.sicherheit;

import java.util.Collection;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Das Ergebnis einer erfolgreichen Anmeldung: Der "Principal" ist unser {@link Benutzer}.
 * Dadurch können Controller ihn mit {@code @AuthenticationPrincipal Benutzer benutzer}
 * bekommen, ohne selbst im Token zu lesen.
 */
public class BenutzerAuthentication extends AbstractAuthenticationToken {

    private final Benutzer benutzer;
    private final Jwt token;

    public BenutzerAuthentication(Benutzer benutzer, Jwt token, Collection<? extends GrantedAuthority> authorities) {
        super(authorities);
        this.benutzer = benutzer;
        this.token = token;
        setAuthenticated(true);
    }

    @Override
    public Object getPrincipal() {
        return benutzer;
    }

    @Override
    public Object getCredentials() {
        return token;
    }

    @Override
    public String getName() {
        return benutzer.kennung();
    }
}
