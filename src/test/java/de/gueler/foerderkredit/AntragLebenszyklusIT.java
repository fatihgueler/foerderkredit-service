package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.BenutzerAuthentication;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Integrationstest über die ganze Anwendung: echte HTTP-Verarbeitung (MockMvc), echte Sicherheitskette,
 * echte Services, echte Transaktionen, Flyway-Migrationen und eine echte PostgreSQL 16 im Docker-Container.
 *
 * <p>Angemeldet wird mit {@code authentication(...)}: Die Token-Prüfung selbst ist nicht Thema dieses
 * Tests (dafür gibt es {@code TokenPruefungTest} und {@code KeycloakAnmeldungIT}). Die Rollenregeln,
 * Mandantentrennung und ETag-Prüfung laufen aber echt.
 *
 * <p>Ohne laufendes Docker wird der Test übersprungen (nicht rot). In GitHub Actions läuft er.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AntragLebenszyklusIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final String ANTRAG_NIEDERSACHSEN = """
            {
              "antragstellerName": "Muster Tischlerei GmbH",
              "rechtsform": "GMBH",
              "branche": "HANDWERK",
              "bundesland": "NIEDERSACHSEN",
              "mitarbeiterAnzahl": 25,
              "jahresumsatz": 3500000.00,
              "kreditbetrag": 100000.00,
              "laufzeitJahre": 10,
              "tilgungsfreieJahre": 1,
              "foerderprogramm": "ENERGIE_SANIERUNG",
              "verwendungszweck": "Kauf einer CNC-Fräsmaschine"
            }
            """;

    private static final BenutzerAuthentication BERATER_NORD = TestBenutzer.berater("hausbank-nord");
    private static final BenutzerAuthentication BERATER_SUED = TestBenutzer.berater("hausbank-sued");
    private static final BenutzerAuthentication SACHBEARBEITER = TestBenutzer.sachbearbeiter();
    private static final BenutzerAuthentication FREIGEBER = TestBenutzer.freigeber();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Test
    void antragAnlegenPruefenUndBewilligenErzeugtVierHistorieneintraege() throws Exception {
        // 1. Antrag anlegen (Hausbank-Berater)
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        // 2. Prüfen: alle fiktiven Regeln erfüllt
        mockMvc.perform(post("/api/antraege/{id}/pruefung", id).with(authentication(SACHBEARBEITER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.foerderfaehig").value(true))
                .andExpect(jsonPath("$.regelergebnisse.length()").value(5));

        // 3. Sachbearbeiter nimmt in Prüfung und gibt zur Freigabe weiter, Freigeber bewilligt
        wechsleStatus(id, "IN_PRUEFUNG", SACHBEARBEITER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PRUEFUNG"));
        wechsleStatus(id, "WARTET_AUF_FREIGABE", SACHBEARBEITER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("WARTET_AUF_FREIGABE"));
        wechsleStatus(id, "BEWILLIGT", FREIGEBER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BEWILLIGT"));

        // 4. Historie: Anlegen plus drei Statuswechsel, Bearbeiter ist jeweils der angemeldete Benutzer
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].lfdNr").value(1))
                .andExpect(jsonPath("$[0].vonStatus").doesNotExist())
                .andExpect(jsonPath("$[0].nachStatus").value("EINGEREICHT"))
                .andExpect(jsonPath("$[0].bearbeiter").value("berater-hausbank-nord"))
                .andExpect(jsonPath("$[1].vonStatus").value("EINGEREICHT"))
                .andExpect(jsonPath("$[1].nachStatus").value("IN_PRUEFUNG"))
                .andExpect(jsonPath("$[1].bearbeiter").value("sachbearbeiter"))
                .andExpect(jsonPath("$[2].nachStatus").value("WARTET_AUF_FREIGABE"))
                .andExpect(jsonPath("$[3].lfdNr").value(4))
                .andExpect(jsonPath("$[3].vonStatus").value("WARTET_AUF_FREIGABE"))
                .andExpect(jsonPath("$[3].nachStatus").value("BEWILLIGT"))
                .andExpect(jsonPath("$[3].bearbeiter").value("freigeber"));

        // 5. Ein finaler Antrag lässt sich nicht mehr ändern
        wechsleStatus(id, "IN_PRUEFUNG", SACHBEARBEITER).andExpect(status().isConflict());

        // 6. Der Antrag ist in der Liste der bewilligten Anträge zu finden
        mockMvc.perform(get("/api/antraege").param("status", "BEWILLIGT").with(authentication(SACHBEARBEITER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inhalt[?(@.id == '" + id + "')]").exists());
    }

    @Test
    void abgelehnteBewilligungAendertWederStatusNochHistorie() throws Exception {
        // Sitz in Bayern: die fiktive Standortregel ist nicht erfüllt.
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN.replace("NIEDERSACHSEN", "BAYERN"));
        wechsleStatus(id, "IN_PRUEFUNG", SACHBEARBEITER).andExpect(status().isOk());
        wechsleStatus(id, "WARTET_AUF_FREIGABE", SACHBEARBEITER).andExpect(status().isOk());

        wechsleStatus(id, "BEWILLIGT", FREIGEBER)
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.nichtErfuellteRegeln[0].regelName").value("Standort"));

        // Rollback: Status ist unverändert, es gibt keinen zweiten Audit-Eintrag.
        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.status").value("WARTET_AUF_FREIGABE"));
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void werGeprueftHatDarfNichtFreigebenAuchMitBeidenRollen() throws Exception {
        BenutzerAuthentication beides = TestBenutzer.sachbearbeiterUndFreigeber();
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);
        wechsleStatus(id, "IN_PRUEFUNG", beides).andExpect(status().isOk());
        wechsleStatus(id, "WARTET_AUF_FREIGABE", beides).andExpect(status().isOk());

        // Dieselbe Person darf nicht freigeben: 403, nichts ändert sich.
        wechsleStatus(id, "BEWILLIGT", beides)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Vier-Augen-Prinzip")));
        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.status").value("WARTET_AUF_FREIGABE"));
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.length()").value(3));

        // Eine andere Person mit Freigeber-Rolle darf.
        wechsleStatus(id, "BEWILLIGT", FREIGEBER).andExpect(status().isOk());
    }

    @Test
    void inPruefungKannNichtDirektBewilligtWerden() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);
        wechsleStatus(id, "IN_PRUEFUNG", SACHBEARBEITER).andExpect(status().isOk());

        wechsleStatus(id, "BEWILLIGT", FREIGEBER).andExpect(status().isConflict());
    }

    @Test
    void liefertTilgungsplanFuerGespeichertenAntrag() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        // Zins 2,1 % kommt aus dem Programm ENERGIE_SANIERUNG. Die Werte stammen aus einer unabhängigen
        // Nachrechnung (Python, Decimal, monatlich gerundet; dieselbe Rechnung ergibt für 4,0 % die
        // früher geprüften 1104,10 und 23242,34).
        mockMvc.perform(get("/api/antraege/{id}/tilgungsplan", id).with(authentication(BERATER_NORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.raten.length()").value(120))
                .andExpect(jsonPath("$.raten[12].rate").value(1016.99))
                .andExpect(jsonPath("$.raten[119].restschuld").value(0.00))
                .andExpect(jsonPath("$.gesamtZinsen").value(11934.76));
    }

    // ---- Förderprogramme (neu in M9) ----

    @Test
    void listetDieDreiFiktivenFoerderprogramme() throws Exception {
        mockMvc.perform(get("/api/foerderprogramme").with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.code == 'DIGITALISIERUNG')].zinssatzProzent").value(2.8))
                .andExpect(jsonPath("$[?(@.code == 'EXISTENZGRUENDUNG')].hoechstbetrag").value(150000.0));
    }

    @Test
    void zinssatzKommtAusDemProgrammAuchWennDerRequestEinenAnderenMitschickt() throws Exception {
        String json = ANTRAG_NIEDERSACHSEN.replace("\"verwendungszweck\"",
                "\"sollzinsProzent\": 0.001, \"verwendungszweck\"");

        mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sollzinsProzent").value(2.1))
                .andExpect(jsonPath("$.foerderprogramm").value("ENERGIE_SANIERUNG"));
    }

    @Test
    void zinssatzEinesBestehendenAntragsAendertSichNichtWennDasProgrammTeurerWird() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        // Fremdeingriff in die Datenbank (z. B. eine spätere Migration): Das Programm wird teurer.
        jdbcTemplate.update("UPDATE foerderprogramm SET zinssatz_prozent = 9.900 WHERE code = 'ENERGIE_SANIERUNG'");
        try {
            mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(BERATER_NORD)))
                    .andExpect(jsonPath("$.sollzinsProzent").value(2.1));
            // Ein NEUER Antrag bekommt dagegen den neuen Zins.
            String json = ANTRAG_NIEDERSACHSEN;
            mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                            .contentType(MediaType.APPLICATION_JSON).content(json))
                    .andExpect(jsonPath("$.sollzinsProzent").value(9.9));
        } finally {
            jdbcTemplate.update("UPDATE foerderprogramm SET zinssatz_prozent = 2.100 WHERE code = 'ENERGIE_SANIERUNG'");
        }
    }

    @Test
    void unbekanntesProgrammLiefert400() throws Exception {
        mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ANTRAG_NIEDERSACHSEN.replace("ENERGIE_SANIERUNG", "GIBT_ES_NICHT")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Unbekanntes Förderprogramm"));
    }

    @Test
    void fehlendesProgrammLiefert400() throws Exception {
        mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ANTRAG_NIEDERSACHSEN.replace("\"foerderprogramm\": \"ENERGIE_SANIERUNG\",", "")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void betragUeberDemHoechstbetragDesProgrammsLiefert422() throws Exception {
        // DIGITALISIERUNG: höchstens 250.000 EUR, Laufzeit 2 bis 8 Jahre.
        String json = ANTRAG_NIEDERSACHSEN.replace("ENERGIE_SANIERUNG", "DIGITALISIERUNG")
                .replace("100000.00", "250000.01").replace("\"laufzeitJahre\": 10", "\"laufzeitJahre\": 9");

        mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.verstoesse.length()").value(2));
    }

    // ---- Mandantentrennung ----

    @Test
    void beraterEinerAnderenHausbankBekommtUeberallNotFound() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(BERATER_SUED)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/antraege/{id}/tilgungsplan", id).with(authentication(BERATER_SUED)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(BERATER_SUED)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/antraege/{id}/pruefung", id).with(authentication(BERATER_SUED)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id).with(authentication(BERATER_SUED))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"ZURUECKGEZOGEN\"}"))
                .andExpect(status().isNotFound());

        // Der Antrag ist unverändert.
        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(BERATER_NORD)))
                .andExpect(jsonPath("$.status").value("EINGEREICHT"));
    }

    @Test
    void listeEnthaeltFuerBeraterNurAntraegeDerEigenenHausbank() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        mockMvc.perform(get("/api/antraege").param("size", "100").with(authentication(BERATER_SUED)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inhalt[?(@.id == '" + id + "')]").doesNotExist())
                .andExpect(jsonPath("$.inhalt[?(@.hausbankId != 'hausbank-sued')]").doesNotExist());
        mockMvc.perform(get("/api/antraege").param("size", "100").with(authentication(BERATER_NORD)))
                .andExpect(jsonPath("$.inhalt[?(@.id == '" + id + "')]").exists());
        // Die Förderbank sieht die Anträge aller Hausbanken.
        mockMvc.perform(get("/api/antraege").param("size", "100").with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.inhalt[?(@.id == '" + id + "')]").exists());
    }

    @Test
    void hausbankKommtAusDemTokenAuchWennDerBodyEineAndereBehauptet() throws Exception {
        String json = ANTRAG_NIEDERSACHSEN.replace("\"antragstellerName\"",
                "\"hausbankId\": \"hausbank-sued\", \"antragstellerName\"");

        mockMvc.perform(post("/api/antraege").with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hausbankId").value("hausbank-nord"));
    }

    // ---- Bearbeiter nur aus dem Token ----

    @Test
    void bearbeiterImBodyWirdIgnoriertUndDerTokenBenutzerStehtImAudit() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);
        String etag = leseEtag(id);

        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id).with(authentication(SACHBEARBEITER))
                        .header("If-Match", etag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"IN_PRUEFUNG\", \"bearbeiter\": \"chef.vom.dienst\"}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(SACHBEARBEITER)))
                // [0] ist der Eintrag "Antrag angelegt", [1] der Statuswechsel.
                .andExpect(jsonPath("$[1].bearbeiter").value("sachbearbeiter"));
    }

    // ---- ETag und If-Match ----

    @Test
    void lesenLiefertEtagUndAenderungBrauchtIfMatch() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);

        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(SACHBEARBEITER)))
                .andExpect(header().string("ETag", "\"0\""));

        // Ohne If-Match: 428
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id).with(authentication(SACHBEARBEITER))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"IN_PRUEFUNG\"}"))
                .andExpect(status().isPreconditionRequired());

        // Mit richtigem If-Match: 200 und das neue ETag
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id).with(authentication(SACHBEARBEITER))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"IN_PRUEFUNG\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""));
    }

    @Test
    void veraltetesIfMatchLiefert412OhneAenderung() throws Exception {
        String id = legeAntragAn(ANTRAG_NIEDERSACHSEN);
        // Jemand anderes hat den Antrag inzwischen geändert (Version 0 -> 1).
        wechsleStatus(id, "IN_PRUEFUNG", SACHBEARBEITER).andExpect(status().isOk());

        // Der Browser kennt noch Version 0.
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id).with(authentication(SACHBEARBEITER))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"RUECKFRAGE\"}"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.aktuelleVersion").value(1));

        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(SACHBEARBEITER)))
                .andExpect(jsonPath("$.status").value("IN_PRUEFUNG"));
    }

    // ---- Hilfsmethoden ----

    private String legeAntragAn(String json) throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .with(authentication(BERATER_NORD))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isCreated())
                .andExpect(header().string("ETag", "\"0\""))
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(antwort, "$.id");
        assertThat(id).isNotBlank();
        return id;
    }

    /** Liest den Antrag und gibt das ETag zurück, so wie es ein Client vor einer Änderung tun würde. */
    private String leseEtag(String id) throws Exception {
        return mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(SACHBEARBEITER)))
                .andReturn().getResponse().getHeader("ETag");
    }

    private ResultActions wechsleStatus(String id, String neuerStatus, BenutzerAuthentication benutzer) throws Exception {
        return mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                .with(authentication(benutzer))
                .header("If-Match", leseEtag(id))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"neuerStatus": "%s", "kommentar": "Integrationstest"}
                        """.formatted(neuerStatus)));
    }
}
