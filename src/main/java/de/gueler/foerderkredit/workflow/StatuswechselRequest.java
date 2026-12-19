package de.gueler.foerderkredit.workflow;

import de.gueler.foerderkredit.antrag.AntragStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request-Body für POST /api/antraege/{id}/statuswechsel.
 *
 * <p>Der Bearbeiter steht bewusst NICHT hier: Er kommt aus dem Token der Anmeldung. Ein mitgeschicktes
 * Feld "bearbeiter" wird ignoriert und kann niemanden vortäuschen.
 */
public record StatuswechselRequest(

        @NotNull(message = "Bitte den neuen Status angeben.")
        AntragStatus neuerStatus,

        @Size(max = 500, message = "Der Kommentar darf höchstens 500 Zeichen lang sein.")
        String kommentar
) {
}
