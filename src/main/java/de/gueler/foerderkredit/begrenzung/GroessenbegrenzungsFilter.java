package de.gueler.foerderkredit.begrenzung;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Lehnt zu große Request-Bodies mit 413 ab, BEVOR die Anwendung sie liest (und bevor die Anmeldung geprüft
 * wird; ein Angreifer soll keinen großen Body durch unsere Parser schicken können).
 *
 * <ul>
 *   <li>Nennt der Client die Länge ({@code Content-Length}), genügt ein Vergleich.</li>
 *   <li>Fehlt sie (chunked), liest der Filter höchstens {@code maxBodyBytes + 1} Byte in den Speicher.
 *       Ist es mehr, gibt es 413; sonst bekommt die Anwendung den gepufferten Body. Das ist bei den kleinen
 *       JSON-Bodies dieser API unproblematisch.</li>
 * </ul>
 * Die Größe der Header begrenzt der Server selbst ({@code server.max-http-request-header-size}).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@EnableConfigurationProperties(BegrenzungsEinstellungen.class)
public class GroessenbegrenzungsFilter extends OncePerRequestFilter {

    private final BegrenzungsEinstellungen einstellungen;
    private final JsonMapper jsonMapper;

    public GroessenbegrenzungsFilter(BegrenzungsEinstellungen einstellungen, JsonMapper jsonMapper) {
        this.einstellungen = einstellungen;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        int max = einstellungen.maxBodyBytes();
        long laenge = request.getContentLengthLong();
        if (laenge > max) {
            zuGross(request, response, max);
            return;
        }
        if (laenge >= 0 || !hatBody(request)) {
            chain.doFilter(request, response);
            return;
        }
        // Länge unbekannt (chunked): höchstens max + 1 Byte lesen.
        byte[] gelesen = request.getInputStream().readNBytes(max + 1);
        if (gelesen.length > max) {
            zuGross(request, response, max);
            return;
        }
        chain.doFilter(new GepufferteAnfrage(request, gelesen), response);
    }

    private static boolean hatBody(HttpServletRequest request) {
        return request.getHeader("Transfer-Encoding") != null;
    }

    private void zuGross(HttpServletRequest request, HttpServletResponse response, int max) throws IOException {
        response.setHeader("Connection", "close");
        ProblemAntwort.schreibe(jsonMapper, request, response, HttpStatus.CONTENT_TOO_LARGE, "Anfrage zu groß",
                "Der Request-Body darf höchstens " + max + " Byte groß sein.");
    }

    /** Liefert den bereits gelesenen Body noch einmal an die Anwendung. */
    private static final class GepufferteAnfrage extends HttpServletRequestWrapper {

        private final byte[] body;

        GepufferteAnfrage(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("Nur synchrones Lesen");
                }

                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }
            };
        }

        @Override
        public BufferedReader getReader() throws IOException {
            InputStream stream = getInputStream();
            String encoding = getCharacterEncoding() == null ? "UTF-8" : getCharacterEncoding();
            return new BufferedReader(new InputStreamReader(stream, encoding));
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }
    }
}
