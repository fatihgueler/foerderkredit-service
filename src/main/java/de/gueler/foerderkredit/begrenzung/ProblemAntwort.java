package de.gueler.foerderkredit.begrenzung;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import tools.jackson.databind.json.JsonMapper;

/** Schreibt eine Fehlerantwort (application/problem+json) direkt aus einem Servlet-Filter. */
final class ProblemAntwort {

    private ProblemAntwort() {
    }

    static void schreibe(JsonMapper jsonMapper, HttpServletRequest request, HttpServletResponse response,
                         HttpStatus status, String titel, String detail) throws IOException {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(titel);
        problem.setInstance(URI.create(request.getRequestURI()));
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(jsonMapper.writeValueAsString(problem));
    }
}
