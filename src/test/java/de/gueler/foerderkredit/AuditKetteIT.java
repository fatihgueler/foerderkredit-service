package de.gueler.foerderkredit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/**
 * Prüft die zwei Schutzschichten des Audit-Logs gegen eine echte PostgreSQL:
 * <ol>
 *   <li>Der Datenbankbenutzer der ANWENDUNG ({@code foerderkredit_app}) darf im Audit-Log nur
 *       lesen und anhängen. Flyway läuft mit dem Besitzer der Tabellen.</li>
 *   <li>Wer die Datenbank trotzdem direkt verändert (hier: als Besitzer per SQL), wird von der
 *       HMAC-Kettenprüfung entdeckt.</li>
 * </ol>
 * Alle Zugangsdaten sind Demo-Zugangsdaten aus {@code docker/postgres-init/}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AuditKetteIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            // Legt den eingeschränkten App-Benutzer an, bevor Flyway die Rechte vergibt (V8).
            .withCopyFileToContainer(MountableFile.forHostPath("docker/postgres-init/01-app-benutzer.sql"),
                    "/docker-entrypoint-initdb.d/01-app-benutzer.sql");

    @DynamicPropertySource
    static void einstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        // Die Anwendung läuft mit dem eingeschränkten Benutzer ...
        registry.add("spring.datasource.username", () -> "foerderkredit_app");
        registry.add("spring.datasource.password", () -> "foerderkredit_app_demo");
        // ... Flyway mit dem Besitzer der Tabellen.
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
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
    private JdbcTemplate appJdbc;   // läuft als foerderkredit_app

    // ---------- Schicht 1: Rechte des App-Benutzers ----------

    @Test
    void appBenutzerLaeuftWirklichMitDemEingeschraenktenKonto() {
        assertThat(appJdbc.queryForObject("SELECT current_user", String.class)).isEqualTo("foerderkredit_app");
    }

    @Test
    void appBenutzerDarfAuditEintraegeWederAendernNochLoeschen() throws Exception {
        String id = legeAntragAnUndBewege();

        assertThatThrownBy(() -> appJdbc.update("UPDATE audit_eintrag SET bearbeiter = 'x' WHERE antrag_id = ?::uuid", id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> appJdbc.update("DELETE FROM audit_eintrag WHERE antrag_id = ?::uuid", id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> appJdbc.execute("TRUNCATE audit_eintrag"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
        assertThat(appJdbc.queryForObject("SELECT count(*) FROM audit_eintrag WHERE antrag_id = ?::uuid",
                Integer.class, id)).isEqualTo(2);
    }

    @Test
    void appBenutzerDarfAntraegeNichtLoeschenUndProgrammeNichtAendern() throws Exception {
        String id = legeAntragAnUndBewege();

        assertThatThrownBy(() -> appJdbc.update("DELETE FROM antrag WHERE id = ?::uuid", id))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> appJdbc.update("UPDATE foerderprogramm SET zinssatz_prozent = 0"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
        assertThatThrownBy(() -> appJdbc.update("DELETE FROM foerderprogramm"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
    }

    // ---------- Schicht 2: Kettenprüfung nach Eingriff in die Datenbank ----------

    @Test
    void unveraenderteKetteIstGueltig() throws Exception {
        String id = legeAntragAnUndBewege();

        pruefe(id).andExpectGueltig(true).andExpectEintraege(2);
    }

    @Test
    void sqlAenderungAnEinemAuditEintragWirdErkannt() throws Exception {
        String id = legeAntragAnUndBewege();

        // Angreifer mit direktem Datenbankzugriff (Besitzer-Konto) fälscht den Bearbeiter von Eintrag 2.
        adminSql("UPDATE audit_eintrag SET bearbeiter = 'unschuldiger.kollege' WHERE antrag_id = '" + id
                + "' AND lfd_nr = 2");

        pruefe(id).andExpectGueltig(false).andExpectAbweichung(2);
    }

    @Test
    void sqlAenderungAnKommentarZeitpunktUndStatusWirdErkannt() throws Exception {
        for (String set : new String[] {"kommentar = 'nachträglich'", "zeitpunkt = zeitpunkt + interval '1 second'",
                "nach_status = 'BEWILLIGT'"}) {
            String id = legeAntragAnUndBewege();
            adminSql("UPDATE audit_eintrag SET " + set + " WHERE antrag_id = '" + id + "' AND lfd_nr = 1");

            pruefe(id).andExpectGueltig(false).andExpectAbweichung(1);
        }
    }

    @Test
    void geloeschterEintragWirdErkannt() throws Exception {
        String id = legeAntragAnUndBewege();
        adminSql("DELETE FROM audit_eintrag WHERE antrag_id = '" + id + "' AND lfd_nr = 1");

        pruefe(id).andExpectGueltig(false);
    }

    @Test
    void abgeschnittenesEndeWirdAnhandDesStatusErkannt() throws Exception {
        String id = legeAntragAnUndBewege();
        adminSql("DELETE FROM audit_eintrag WHERE antrag_id = '" + id + "' AND lfd_nr = 2");

        pruefe(id).andExpectGueltig(false);
    }

    @Test
    void eingeschobenerEintragMitErfundenemHmacWirdErkannt() throws Exception {
        String id = legeAntragAnUndBewege();
        adminSql("INSERT INTO audit_eintrag (id, antrag_id, lfd_nr, von_status, nach_status, bearbeiter, zeitpunkt, hmac) "
                + "VALUES (gen_random_uuid(), '" + id + "', 3, 'IN_PRUEFUNG', 'WARTET_AUF_FREIGABE', 'angreifer', now(), '"
                + "0".repeat(64) + "')");

        pruefe(id).andExpectGueltig(false).andExpectAbweichung(3);
    }

    @Test
    void doppelteLaufendeNummerVerbietetDieDatenbank() throws Exception {
        String id = legeAntragAnUndBewege();

        assertThatThrownBy(() -> adminSql("INSERT INTO audit_eintrag (id, antrag_id, lfd_nr, nach_status, bearbeiter, "
                + "zeitpunkt, hmac) VALUES (gen_random_uuid(), '" + id + "', 2, 'EINGEREICHT', 'x', now(), 'abc')"))
                .isInstanceOf(SQLException.class).hasMessageContaining("uq_audit_antrag_lfd_nr");
    }

    @Test
    void eintragOhneHmacIstAusserAlsAltbestandNichtErlaubt() throws Exception {
        String id = legeAntragAnUndBewege();

        assertThatThrownBy(() -> adminSql("INSERT INTO audit_eintrag (id, antrag_id, lfd_nr, nach_status, bearbeiter, "
                + "zeitpunkt) VALUES (gen_random_uuid(), '" + id + "', 3, 'EINGEREICHT', 'x', now())"))
                .isInstanceOf(SQLException.class).hasMessageContaining("ck_audit_hmac_oder_vor_kette");
    }

    // ---------- Hilfsmethoden ----------

    private record Pruefung(org.springframework.test.web.servlet.ResultActions antwort) {
        Pruefung andExpectGueltig(boolean erwartet) throws Exception {
            antwort.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                    .jsonPath("$.gueltig").value(erwartet));
            return this;
        }

        Pruefung andExpectEintraege(int anzahl) throws Exception {
            antwort.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                    .jsonPath("$.eintraegeGesamt").value(anzahl));
            return this;
        }

        Pruefung andExpectAbweichung(int lfdNr) throws Exception {
            antwort.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                    .jsonPath("$.ersteAbweichung").value(lfdNr));
            return this;
        }
    }

    private Pruefung pruefe(String id) throws Exception {
        return new Pruefung(mockMvc.perform(get("/api/antraege/{id}/audit/pruefung", id)
                        .with(authentication(TestBenutzer.revisor())))
                .andExpect(status().isOk()));
    }

    /** Legt einen Antrag an und nimmt ihn in Prüfung: zwei Einträge (angelegt, in Prüfung). */
    private String legeAntragAnUndBewege() throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .with(authentication(TestBenutzer.berater("hausbank-nord")))
                        .contentType(MediaType.APPLICATION_JSON).content(ANTRAG))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(antwort, "$.id");
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(TestBenutzer.sachbearbeiter()))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"IN_PRUEFUNG\", \"kommentar\": \"los\"}"))
                .andExpect(status().isOk());
        return id;
    }

    /** SQL als Besitzer der Tabellen: Das ist der "Angreifer mit Datenbankzugriff". */
    private static void adminSql(String sql) throws SQLException {
        try (Connection verbindung = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()); Statement anweisung = verbindung.createStatement()) {
            anweisung.execute(sql);
        }
    }
}
