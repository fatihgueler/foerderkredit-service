package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.BenutzerAuthentication;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Negativtests: Jede Rolle an jedem SCHREIBENDEN Endpunkt, dazu "alles verboten" als Standard.
 *
 * <p>Schreibende Endpunkte sind {@code POST /api/antraege} und {@code POST /api/antraege/{id}/statuswechsel}.
 * {@code POST .../pruefung} ändert nichts (reine Berechnung) und gilt als lesend.
 *
 * <p>Jeder abgelehnte Aufruf wird zusätzlich daran geprüft, dass wirklich NICHTS passiert ist
 * (Status unverändert, kein Audit-Eintrag).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ZugriffsrechteIT {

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

    /** Name der Rolle im Test -> Anmeldung. */
    private static final Map<String, Supplier<BenutzerAuthentication>> ROLLEN = Map.of(
            "BERATER", () -> TestBenutzer.berater("hausbank-nord"),
            "SACHBEARBEITER", TestBenutzer::sachbearbeiter,
            "FREIGEBER", TestBenutzer::freigeber,
            "SACHBEARBEITER_UND_FREIGEBER", TestBenutzer::sachbearbeiterUndFreigeber,
            "REVISOR", TestBenutzer::revisor);

    @Autowired
    private MockMvc mockMvc;

    // ---- POST /api/antraege: nur der Hausbank-Berater ----

    @ParameterizedTest(name = "{0} darf keinen Antrag anlegen")
    @ValueSource(strings = {"SACHBEARBEITER", "FREIGEBER", "SACHBEARBEITER_UND_FREIGEBER", "REVISOR"})
    void nurDerBeraterDarfAntraegeAnlegen(String rolle) throws Exception {
        mockMvc.perform(post("/api/antraege").with(authentication(ROLLEN.get(rolle).get()))
                        .contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value("Zugriff verweigert"));
    }

    @Test
    void beraterDarfAntraegeAnlegen() throws Exception {
        mockMvc.perform(post("/api/antraege").with(authentication(ROLLEN.get("BERATER").get()))
                        .contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isCreated());
    }

    @Test
    void anlegenOhneAnmeldungLiefert401() throws Exception {
        mockMvc.perform(post("/api/antraege").contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    // ---- POST /api/antraege/{id}/statuswechsel: Rolle je Zielstatus ----

    /** Jede Zeile ist ein Aufruf, der mit 403 abgelehnt werden MUSS. */
    @ParameterizedTest(name = "{0} darf den Status {1} nicht setzen")
    @CsvSource({
            // Berater darf nur zurückziehen.
            "BERATER, IN_PRUEFUNG", "BERATER, RUECKFRAGE", "BERATER, ABGELEHNT", "BERATER, BEWILLIGT",
            "BERATER, WARTET_AUF_FREIGABE",
            // Sachbearbeiter darf nicht bewilligen.
            "SACHBEARBEITER, BEWILLIGT",
            // Freigeber darf nicht prüfen, nachfragen oder zurückziehen.
            "FREIGEBER, IN_PRUEFUNG", "FREIGEBER, RUECKFRAGE", "FREIGEBER, ZURUECKGEZOGEN",
            "FREIGEBER, WARTET_AUF_FREIGABE",
            // Revisor darf gar nichts ändern.
            "REVISOR, IN_PRUEFUNG", "REVISOR, RUECKFRAGE", "REVISOR, ABGELEHNT", "REVISOR, BEWILLIGT",
            "REVISOR, WARTET_AUF_FREIGABE",
            "REVISOR, ZURUECKGEZOGEN", "REVISOR, EINGEREICHT",
            // Niemand kann nach EINGEREICHT wechseln.
            "BERATER, EINGEREICHT", "SACHBEARBEITER, EINGEREICHT", "FREIGEBER, EINGEREICHT"})
    void statuswechselMitFalscherRolleLiefert403UndAendertNichts(String rolle, String zielstatus) throws Exception {
        String id = legeAntragAn();

        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(ROLLEN.get(rolle).get()))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"" + zielstatus + "\"}"))
                .andExpect(status().isForbidden());

        assertNichtsGeaendert(id);
    }

    @ParameterizedTest(name = "{0} ohne Anmeldung: 401")
    @ValueSource(strings = {"IN_PRUEFUNG", "BEWILLIGT", "ZURUECKGEZOGEN"})
    void statuswechselOhneAnmeldungLiefert401UndAendertNichts(String zielstatus) throws Exception {
        String id = legeAntragAn();

        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"" + zielstatus + "\"}"))
                .andExpect(status().isUnauthorized());

        assertNichtsGeaendert(id);
    }

    @Test
    void erlaubteRollenKommenDurch() throws Exception {
        String id = legeAntragAn();
        // Sachbearbeiter nimmt in Prüfung (Version 0), Beraterin der eigenen Hausbank zieht zurück (Version 1).
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(ROLLEN.get("SACHBEARBEITER").get()))
                        .header("If-Match", "\"0\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"IN_PRUEFUNG\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(ROLLEN.get("BERATER").get()))
                        .header("If-Match", "\"1\"").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"ZURUECKGEZOGEN\"}"))
                .andExpect(status().isOk());
    }

    // ---- Lesende Endpunkte: jede Rolle darf lesen, ohne Anmeldung 401 ----

    @ParameterizedTest(name = "{0} darf lesen")
    @ValueSource(strings = {"BERATER", "SACHBEARBEITER", "FREIGEBER", "SACHBEARBEITER_UND_FREIGEBER", "REVISOR"})
    void jedeRolleDarfLesen(String rolle) throws Exception {
        String id = legeAntragAn();
        BenutzerAuthentication anmeldung = ROLLEN.get(rolle).get();

        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(anmeldung))).andExpect(status().isOk());
        mockMvc.perform(get("/api/antraege").with(authentication(anmeldung))).andExpect(status().isOk());
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(anmeldung))).andExpect(status().isOk());
        mockMvc.perform(get("/api/antraege/{id}/tilgungsplan", id).with(authentication(anmeldung))).andExpect(status().isOk());
        mockMvc.perform(post("/api/antraege/{id}/pruefung", id).with(authentication(anmeldung))).andExpect(status().isOk());
    }

    @ParameterizedTest(name = "{0} darf die Förderprogramme lesen, aber nicht ändern")
    @ValueSource(strings = {"BERATER", "SACHBEARBEITER", "FREIGEBER", "REVISOR"})
    void foerderprogrammeSindLesbarAberNichtAenderbar(String rolle) throws Exception {
        BenutzerAuthentication anmeldung = ROLLEN.get(rolle).get();

        mockMvc.perform(get("/api/foerderprogramme").with(authentication(anmeldung))).andExpect(status().isOk());
        mockMvc.perform(post("/api/foerderprogramme").with(authentication(anmeldung))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/foerderprogramme").with(authentication(anmeldung)))
                .andExpect(status().isForbidden());
    }

    @Test
    void kettenpruefungDarfNurDerRevisor() throws Exception {
        String id = legeAntragAn();

        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gueltig").value(true));
        for (String rolle : new String[] {"BERATER", "SACHBEARBEITER", "FREIGEBER", "SACHBEARBEITER_UND_FREIGEBER"}) {
            mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id)
                            .with(authentication(ROLLEN.get(rolle).get())))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "GET {0} ohne Anmeldung: 401")
    @ValueSource(strings = {"/api/antraege", "/api/foerderprogramme", "/api/antraege/00000000-0000-0000-0000-000000000001",
            "/api/antraege/00000000-0000-0000-0000-000000000001/historie",
            "/api/antraege/00000000-0000-0000-0000-000000000001/tilgungsplan"})
    void lesenOhneAnmeldungLiefert401(String pfad) throws Exception {
        mockMvc.perform(get(pfad)).andExpect(status().isUnauthorized());
    }

    // ---- Standard "alles verboten" ----

    @ParameterizedTest(name = "angemeldet, {0} ist nicht freigegeben: 403")
    @ValueSource(strings = {"/api/unbekannt", "/actuator/env", "/h2-console", "/api", "/"})
    void nichtFreigegebenePfadeSindAuchAngemeldetVerboten(String pfad) throws Exception {
        mockMvc.perform(get(pfad).with(authentication(TestBenutzer.sachbearbeiterUndFreigeber())))
                .andExpect(status().isForbidden());
    }

    @Test
    void nichtFreigegebeneMethodenSindVerboten() throws Exception {
        String id = legeAntragAn();
        // Es gibt kein Löschen und kein Überschreiben, also ist auch keines freigegeben.
        mockMvc.perform(delete("/api/antraege/{id}", id).with(authentication(TestBenutzer.sachbearbeiterUndFreigeber())))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/antraege/{id}", id).with(authentication(TestBenutzer.sachbearbeiterUndFreigeber())))
                .andExpect(status().isForbidden());
        assertNichtsGeaendert(id);
    }

    @Test
    void swaggerIstOhneDemoProfilNichtOffen() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
    }

    // ---- Security-Header ----

    @Test
    void antwortenTragenDieSecurityHeader() throws Exception {
        String id = legeAntragAn();

        mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(header().string("Content-Security-Policy",
                        "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void auchFehlerantwortenTragenDieSecurityHeader() throws Exception {
        mockMvc.perform(get("/api/antraege"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    // ---- Hilfsmethoden ----

    private String legeAntragAn() throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege").with(authentication(ROLLEN.get("BERATER").get()))
                        .contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(antwort, "$.id");
    }

    private void assertNichtsGeaendert(String id) throws Exception {
        String antwort = mockMvc.perform(get("/api/antraege/{id}", id).with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((String) JsonPath.read(antwort, "$.status")).isEqualTo("EINGEREICHT");
        assertThat((Integer) JsonPath.read(antwort, "$.version")).isZero();
        mockMvc.perform(get("/api/antraege/{id}/historie", id).with(authentication(TestBenutzer.revisor())))
                // Genau der Eintrag "Antrag angelegt" (seit M9); jeder weitere wäre eine unerlaubte Änderung.
                .andExpect(jsonPath("$.length()").value(1));
    }
}
