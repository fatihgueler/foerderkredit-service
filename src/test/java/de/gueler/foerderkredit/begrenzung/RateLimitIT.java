package de.gueler.foerderkredit.begrenzung;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.gueler.foerderkredit.sicherheit.Rolle;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Rate Limiting mit niedrigen Grenzen gegen eine echte PostgreSQL. Jeder Test nutzt eigene Benutzer. */
@SpringBootTest(properties = {
        "foerderkredit.begrenzung.fenster=PT1H",
        "foerderkredit.begrenzung.lesen-pro-fenster=10",
        "foerderkredit.begrenzung.schreiben-pro-fenster=5",
        "foerderkredit.begrenzung.anonym-pro-fenster=3",
        "foerderkredit.begrenzung.max-body-bytes=2000"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class RateLimitIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RateLimitService rateLimitService;

    private static de.gueler.foerderkredit.sicherheit.BenutzerAuthentication neuerBenutzer() {
        return TestBenutzer.anmeldung("limit-" + UUID.randomUUID(), null, Rolle.FOERDERBANK_SACHBEARBEITER);
    }

    private int lesen(de.gueler.foerderkredit.sicherheit.BenutzerAuthentication wer) throws Exception {
        return mockMvc.perform(get("/api/foerderprogramme").with(authentication(wer))).andReturn().getResponse().getStatus();
    }

    @Test
    void nachDemLimitKommt429MitRetryAfterUndProblemJson() throws Exception {
        var wer = neuerBenutzer();
        for (int i = 1; i <= 10; i++) {
            assertThat(lesen(wer)).as("Anfrage %d", i).isEqualTo(200);
        }

        MvcResult elfte = mockMvc.perform(get("/api/foerderprogramme").with(authentication(wer))).andReturn();

        assertThat(elfte.getResponse().getStatus()).isEqualTo(429);
        assertThat(elfte.getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(Long.parseLong(elfte.getResponse().getHeader("Retry-After"))).isBetween(1L, 3600L);
        assertThat(elfte.getResponse().getHeader("X-RateLimit-Limit")).isEqualTo("10");
        assertThat(elfte.getResponse().getContentAsString()).contains("Zu viele Anfragen");
    }

    @Test
    void dasLimitGiltJeBenutzerEinAndererBenutzerIstNichtBetroffen() throws Exception {
        var vielAnfrager = neuerBenutzer();
        for (int i = 0; i < 11; i++) {
            lesen(vielAnfrager);
        }
        assertThat(lesen(vielAnfrager)).isEqualTo(429);
        assertThat(lesen(neuerBenutzer())).isEqualTo(200);
    }

    @Test
    void schreibenUndLesenHabenGetrennteZaehler() throws Exception {
        var wer = neuerBenutzer();
        // 5 schreibende Anfragen (fachlich ungültig -> 400, zählen aber trotzdem), die sechste wird begrenzt.
        for (int i = 1; i <= 5; i++) {
            int code = mockMvc.perform(post("/api/antraege/{id}/pruefung", UUID.randomUUID()).with(authentication(wer)))
                    .andReturn().getResponse().getStatus();
            assertThat(code).as("schreibende Anfrage %d", i).isNotEqualTo(429);
        }
        assertThat(mockMvc.perform(post("/api/antraege/{id}/pruefung", UUID.randomUUID()).with(authentication(wer)))
                .andReturn().getResponse().getStatus()).isEqualTo(429);
        // Lesen ist davon unberührt.
        assertThat(lesen(wer)).isEqualTo(200);
    }

    @Test
    void anfragenOhneAnmeldungWerdenNachIpBegrenzt() throws Exception {
        String ip = "203.0.113." + (1 + (int) (Math.random() * 200));
        List<Integer> codes = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            codes.add(mockMvc.perform(get("/api/foerderprogramme").with(r -> {
                r.setRemoteAddr(ip);
                return r;
            })).andReturn().getResponse().getStatus());
        }
        assertThat(codes).containsExactly(401, 401, 401, 429, 429);
    }

    @Test
    void zaehlungIstAtomarBeiGleichzeitigenAnfragen() throws Exception {
        var wer = neuerBenutzer();
        int anfragen = 30;
        ExecutorService pool = Executors.newFixedThreadPool(anfragen);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> ergebnisse = new ArrayList<>();
        for (int i = 0; i < anfragen; i++) {
            ergebnisse.add(pool.submit(() -> {
                start.await();
                return lesen(wer);
            }));
        }
        start.countDown();
        int ok = 0;
        int begrenzt = 0;
        for (Future<Integer> f : ergebnisse) {
            int code = f.get();
            if (code == 200) {
                ok++;
            } else if (code == 429) {
                begrenzt++;
            }
        }
        pool.shutdown();

        assertThat(ok).as("genau so viele wie erlaubt").isEqualTo(10);
        assertThat(begrenzt).isEqualTo(anfragen - 10);
        assertThat(jdbc.queryForObject("SELECT anzahl FROM ratelimit_zaehler WHERE schluessel = ?", Integer.class,
                "benutzer:" + wer.getName() + ":lesen")).isEqualTo(anfragen);
    }

    @Test
    void aufraeumenLoeschtAlteFensterUndLaesstDasAktuelleStehen() {
        Timestamp alt = Timestamp.from(Instant.now().minusSeconds(3L * 24 * 3600));
        jdbc.update("INSERT INTO ratelimit_zaehler (schluessel, fenster_start, anzahl) VALUES ('alt-test', ?, 7)", alt);
        rateLimitService.pruefe("aktuell-test", 5);

        rateLimitService.raeumeAuf();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM ratelimit_zaehler WHERE schluessel = 'alt-test'",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ratelimit_zaehler WHERE schluessel = 'aktuell-test'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void zuGrosserBodyWirdMit413AbgelehntNochVorDerAnmeldung() throws Exception {
        String gross = "{\"antragstellerName\": \"" + "x".repeat(3000) + "\"}";

        MvcResult ohneAnmeldung = mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON)
                .content(gross)).andReturn();
        MvcResult mitAnmeldung = mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON)
                .content(gross).with(authentication(TestBenutzer.berater("hausbank-nord")))).andReturn();

        assertThat(ohneAnmeldung.getResponse().getStatus()).isEqualTo(413);
        assertThat(mitAnmeldung.getResponse().getStatus()).isEqualTo(413);
        assertThat(mitAnmeldung.getResponse().getContentType()).startsWith("application/problem+json");
    }
}
