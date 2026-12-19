package de.gueler.foerderkredit.programm;

import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** Nur lesen: Förderprogramme werden per Migration gepflegt, nicht über die API. */
public interface FoerderprogrammRepository extends Repository<Foerderprogramm, String> {

    Optional<Foerderprogramm> findById(String code);

    List<Foerderprogramm> findAllByOrderByCodeAsc();
}
