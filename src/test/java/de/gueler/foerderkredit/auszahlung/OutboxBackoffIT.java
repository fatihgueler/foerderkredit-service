package de.gueler.foerderkredit.auszahlung;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Backoff: Nach einem Fehlversuch ist die Nachricht erst nach der Wartezeit wieder fällig. */
@SpringBootTest(properties = "foerderkredit.auszahlung.backoff-basis=PT1H")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class OutboxBackoffIT {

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
    private OutboxVerarbeiter verarbeiter;
    @Autowired
    private SimulierterZahlungsdienst zahlungsdienst;

    @Test
    void nachFehlversuchIstDieNachrichtErstNachDerWartezeitWiederFaellig() throws Exception {
        zahlungsdienst.setzeFehlschlaegeVorErfolg(1);
        String antragId = BewilligterAntrag.legeAn(mockMvc, BewilligterAntrag.BEISPIEL_IBAN);
        mockMvc.perform(post("/api/antraege/{id}/auszahlung", antragId)
                .with(authentication(TestBenutzer.freigeber())).header("Idempotency-Key", UUID.randomUUID().toString()));

        assertThat(verarbeiter.verarbeiteNaechste()).as("erster Versuch scheitert").isTrue();
        assertThat(verarbeiter.verarbeiteNaechste()).as("noch nicht fällig (Wartezeit 1 Stunde)").isFalse();

        Timestamp naechster = jdbc.queryForObject("SELECT o.naechster_versuch FROM outbox_nachricht o "
                + "JOIN auszahlung a ON a.id = o.auszahlung_id WHERE a.antrag_id = ?::uuid", Timestamp.class, antragId);
        assertThat(naechster.toInstant()).isAfter(Instant.now().plus(Duration.ofMinutes(59)));

        // Wird die Nachricht fällig (hier: Zeit per SQL vorgestellt), klappt der zweite Versuch.
        jdbc.update("UPDATE outbox_nachricht SET naechster_versuch = now() - interval '1 second' "
                + "WHERE auszahlung_id IN (SELECT id FROM auszahlung WHERE antrag_id = ?::uuid)", antragId);
        assertThat(verarbeiter.verarbeiteNaechste()).isTrue();
        assertThat(jdbc.queryForObject("SELECT status FROM antrag WHERE id = ?::uuid", String.class, antragId))
                .isEqualTo("AUSGEZAHLT");
    }
}
