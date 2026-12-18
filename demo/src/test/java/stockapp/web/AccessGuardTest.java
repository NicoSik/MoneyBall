package stockapp.web;

import io.javalin.Javalin;
import io.javalin.http.staticfiles.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Who reaches the app. Driven through a running server over a raw socket,
 * because the page and its static files must be guarded as well as the API,
 * and Java's HTTP clients will not send a chosen Host header.
 */
class AccessGuardTest {

    private static final String HOST = "mac.example.ts.net";
    private static final String LOGIN = "owner@example.com";

    /** What Tailscale Serve adds to a request from the owner's phone. */
    private static final String[] FROM_OWNER = {
            "X-Forwarded-For: 100.64.0.2", "X-Forwarded-Host: " + HOST,
            "X-Forwarded-Proto: https", "Tailscale-User-Login: " + LOGIN};

    private Javalin app;

    @AfterEach
    void stop() {
        if (app != null) {
            app.stop();
        }
    }

    // ------------------------------------------------------------ on the Mac

    @Test
    void theMacItselfNeedsNoLogin() throws IOException {
        start("", "");
        assertEquals(200, get("/api/ping", "localhost:9090"));
        assertEquals(200, get("/api/ping", "127.0.0.1:9090"));
        assertEquals(200, get("/api/ping", "[::1]:9090"));
        assertEquals(200, get("/api/ping", "LOCALHOST"));
    }

    @Test
    void anotherNameForThisMachineIsRefused() throws IOException {
        start(HOST, LOGIN);
        // DNS rebinding: a website whose name was pointed at 127.0.0.1.
        assertEquals(403, get("/api/ping", "evil.example.com"));
        assertEquals(403, get("/api/ping", "localhost.evil.example.com"));
        assertEquals(403, get("/api/ping", "evil.example.com:9090"));
    }

    // --------------------------------------------------------- over Tailscale

    @Test
    void theOwnersPhoneIsLetIn() throws IOException {
        start(HOST, LOGIN);
        assertEquals(200, get("/api/ping", HOST, FROM_OWNER));
        assertEquals(200, get("/", HOST, FROM_OWNER));
    }

    @Test
    void theAddressAndLoginIgnoreCase() throws IOException {
        start(" MAC.Example.ts.net. ", " Owner@Example.com ");
        assertEquals(200, get("/api/ping", HOST, FROM_OWNER));
    }

    @Test
    void anotherTailscaleUserIsRefused() throws IOException {
        start(HOST, LOGIN);
        assertEquals(403, get("/api/ping", HOST,
                "X-Forwarded-For: 100.64.0.9", "Tailscale-User-Login: guest@example.com"));
    }

    @Test
    void aPublicRequestWithoutALoginIsRefused() throws IOException {
        start(HOST, LOGIN);
        // Tailscale Funnel: proxied, but with no identity.
        assertEquals(403, get("/api/ping", HOST, "X-Forwarded-For: 203.0.113.5"));
        assertEquals(403, get("/api/ping", HOST));
    }

    @Test
    void aProxiedRequestCannotPassAsLocal() throws IOException {
        start(HOST, LOGIN);
        assertEquals(403, get("/api/ping", "localhost:9090", "X-Forwarded-For: 100.64.0.9"));
        assertEquals(403, get("/api/ping", "localhost:9090", "X-Forwarded-Host: localhost"));
        assertEquals(403, get("/api/ping", "localhost:9090", "X-Forwarded-Proto: https"));
        assertEquals(403, get("/api/ping", "localhost:9090", "Tailscale-User-Login: guest@example.com"));
        assertEquals(403, get("/api/ping", "localhost:9090", "Tailscale-User-Name: Guest"));
    }

    @Test
    void phoneAccessIsOffUntilBothSettingsAreThere() throws IOException {
        start("", "");
        assertEquals(403, get("/api/ping", HOST, FROM_OWNER));
        app.stop();
        start(HOST, "");
        assertEquals(403, get("/api/ping", HOST, FROM_OWNER));
        assertEquals(403, get("/api/ping", HOST, "X-Forwarded-For: 100.64.0.9", "Tailscale-User-Login: "));
        app.stop();
        start("", LOGIN);
        assertEquals(403, get("/api/ping", HOST, FROM_OWNER));
    }

    @Test
    void twoLoginHeadersAreRefused() throws IOException {
        start(HOST, LOGIN);
        assertEquals(403, get("/api/ping", HOST, "X-Forwarded-For: 100.64.0.9",
                "Tailscale-User-Login: " + LOGIN, "Tailscale-User-Login: guest@example.com"));
    }

    // ------------------------------------------------- everything is guarded

    @Test
    void thePageAndItsFilesAreGuardedToo() throws IOException {
        start(HOST, LOGIN);
        for (String path : new String[]{"/", "/holdings", "/js/app.js", "/css/app.css", "/api/unknown"}) {
            assertEquals(403, get(path, "evil.example.com"), path);
        }
        assertEquals(200, get("/js/app.js", "localhost:9090"));
        assertEquals(200, get("/holdings", "localhost:9090"));
    }

    @Test
    void aRefusalSaysNothingAboutTheSettings() throws IOException {
        start(HOST, LOGIN);
        String response = send("GET", "/api/ping", "evil.example.com");
        assertTrue(response.contains("{\"error\":"), response);
        assertFalse(response.contains(LOGIN) || response.contains(HOST), response);
    }

    // ------------------------------------------------ other sites' requests

    @Test
    void anotherWebsiteCannotWriteThroughTheBrowser() throws IOException {
        start(HOST, LOGIN);
        assertEquals(403, post("localhost:9090", "Origin: https://evil.example.com"));
        assertEquals(403, post("localhost:9090", "Origin: null"));
        // Another program on this Mac with its own port is another site.
        assertEquals(403, post("localhost:9090", "Origin: http://localhost:3000"));
        assertEquals(403, post(HOST, with(FROM_OWNER, "Origin: https://evil.example.com")));
    }

    @Test
    void theAppsOwnWritesGoThrough() throws IOException {
        start(HOST, LOGIN);
        assertEquals(200, post("localhost:9090", "Origin: http://localhost:9090"));
        assertEquals(200, post("localhost:9090")); // curl, or a script on this Mac
        assertEquals(200, post(HOST, with(FROM_OWNER, "Origin: https://" + HOST)));
    }

    @Test
    void theBankMaySendTheBrowserBack() throws IOException {
        start(HOST, LOGIN);
        // A link from another site is a GET, as the BankID callback is.
        assertEquals(200, get("/api/ping", "localhost:9090", "Sec-Fetch-Site: cross-site"));
    }

    // --------------------------------------------------------------- helpers

    private void start(String host, String login) {
        app = Javalin.create(config -> {
            config.startup.showJavalinBanner = false;
            config.staticFiles.add("/public", Location.CLASSPATH);
            config.spaRoot.addFile("/", "/public/index.html", Location.CLASSPATH);
            new AccessGuard(host, login).register(config.routes);
            ErrorHandlers.register(config.routes);
            config.jsonMapper(new GsonMapper());
            config.routes.get("/api/ping", ctx -> ctx.result("ok"));
            config.routes.post("/api/ping", ctx -> ctx.result("ok"));
        });
        app.start("127.0.0.1", 0);
    }

    private static String[] with(String[] headers, String extra) {
        String[] all = java.util.Arrays.copyOf(headers, headers.length + 1);
        all[headers.length] = extra;
        return all;
    }

    private int get(String path, String host, String... headers) throws IOException {
        return status(send("GET", path, host, headers));
    }

    private int post(String host, String... headers) throws IOException {
        return status(send("POST", "/api/ping", host, headers));
    }

    private static int status(String response) {
        return Integer.parseInt(response.split(" ", 3)[1]);
    }

    private String send(String method, String path, String host, String... headers) throws IOException {
        StringBuilder request = new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: " + host
                + "\r\nConnection: close\r\nContent-Length: 0\r\nAccept: text/html\r\n");
        for (String header : headers) {
            request.append(header).append("\r\n");
        }
        try (Socket socket = new Socket("127.0.0.1", app.port())) {
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(request.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
