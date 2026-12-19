package de.gueler.foerderkredit.idempotenz;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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

/** Idempotency-Key beim Anlegen eines Antrags, auch bei gleichzeitigen Anfragen. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class IdempotenzAnlegenIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static String antrag(String name) {
        return """
                {"antragstellerName": "%s", "rechtsform": "GMBH", "branche": "HANDWERK",
                 "bundesland": "NIEDERSACHSEN", "mitarbeiterAnzahl": 25, "jahresumsatz": 3500000.00,
                 "kreditbetrag": 100000.00, "laufzeitJahre": 10, "tilgungsfreieJahre": 1,
                 "foerderprogramm": "ENERGIE_SANIERUNG", "verwendungszweck": "Kauf einer CNC-Fräsmaschine"}
                """.formatted(name);
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    private MvcResult sende(String key, String body, String hausbank) throws Exception {
        var anfrage = post("/api/antraege").contentType(MediaType.APPLICATION_JSON).content(body)
                .with(authentication(TestBenutzer.berater(hausbank)));
        if (key != null) {
            anfrage.header("Idempotency-Key", key);
        }
        return mockMvc.perform(anfrage).andReturn();
    }

    private int anzahl(String name) {
        return jdbc.queryForObject("SELECT count(*) FROM antrag WHERE antragsteller_name = ?", Integer.class, name);
    }

    @Test
    void wiederholungMitGleichemSchluesselLegtKeinenZweitenAntragAnUndLiefertDenErsten() throws Exception {
        String name = "Wiederholung " + UUID.randomUUID();
        String key = UUID.randomUUID().toString();

        MvcResult erste = sende(key, antrag(name), "hausbank-nord");
        MvcResult zweite = sende(key, antrag(name), "hausbank-nord");

        assertThat(erste.getResponse().getStatus()).isEqualTo(201);
        assertThat(erste.getResponse().getHeader("Idempotency-Replayed")).isNull();
        assertThat(zweite.getResponse().getStatus()).isEqualTo(201);
        assertThat(zweite.getResponse().getHeader("Idempotency-Replayed")).isEqualTo("true");
        assertThat(JsonPath.<String>read(zweite.getResponse().getContentAsString(), "$.id"))
                .isEqualTo(JsonPath.<String>read(erste.getResponse().getContentAsString(), "$.id"));
        assertThat(anzahl(name)).isEqualTo(1);
        // Auch nur ein Audit-Eintrag (Anlegen), nicht zwei.
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_eintrag WHERE antrag_id = ?::uuid",
                Integer.class, JsonPath.<String>read(erste.getResponse().getContentAsString(), "$.id"))).isEqualTo(1);
    }

    @Test
    void zwanzigGleichzeitigeAnfragenMitGleichemSchluesselLegenGenauEinenAntragAn() throws Exception {
        String name = "Parallel " + UUID.randomUUID();
        String key = UUID.randomUUID().toString();
        int anzahlAnfragen = 20;

        ExecutorService pool = Executors.newFixedThreadPool(anzahlAnfragen);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MvcResult>> ergebnisse = new ArrayList<>();
        for (int i = 0; i < anzahlAnfragen; i++) {
            ergebnisse.add(pool.submit(() -> {
                start.await();
                return sende(key, antrag(name), "hausbank-nord");
            }));
        }
        start.countDown();
        Set<String> ids = new java.util.HashSet<>();
        int ersteAntworten = 0;
        for (Future<MvcResult> f : ergebnisse) {
            MvcResult r = f.get();
            assertThat(r.getResponse().getStatus()).isEqualTo(201);
            ids.add(JsonPath.read(r.getResponse().getContentAsString(), "$.id"));
            if (r.getResponse().getHeader("Idempotency-Replayed") == null) {
                ersteAntworten++;
            }
        }
        pool.shutdown();

        assertThat(ids).hasSize(1);
        assertThat(ersteAntworten).isEqualTo(1);
        assertThat(anzahl(name)).isEqualTo(1);
    }

    @Test
    void gleicherSchluesselMitAndererAnfrageWirdMit422AbgelehntUndLegtNichtsAn() throws Exception {
        String key = UUID.randomUUID().toString();
        String name = "Erste " + UUID.randomUUID();
        String anderer = "Andere " + UUID.randomUUID();
        assertThat(sende(key, antrag(name), "hausbank-nord").getResponse().getStatus()).isEqualTo(201);

        MvcResult konflikt = sende(key, antrag(anderer), "hausbank-nord");

        assertThat(konflikt.getResponse().getStatus()).isEqualTo(422);
        assertThat(konflikt.getResponse().getContentAsString()).contains("Idempotency-Key");
        assertThat(anzahl(anderer)).isZero();
    }

    @Test
    void ohneSchluesselLegtJedeAnfrageEinenNeuenAntragAn() throws Exception {
        String name = "Ohne Schluessel " + UUID.randomUUID();
        sende(null, antrag(name), "hausbank-nord");
        sende(null, antrag(name), "hausbank-nord");
        assertThat(anzahl(name)).isEqualTo(2);
    }

    @Test
    void derSchluesselGiltJeBenutzerZweiBenutzerStoerenSichNicht() throws Exception {
        String key = UUID.randomUUID().toString();
        String name = "Zwei Banken " + UUID.randomUUID();
        MvcResult nord = sende(key, antrag(name), "hausbank-nord");
        MvcResult sued = sende(key, antrag(name), "hausbank-sued");

        assertThat(nord.getResponse().getStatus()).isEqualTo(201);
        assertThat(sued.getResponse().getStatus()).isEqualTo(201);
        assertThat(sued.getResponse().getHeader("Idempotency-Replayed")).isNull();
        assertThat(anzahl(name)).isEqualTo(2);
    }

    @Test
    void ungueltigerSchluesselWirdMit400AbgelehntUndLegtNichtsAn() throws Exception {
        String name = "Ungueltig " + UUID.randomUUID();
        assertThat(sende("kurz", antrag(name), "hausbank-nord").getResponse().getStatus()).isEqualTo(400);
        assertThat(sende("mit Leerzeichen und ; Sonderzeichen", antrag(name), "hausbank-nord").getResponse().getStatus())
                .isEqualTo(400);
        assertThat(anzahl(name)).isZero();
    }

    @Test
    void scheitertDieAnfrageNachDerReservierungBleibtDerSchluesselFreiUndEineKorrekteWiederholungKlappt() throws Exception {
        // Ungültiges Programm -> 400. Die Reservierung wird zurückgerollt, der Schlüssel ist danach wieder frei.
        String key = UUID.randomUUID().toString();
        String name = "Fehler " + UUID.randomUUID();
        String kaputt = antrag(name).replace("ENERGIE_SANIERUNG", "GIBT_ES_NICHT");

        assertThat(sende(key, kaputt, "hausbank-nord").getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotenz_eintrag WHERE schluessel = ?",
                Integer.class, key)).isZero();
        // Dieselbe Anfrage, jetzt korrekt (anderer Inhalt, gleicher Schlüssel): wird normal angelegt.
        assertThat(sende(key, antrag(name), "hausbank-nord").getResponse().getStatus()).isEqualTo(201);
    }
}
