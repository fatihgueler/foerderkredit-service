package de.gueler.foerderkredit.begrenzung;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class GroessenbegrenzungsFilterTest {

    private final GroessenbegrenzungsFilter filter = new GroessenbegrenzungsFilter(
            new BegrenzungsEinstellungen(true, Duration.ofMinutes(1), 300, 60, 60, 100), JsonMapper.builder().build());

    private static MockHttpServletRequest chunked(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/antraege");
        request.addHeader("Transfer-Encoding", "chunked");
        request.setContent(body);
        return request;
    }

    @Test
    void lehntBodyMitZuGrosserContentLengthMit413Ab() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/antraege");
        request.setContent(new byte[101]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> weitergereicht = new AtomicReference<>(false);

        filter.doFilter(request, response, (req, res) -> weitergereicht.set(true));

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(weitergereicht.get()).isFalse();
    }

    @Test
    void lehntZuGrossenChunkedBodyOhneBekannteLaengeMit413Ab() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> weitergereicht = new AtomicReference<>(false);

        filter.doFilter(chunked(new byte[5000]), response, (req, res) -> weitergereicht.set(true));

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(weitergereicht.get()).isFalse();
    }

    @Test
    void reichtKleinenChunkedBodyUnveraendertWeiter() throws Exception {
        byte[] body = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> gelesen = new AtomicReference<>();

        filter.doFilter(chunked(body), response,
                (req, res) -> gelesen.set(new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(gelesen.get()).isEqualTo("{\"a\":1}");
    }

    @Test
    void bodyGenauAmLimitIstErlaubt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/antraege");
        request.setContent(new byte[100]);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> weitergereicht = new AtomicReference<>(false);

        filter.doFilter(request, response, (req, res) -> weitergereicht.set(true));

        assertThat(weitergereicht.get()).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void getOhneBodyGehtDurch() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> weitergereicht = new AtomicReference<>(false);

        filter.doFilter(new MockHttpServletRequest("GET", "/api/antraege"), response, (req, res) -> weitergereicht.set(true));

        assertThat(weitergereicht.get()).isTrue();
    }
}
