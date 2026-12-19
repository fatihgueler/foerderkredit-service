package de.gueler.foerderkredit.sicherheit;

import static org.mockito.Mockito.mock;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/**
 * Für {@code @WebMvcTest}: Lädt die echten Sicherheitsregeln und Fehlerantworten.
 * Den JwtDecoder ersetzt ein Mock, denn diese Tests melden den Benutzer direkt an
 * ({@code authentication(...)}) und prüfen keine Tokens.
 *
 * <p>Nutzung: {@code @WebMvcTest(X.class) @Import(SicherheitsTestKonfiguration.class)}.
 */
@TestConfiguration
@Import({SicherheitsKonfiguration.class, ProblemFehlerAntworten.class})
public class SicherheitsTestKonfiguration {

    @Bean
    @Primary
    JwtDecoder testJwtDecoder() {
        return mock(JwtDecoder.class);
    }
}
