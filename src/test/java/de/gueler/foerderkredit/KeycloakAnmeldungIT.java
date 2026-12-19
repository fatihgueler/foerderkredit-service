package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/**
 * Prüft die Anmeldung Ende zu Ende gegen einen ECHTEN Keycloak 26.6 mit dem Realm aus
 * {@code keycloak/foerderkredit-realm.json}: Token holen, Backend prüft es mit dem echten Schlüssel
 * (JWK-Set von Keycloak), Rollen und Hausbank kommen aus dem echten Token.
 *
 * <p>Das fängt Fehler, die kein Test mit selbst signierten Tokens sieht (falsche Claim-Namen im Realm,
 * fehlende Audience, falsche Gruppen). Der Keycloak-Container braucht Zugriff auf quay.io und startet
 * in etwa einer Minute. Ohne Docker wird der Test übersprungen.
 *
 * <p>Alle Zugangsdaten hier sind Demo-Daten aus dem Demo-Realm.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class KeycloakAnmeldungIT {

    private static final String REALM = "foerderkredit";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.6")
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withCopyFileToContainer(
                    MountableFile.forHostPath("keycloak/foerderkredit-realm.json"),
                    "/opt/keycloak/data/import/foerderkredit-realm.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/" + REALM).forPort(8080).withStartupTimeout(Duration.ofMinutes(4)));

    @DynamicPropertySource
    static void einstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        // Der Issuer im Token richtet sich nach der Adresse, unter der der Test Keycloak anspricht.
        registry.add("foerderkredit.sicherheit.issuer", KeycloakAnmeldungIT::issuer);
        registry.add("foerderkredit.sicherheit.jwk-set-uri",
                () -> issuer() + "/protocol/openid-connect/certs");
    }

    private static String issuer() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080) + "/realms/" + REALM;
    }

    private static final String ANTRAG = """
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

    @Autowired
    private MockMvc mockMvc;

    /** Holt ein echtes Token wie die Demo-Kommandozeile (nur für Tests und lokale Demo). */
    private static String token(String benutzer) throws Exception {
        String body = "grant_type=password&client_id=foerderkredit-demo-cli&username=" + benutzer
                + "&password=demo-passwort";
        HttpResponse<String> antwort = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(issuer() + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(antwort.statusCode()).as("Token für %s: %s", benutzer, antwort.body()).isEqualTo(200);
        return JsonPath.read(antwort.body(), "$.access_token");
    }

    private static String bearer(String benutzer) throws Exception {
        return "Bearer " + token(benutzer);
    }

    private String legeAntragAn(String benutzer) throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .header("Authorization", bearer(benutzer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ANTRAG))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(antwort, "$.id");
    }

    @Test
    void ohneTokenIst401() throws Exception {
        mockMvc.perform(get("/api/antraege")).andExpect(status().isUnauthorized());
    }

    @Test
    void echtesBeraterTokenLegtAntragFuerSeineHausbankAn() throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .header("Authorization", bearer("berater-nord"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ANTRAG))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(antwort, "$.hausbankId")).isEqualTo("hausbank-nord");
    }

    @Test
    void andereHausbankSiehtDenAntragNicht() throws Exception {
        String id = legeAntragAn("berater-nord");

        mockMvc.perform(get("/api/antraege/" + id).header("Authorization", bearer("berater-nord")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/antraege/" + id).header("Authorization", bearer("berater-sued")))
                .andExpect(status().isNotFound());
    }

    @Test
    void foerderbankUndRevisorLesenAllesAberRevisorSchreibtNicht() throws Exception {
        String id = legeAntragAn("berater-nord");

        for (String benutzer : new String[] {"sachbearbeiter", "freigeber", "revisor"}) {
            mockMvc.perform(get("/api/antraege/" + id).header("Authorization", bearer(benutzer)))
                    .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/antraege")
                        .header("Authorization", bearer("revisor"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(ANTRAG))
                .andExpect(status().isForbidden());
    }

    @Test
    void sachbearbeiterDarfPruefenAberNichtBewilligen() throws Exception {
        String id = legeAntragAn("berater-nord");

        mockMvc.perform(post("/api/antraege/" + id + "/statuswechsel")
                        .header("Authorization", bearer("sachbearbeiter"))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\":\"IN_PRUEFUNG\",\"kommentar\":\"Unterlagen vollständig\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/antraege/" + id + "/statuswechsel")
                        .header("Authorization", bearer("sachbearbeiter"))
                        .header("If-Match", "\"1\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\":\"BEWILLIGT\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void vierAugenPrinzipGiltMitEchtenTokens() throws Exception {
        String id = legeAntragAn("berater-nord");
        statuswechsel(id, "sachbearbeiter-freigeber", "0", "IN_PRUEFUNG").andExpect(status().isOk());
        statuswechsel(id, "sachbearbeiter-freigeber", "1", "WARTET_AUF_FREIGABE").andExpect(status().isOk());

        // Derselbe Benutzer hat beide Rollen, hat aber geprüft: darf nicht freigeben.
        statuswechsel(id, "sachbearbeiter-freigeber", "2", "BEWILLIGT").andExpect(status().isForbidden());
        statuswechsel(id, "freigeber", "2", "BEWILLIGT").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions statuswechsel(
            String id, String benutzer, String version, String neuerStatus) throws Exception {
        return mockMvc.perform(post("/api/antraege/" + id + "/statuswechsel")
                .header("Authorization", bearer(benutzer))
                .header("If-Match", "\"" + version + "\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"neuerStatus\":\"" + neuerStatus + "\"}"));
    }

    @Test
    void tokenMitFalscherSignaturWirdAbgelehnt() throws Exception {
        String echt = token("berater-nord");
        String[] teile = echt.split("\\.");
        // Ein Zeichen mitten in der Signatur ändern: Inhalt bleibt, Signatur passt nicht mehr.
        // (Nicht das letzte Zeichen: Es trägt nur 4 echte Bits, eine Änderung kann die Bytes unverändert lassen.)
        char zeichen = teile[2].charAt(100);
        String signatur = teile[2].substring(0, 100) + (zeichen == 'A' ? 'B' : 'A') + teile[2].substring(101);

        mockMvc.perform(get("/api/antraege")
                        .header("Authorization", "Bearer " + teile[0] + "." + teile[1] + "." + signatur))
                .andExpect(status().isUnauthorized());
    }
}
