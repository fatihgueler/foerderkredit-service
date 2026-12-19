package de.gueler.foerderkredit.begrenzung;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;

class RateLimitServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RateLimitService service = new RateLimitService(jdbc,
            new BegrenzungsEinstellungen(true, Duration.ofMinutes(1), 300, 60, 60, 65536));

    @Test
    void erlaubtBisZumLimitUndLehntDanachAb() {
        when(jdbc.queryForObject(any(String.class), eq(Integer.class), any(Object[].class))).thenReturn(5, 6);

        assertThat(service.pruefe("benutzer:a:lesen", 5).erlaubt()).isTrue();
        assertThat(service.pruefe("benutzer:a:lesen", 5).erlaubt()).isFalse();
    }

    @Test
    void retryAfterLiegtInnerhalbDesFensters() {
        when(jdbc.queryForObject(any(String.class), eq(Integer.class), any(Object[].class))).thenReturn(99);

        long sekunden = service.pruefe("x", 1).sekundenBisZurueckgesetzt();

        assertThat(sekunden).isBetween(1L, 60L);
    }

    @Test
    void faelltDieDatenbankAusWirdDieAnfrageDurchgelassen() {
        when(jdbc.queryForObject(any(String.class), eq(Integer.class), any(Object[].class)))
                .thenThrow(new CannotGetJdbcConnectionException("weg"));

        assertThat(service.pruefe("x", 1).erlaubt()).isTrue();
    }
}
