package stockapp.web;

import io.javalin.config.RoutesConfig;

import java.util.Map;

/**
 * The endpoints that belong to no feature: a health check, and the JSON 404
 * every unknown {@code /api/...} path gets.
 *
 * <p>Register it after every other API, because the catch-all must only see
 * paths no real route matched.
 */
public final class Api {

    public void register(RoutesConfig routes) {
        routes.get("/api/health", ctx -> ctx.json(Map.of("status", "ok", "time", System.currentTimeMillis())));

        // Without it the SPA fallback would answer an unknown /api/... GET with
        // index.html, and the client would try to parse HTML as JSON.
        routes.get("/api/*", ctx -> {
            throw new NotFound("No such endpoint: " + ctx.path());
        });
    }
}
