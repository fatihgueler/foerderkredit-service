package de.gueler.foerderkredit.programm;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FoerderprogrammService {

    private final FoerderprogrammRepository repository;

    public FoerderprogrammService(FoerderprogrammRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<FoerderprogrammResponse> alle() {
        return repository.findAllByOrderByCodeAsc().stream().map(FoerderprogrammResponse::von).toList();
    }

    /** @throws UnbekanntesFoerderprogrammException (400), wenn es den Code nicht gibt */
    @Transactional(readOnly = true)
    public Foerderprogramm finde(String code) {
        return repository.findById(code).orElseThrow(() -> new UnbekanntesFoerderprogrammException(code));
    }
}
