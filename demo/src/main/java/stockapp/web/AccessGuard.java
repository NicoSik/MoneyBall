package stockapp.web;

import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Decides who reaches the app, before any route, page or static file.
 *
 * <p>Two kinds of request get in:
 * <ul>
 *   <li><b>From this machine</b>: addressed to localhost, and not proxied. No
 *       login; whoever sits here already has the database.</li>
 *   <li><b>From the owner over Tailscale</b>: Tailscale Serve proxies the
 *       request to localhost and states who sent it. The address and the login
 *       must both be the configured ones.</li>
 * </ul>
 *
 * <p>The identity headers are only worth trusting because the server listens on
 * 127.0.0.1: Serve strips them from what it receives and writes its own, so
 * nobody on the network can forge them. A program on this machine can, but that
 * program could call localhost directly anyway.
 */
public final class AccessGuard {

    private static final String LOGIN_HEADER = "Tailscale-User-Login";
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");
    private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    private final String tailscaleHost;
    private final String tailscaleLogin;

    /** Blank settings turn access over Tailscale off. */
    public AccessGuard(String tailscaleHost, String tailscaleLogin) {
        this.tailscaleHost = hostName(tailscaleHost);
        this.tailscaleLogin = normalise(tailscaleLogin);
    }

    /** Whether access over Tailscale is on: both settings are needed. */
    public static boolean remoteAccess(String tailscaleHost, String tailscaleLogin) {
        return !normalise(tailscaleHost).isEmpty() && !normalise(tailscaleLogin).isEmpty();
    }

    public void register(RoutesConfig routes) {
        routes.before(this::check);
    }

    private void check(Context ctx) {
        String host = ctx.header("Host");
        // A proxied request may still say "Host: localhost", so the proxy's
        // headers decide which rule applies, not the address.
        boolean allowed = proxied(ctx) ? fromOwner(ctx, host) : LOCAL_HOSTS.contains(hostName(host));
        if (!allowed) {
            throw new Forbidden("This address or user has no access to Moneyball.");
        }
        if (!READ_METHODS.contains(ctx.req().getMethod()) && fromAnotherSite(ctx.header("Origin"), host)) {
            throw new Forbidden("Another website tried to change something in Moneyball.");
        }
    }

    private static boolean proxied(Context ctx) {
        return ctx.headerMap().keySet().stream()
                .map(AccessGuard::normalise)
                .anyMatch(name -> name.startsWith("x-forwarded-") || name.startsWith("tailscale-")
                        || name.equals("forwarded"));
    }

    private boolean fromOwner(Context ctx, String host) {
        List<String> logins = Collections.list(ctx.req().getHeaders(LOGIN_HEADER));
        return remoteAccess(tailscaleHost, tailscaleLogin)
                && tailscaleHost.equals(hostName(host))
                && logins.size() == 1
                && tailscaleLogin.equals(normalise(logins.get(0)));
    }

    /**
     * A browser names the page behind every write. No Origin means no browser
     * page: curl, or a script on this machine.
     */
    private static boolean fromAnotherSite(String origin, String host) {
        if (origin == null) {
            return false;
        }
        try {
            String authority = URI.create(origin.trim()).getRawAuthority();
            return authority == null || !normalise(authority).equals(normalise(host));
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /** The name in a Host header: lower case, without a port or a trailing dot. */
    private static String hostName(String host) {
        String name = normalise(host).replaceFirst(":\\d+$", "");
        return name.endsWith(".") ? name.substring(0, name.length() - 1) : name;
    }

    private static String normalise(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
