package de.gueler.foerderkredit.begrenzung;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Größenlimits mit echtem HTTP gegen den eingebetteten Server (Tomcat): Chunked-Body und Header-Größe. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "foerderkredit.begrenzung.max-body-bytes=1000")
@Testcontainers(disabledWithoutDocker = true)
class GroessenlimitsServerIT {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datenbankEinstellungen(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Value("${local.server.port}")
    private int port;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpRequest.Builder anfrage() {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/antraege"))
                .header("Content-Type", "application/json");
    }

    @Test
    void grosserBodyMitContentLengthWirdMit413AbgelehntAuchOhneToken() throws Exception {
        HttpResponse<String> r = client.send(anfrage()
                .POST(HttpRequest.BodyPublishers.ofString("x".repeat(5000))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(413);
    }

    @Test
    void grosserChunkedBodyOhneContentLengthWirdMit413AbgelehntAuchOhneToken() throws Exception {
        // ofInputStream kennt die Länge nicht: Der Client sendet "Transfer-Encoding: chunked".
        HttpResponse<String> r = client.send(anfrage().POST(HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream(new byte[5000]))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(413);
    }

    @Test
    void kleinerChunkedBodyKommtBisZurAnmeldungDurch() throws Exception {
        HttpResponse<String> r = client.send(anfrage().POST(HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream("{}".getBytes()))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as("ohne Token: 401, nicht 413").isEqualTo(401);
    }

    @Test
    void zuGrosseHeaderWerdenVomServerAbgelehnt() throws Exception {
        HttpResponse<String> r = client.send(anfrage().header("X-Gross", "a".repeat(20_000))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isIn(400, 431);
    }
}
