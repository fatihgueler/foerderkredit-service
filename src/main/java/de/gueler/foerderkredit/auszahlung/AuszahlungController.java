package de.gueler.foerderkredit.auszahlung;

import de.gueler.foerderkredit.sicherheit.Benutzer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/antraege/{id}/auszahlung")
@Tag(name = "Auszahlung")
public class AuszahlungController {

    private final AuszahlungService auszahlungService;

    public AuszahlungController(AuszahlungService auszahlungService) {
        this.auszahlungService = auszahlungService;
    }

    @PostMapping
    @Operation(summary = "Auszahlung eines bewilligten Antrags anfordern (nur Freigeber, Idempotency-Key Pflicht)")
    @ApiResponse(responseCode = "202", description = "Auszahlung vorgemerkt; der Worker führt sie asynchron aus")
    @ApiResponse(responseCode = "409", description = "Antrag nicht bewilligt oder Auszahlung schon angefordert")
    @ApiResponse(responseCode = "422", description = "Keine IBAN hinterlegt, oder Idempotency-Key mit anderer Anfrage benutzt")
    @ApiResponse(responseCode = "428", description = "Idempotency-Key fehlt")
    public ResponseEntity<AuszahlungResponse> anfordern(
            @PathVariable UUID id,
            @AuthenticationPrincipal Benutzer benutzer,
            @Parameter(description = "Pflicht. Eindeutige ID (z. B. UUID); bei Wiederholung derselbe Wert.")
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        AuszahlungService.AnforderungsErgebnis ergebnis = auszahlungService.fordereAn(id, benutzer, idempotencyKey);
        ResponseEntity.BodyBuilder antwort = ResponseEntity.status(HttpStatus.ACCEPTED);
        if (ergebnis.wiederholung()) {
            antwort.header("Idempotency-Replayed", "true");
        }
        return antwort.body(ergebnis.auszahlung());
    }

    @GetMapping
    @Operation(summary = "Stand der Auszahlung eines Antrags")
    @ApiResponse(responseCode = "404", description = "Antrag oder Auszahlung nicht gefunden")
    public AuszahlungResponse lesen(@PathVariable UUID id, @AuthenticationPrincipal Benutzer benutzer) {
        return auszahlungService.fuerAntrag(id, benutzer);
    }
}
