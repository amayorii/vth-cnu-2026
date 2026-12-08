package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.rest;

import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Inject;
import org.jdbi.v3.core.Jdbi;

@Controller("/api/v1/health")
public class HealthController {

    private final Jdbi jdbi;

    @Inject
    public HealthController(Jdbi jdbi) {
        this.jdbi = jdbi;
    }

    @Serdeable
    public record HealthResponse(String status, String database) {}

    @Get
    public HttpResponse<HealthResponse> health() {
        try {
            Integer ok = jdbi.withHandle(h -> h.createQuery("SELECT 1").mapTo(Integer.class).one());
            if (ok != null && ok == 1) {
                return HttpResponse.ok(new HealthResponse("UP", "UP"));
            }
        } catch (Exception ignored) {
            // Do not leak internal database error details in health response
        }
        return HttpResponse.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new HealthResponse("DOWN", "DOWN"));
    }
}
