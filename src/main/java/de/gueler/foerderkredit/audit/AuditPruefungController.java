package de.gueler.foerderkredit.audit;

import de.gueler.foerderkredit.sicherheit.Benutzer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Kettenprüfung des Audit-Logs, nur für die Rolle REVISOR. */
@RestController
@RequestMapping("/api/antraege")
@Tag(name = "Historie")
public class AuditPruefungController {

    private final AuditKettenPruefer pruefer;

    public AuditPruefungController(AuditKettenPruefer pruefer) {
        this.pruefer = pruefer;
    }

    @GetMapping("/{id}/audit/pruefung")
    @Operation(summary = "Prüft die HMAC-Kette des Audit-Logs (nur REVISOR). "
            + "Antwort 200 auch bei kaputter Kette: 'gueltig' sagt das Ergebnis.")
    @ApiResponse(responseCode = "200", description = "Ergebnis der Kettenprüfung")
    @ApiResponse(responseCode = "403", description = "Nur REVISOR",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "404", description = "Antrag nicht gefunden",
            content = @Content(mediaType = "application/problem+json",
                    schema = @Schema(implementation = ProblemDetail.class)))
    public KettenPruefungResponse pruefe(@PathVariable UUID id, @AuthenticationPrincipal Benutzer benutzer) {
        return pruefer.pruefe(id, benutzer);
    }
}
