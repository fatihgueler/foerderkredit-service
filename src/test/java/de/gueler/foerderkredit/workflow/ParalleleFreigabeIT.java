package de.gueler.foerderkredit.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.Rolle;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.util.ArrayList;
import java.util.List;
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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Pflichttest M9: 20 Freigeber geben GLEICHZEITIG denselben Antrag frei (alle mit demselben If-Match).
 * Erwartung: genau EINE Bewilligung. Alle anderen werden abgewiesen (409 oder 412), nichts ist ein 500,
 * es gibt genau einen BEWILLIGT-Eintrag im Audit-Log, und die Kette bleibt gültig.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ParalleleFreigabeIT {

    private static final int ANZAHL = 20;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final String ANTRAG = """
            {"antragstellerName": "Muster Tischlerei GmbH", "rechtsform": "GMBH", "branche": "HANDWERK",
             "bundesland": "NIEDERSACHSEN", "mitarbeiterAnzahl": 25, "jahresumsatz": 3500000.00,
             "kreditbetrag": 100000.00, "laufzeitJahre": 10, "tilgungsfreieJahre": 1,
             "foerderprogramm": "ENERGIE_SANIERUNG", "verwendungszweck": "Kauf einer CNC-Fräsmaschine"}
            """;

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void zwanzigGleichzeitigeFreigabenErgebenGenauEineBewilligung() throws Exception {
        String id = bereiteAntragZurFreigabeVor();
        // Ab hier steht der Antrag auf WARTET_AUF_FREIGABE, Version 2 (angelegt=0, in Prüfung=1, wartet=2).

        ExecutorService pool = Executors.newFixedThreadPool(ANZAHL);
        CountDownLatch startschuss = new CountDownLatch(1);
        List<Future<Integer>> ergebnisse = new ArrayList<>();
        for (int i = 1; i <= ANZAHL; i++) {
            String freigeber = "freigeber-" + i;
            ergebnisse.add(pool.submit(() -> {
                startschuss.await();
                return mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                                .with(authentication(TestBenutzer.anmeldung(freigeber, null, Rolle.FOERDERBANK_FREIGEBER)))
                                .header("If-Match", "\"2\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"neuerStatus\": \"BEWILLIGT\", \"kommentar\": \"von " + freigeber + "\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        startschuss.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> ergebnis : ergebnisse) {
            codes.add(ergebnis.get());
        }
        pool.shutdown();

        long erfolge = codes.stream().filter(code -> code == 200).count();
        List<Integer> abweisungen = codes.stream().filter(code -> code != 200).toList();
        assertThat(erfolge).as("Statuscodes: %s", codes).isEqualTo(1);
        assertThat(abweisungen).as("Abweisungen: %s", abweisungen).hasSize(ANZAHL - 1)
                .allMatch(code -> code == 409 || code == 412);

        // Genau eine Bewilligung im Audit-Log, Antrag bewilligt, Version 3.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_eintrag WHERE antrag_id = ?::uuid "
                + "AND nach_status = 'BEWILLIGT'", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_eintrag WHERE antrag_id = ?::uuid",
                Integer.class, id)).isEqualTo(4);
        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.status").value("BEWILLIGT"))
                .andExpect(jsonPath("$.version").value(3));
        // Die Kette ist trotz des Ansturms lückenlos und gültig.
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.gueltig").value(true))
                .andExpect(jsonPath("$.geprueft").value(4));
    }

    @Test
    void zwanzigGleichzeitigeStatuswechselMitFrischemIfMatchBleibenEineLueckenloseKette() throws Exception {
        // Auch wenn alle Clients den aktuellen Stand kennen: nur einer gewinnt, die Nummerierung bleibt lückenlos.
        String id = bereiteAntragZurFreigabeVor();

        ExecutorService pool = Executors.newFixedThreadPool(ANZAHL);
        CountDownLatch startschuss = new CountDownLatch(1);
        List<Future<Integer>> ergebnisse = new ArrayList<>();
        for (int i = 1; i <= ANZAHL; i++) {
            String freigeber = "freigeber-" + i;
            String ziel = (i % 2 == 0) ? "ABGELEHNT" : "BEWILLIGT";
            ergebnisse.add(pool.submit(() -> {
                startschuss.await();
                return mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                                .with(authentication(TestBenutzer.anmeldung(freigeber, null, Rolle.FOERDERBANK_FREIGEBER)))
                                .header("If-Match", "\"2\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"neuerStatus\": \"" + ziel + "\"}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        startschuss.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> ergebnis : ergebnisse) {
            codes.add(ergebnis.get());
        }
        pool.shutdown();

        assertThat(codes.stream().filter(code -> code == 200).count()).as("Statuscodes: %s", codes).isEqualTo(1);
        assertThat(codes).allMatch(code -> code == 200 || code == 409 || code == 412);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_eintrag WHERE antrag_id = ?::uuid",
                Integer.class, id)).isEqualTo(4);
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(jsonPath("$.gueltig").value(true));
    }

    private String bereiteAntragZurFreigabeVor() throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .with(authentication(TestBenutzer.berater("hausbank-nord")))
                        .contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(antwort, "$.id");
        statuswechsel(id, "0", "IN_PRUEFUNG");
        statuswechsel(id, "1", "WARTET_AUF_FREIGABE");
        return id;
    }

    private void statuswechsel(String id, String version, String ziel) throws Exception {
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(TestBenutzer.sachbearbeiter()))
                        .header("If-Match", "\"" + version + "\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"" + ziel + "\"}"))
                .andExpect(status().isOk());
    }
}
