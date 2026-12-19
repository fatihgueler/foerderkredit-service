package de.gueler.foerderkredit.programm;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/foerderprogramme")
@Tag(name = "Förderprogramme")
public class FoerderprogrammController {

    private final FoerderprogrammService service;

    public FoerderprogrammController(FoerderprogrammService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "Alle (fiktiven) Förderprogramme mit Zinssatz, Höchstbetrag und Laufzeiten")
    public List<FoerderprogrammResponse> alle() {
        return service.alle();
    }
}
