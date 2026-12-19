package de.gueler.foerderkredit.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class KorrelationsIdFilterTest {

    private final KorrelationsIdFilter filter = new KorrelationsIdFilter();

    private String ausfuehren(String eingehendeId, MockHttpServletResponse antwort) throws Exception {
        MockHttpServletRequest anfrage = new MockHttpServletRequest("GET", "/api/antraege");
        if (eingehendeId != null) {
            anfrage.addHeader(KorrelationsIdFilter.HEADER, eingehendeId);
        }
        AtomicReference<String> imMdc = new AtomicReference<>();
        filter.doFilter(anfrage, antwort, (req, res) -> imMdc.set(MDC.get(KorrelationsIdFilter.MDC_SCHLUESSEL)));
        return imMdc.get();
    }

    @Test
    void erzeugtEineIdWennKeineMitgeschicktWird() throws Exception {
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        String imMdc = ausfuehren(null, antwort);
        assertThat(imMdc).isNotBlank();
        assertThat(antwort.getHeader(KorrelationsIdFilter.HEADER)).isEqualTo(imMdc);
    }

    @Test
    void uebernimmtEineHarmloseIdDesClients() throws Exception {
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        assertThat(ausfuehren("abc-12345-xyz", antwort)).isEqualTo("abc-12345-xyz");
        assertThat(antwort.getHeader(KorrelationsIdFilter.HEADER)).isEqualTo("abc-12345-xyz");
    }

    @Test
    void ersetztEineVerdaechtigeIdDurchEineNeue() throws Exception {
        MockHttpServletResponse antwort = new MockHttpServletResponse();
        String imMdc = ausfuehren("falsch\r\nFAKE LOGZEILE", antwort);
        assertThat(imMdc).doesNotContain("FAKE").doesNotContain("\n");
        assertThat(antwort.getHeader(KorrelationsIdFilter.HEADER)).isEqualTo(imMdc);
    }

    @Test
    void raeumtDenMdcNachDerAnfrageAuf() throws Exception {
        ausfuehren(null, new MockHttpServletResponse());
        assertThat(MDC.get(KorrelationsIdFilter.MDC_SCHLUESSEL)).isNull();
    }
}
