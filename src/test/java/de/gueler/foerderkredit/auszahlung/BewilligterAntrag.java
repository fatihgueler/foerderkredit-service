package de.gueler.foerderkredit.auszahlung;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import de.gueler.foerderkredit.sicherheit.BenutzerAuthentication;
import de.gueler.foerderkredit.sicherheit.TestBenutzer;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** Testhilfe: legt einen Antrag an und führt ihn über Prüfung und Freigabe (zwei Personen) bis BEWILLIGT. */
final class BewilligterAntrag {

    static final String BEISPIEL_IBAN = "DE89 3704 0044 0532 0130 00";

    private BewilligterAntrag() {
    }

    static String antragJson(String iban) {
        return """
                {"antragstellerName": "Muster Tischlerei GmbH", "rechtsform": "GMBH", "branche": "HANDWERK",
                 "bundesland": "NIEDERSACHSEN", "mitarbeiterAnzahl": 25, "jahresumsatz": 3500000.00,
                 "kreditbetrag": 100000.00, "laufzeitJahre": 10, "tilgungsfreieJahre": 1,
                 "foerderprogramm": "ENERGIE_SANIERUNG", "verwendungszweck": "Kauf einer CNC-Fräsmaschine"%s}
                """.formatted(iban == null ? "" : ", \"iban\": \"" + iban + "\"");
    }

    /** @return die ID des bewilligten Antrags (Version 3) */
    static String legeAn(MockMvc mockMvc, String iban) throws Exception {
        String id = legeUnbewilligtAn(mockMvc, iban);
        // Die Startversion ist 0 ohne und 1 mit IBAN; jeder Statuswechsel zählt um 1 hoch.
        int v = Integer.parseInt(version(mockMvc, id));
        wechsle(mockMvc, id, String.valueOf(v), "IN_PRUEFUNG", TestBenutzer.sachbearbeiter());
        wechsle(mockMvc, id, String.valueOf(v + 1), "WARTET_AUF_FREIGABE", TestBenutzer.sachbearbeiter());
        wechsle(mockMvc, id, String.valueOf(v + 2), "BEWILLIGT", TestBenutzer.freigeber());
        return id;
    }

    static String version(MockMvc mockMvc, String id) throws Exception {
        String antwort = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/antraege/{id}", id).with(authentication(TestBenutzer.revisor())))
                .andReturn().getResponse().getContentAsString();
        return String.valueOf((Integer) JsonPath.read(antwort, "$.version"));
    }

    static String legeUnbewilligtAn(MockMvc mockMvc, String iban) throws Exception {
        String antwort = mockMvc.perform(post("/api/antraege")
                        .with(authentication(TestBenutzer.berater("hausbank-nord")))
                        .contentType(MediaType.APPLICATION_JSON).content(antragJson(iban)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(antwort, "$.id");
    }

    static void wechsle(MockMvc mockMvc, String id, String version, String ziel, BenutzerAuthentication wer)
            throws Exception {
        mockMvc.perform(post("/api/antraege/{id}/statuswechsel", id)
                        .with(authentication(wer))
                        .header("If-Match", "\"" + version + "\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"neuerStatus\": \"" + ziel + "\"}"))
                .andExpect(status().isOk());
    }
}
