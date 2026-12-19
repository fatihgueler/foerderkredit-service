package de.gueler.foerderkredit.iban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Die IBAN steht verschlüsselt in der Datenbank und kommt nur maskiert aus der API. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class IbanSpeicherungIT {

    private static final String IBAN = "DE89370400440532013000";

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
    private IbanSchutz ibanSchutz;

    private String antrag(String ibanFeld) {
        return """
                {"antragstellerName": "Muster Tischlerei GmbH", "rechtsform": "GMBH", "branche": "HANDWERK",
                 "bundesland": "NIEDERSACHSEN", "mitarbeiterAnzahl": 25, "jahresumsatz": 3500000.00,
                 "kreditbetrag": 100000.00, "laufzeitJahre": 10, "tilgungsfreieJahre": 1,
                 "foerderprogramm": "ENERGIE_SANIERUNG", "verwendungszweck": "Kauf einer CNC-Fräsmaschine"%s}
                """.formatted(ibanFeld);
    }

    @Test
    void ibanLiegtVerschluesseltInDerDatenbankUndKommtNurMaskiertZurueck() throws Exception {
        String body = mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON)
                        .content(antrag(", \"iban\": \"DE89 3704 0044 0532 0130 00\""))
                        .with(authentication(TestBenutzer.berater("hausbank-nord"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ibanMaske").value("DE89 **** **** **** **30 00"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("0532013000").doesNotContain("0532 0130");
        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));
        // Das ETag/die Version der Antwort muss zur Datenbank passen, sonst scheitert die erste Änderung mit 412.
        assertThat(JsonPath.<Integer>read(body, "$.version"))
                .isEqualTo(jdbc.queryForObject("SELECT version FROM antrag WHERE id = ?", Integer.class, id));

        // Auch beim Lesen nur maskiert.
        String gelesen = mockMvc.perform(get("/api/antraege/" + id)
                        .with(authentication(TestBenutzer.sachbearbeiter())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ibanMaske").value("DE89 **** **** **** **30 00"))
                .andReturn().getResponse().getContentAsString();
        assertThat(gelesen).doesNotContain("0532013000");

        // In der Datenbank: kein Klartext, aber entschlüsselbar mit Schlüsselversion und Antrags-ID.
        byte[] chiffre = jdbc.queryForObject("SELECT iban_verschluesselt FROM antrag WHERE id = ?", byte[].class, id);
        Integer version = jdbc.queryForObject("SELECT iban_schluessel_version FROM antrag WHERE id = ?", Integer.class, id);
        assertThat(new String(chiffre, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("DE89");
        assertThat(ibanSchutz.entschluessele(chiffre, version, id)).isEqualTo(IBAN);
        // Klartext taucht in keiner Textspalte der Zeile auf.
        Integer treffer = jdbc.queryForObject(
                "SELECT count(*) FROM antrag WHERE id = ? AND antrag::text LIKE '%0532013000%'", Integer.class, id);
        assertThat(treffer).isZero();
    }

    @Test
    void antragOhneIbanIstWeiterhinMoeglich() throws Exception {
        mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON).content(antrag(""))
                        .with(authentication(TestBenutzer.berater("hausbank-nord"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ibanMaske").doesNotExist());
    }

    @Test
    void ungueltigeIbanWirdMit400AbgelehntUndNichtInDerAntwortWiederholt() throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON)
                        .content(antrag(", \"iban\": \"DE89370400440532013001\""))
                        .with(authentication(TestBenutzer.berater("hausbank-nord"))))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        assertThat(antwort).doesNotContain("0532013001");
    }
}
