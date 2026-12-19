package de.gueler.foerderkredit.sicherheit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.gueler.foerderkredit.programm.FoerderprogrammController;
import de.gueler.foerderkredit.programm.FoerderprogrammService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** CORS: nur die konfigurierte Herkunft darf, Preflight läuft ohne Anmeldung, kein Platzhalter. */
@WebMvcTest(FoerderprogrammController.class)
@Import(SicherheitsTestKonfiguration.class)
class CorsTest {

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private FoerderprogrammService service;

    @Test
    void preflightVonDerErlaubtenHerkunftWirdOhneAnmeldungBeantwortet() throws Exception {
        mockMvc.perform(options("/api/foerderprogramme")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET")
                        .header("Access-Control-Request-Headers", "authorization,if-match,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Headers",
                        org.hamcrest.Matchers.equalToIgnoringCase("authorization, if-match, idempotency-key")));
    }

    @Test
    void preflightVonEinerFremdenHerkunftWirdAbgelehnt() throws Exception {
        mockMvc.perform(options("/api/foerderprogramme")
                        .header("Origin", "http://boese-seite.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void antwortAnFremdeHerkunftEnthaeltKeineCorsFreigabe() throws Exception {
        mockMvc.perform(get("/api/foerderprogramme").header("Origin", "http://boese-seite.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void platzhalterInDenOriginsIstVerboten() {
        assertThatThrownBy(() -> new SicherheitsEinstellungen("i", "j", "a", false, List.of("*")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SicherheitsEinstellungen("i", "j", "a", false, List.of("https://*.example.com")))
                .isInstanceOf(IllegalStateException.class);
    }
}
