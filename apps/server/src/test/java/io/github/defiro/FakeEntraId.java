package io.github.defiro;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.defiro.identity.Members;
import io.github.defiro.identity.Person;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * Plays Microsoft Entra ID in tests: an OpenID Connect provider on a local port, so no test calls
 * Microsoft. It has a directory of {@link Account}s; whoever is chosen with {@link #signInAs} is
 * signed in at its authorization endpoint, with no sign-in screen. Its id tokens carry the claims
 * defiro reads from Entra ID: name, unit ({@code department}), job title, manager, app roles and
 * the object ids of the person's groups.
 */
public final class FakeEntraId {

    public static final String CLIENT_ID = "defiro-test";
    public static final String CLIENT_SECRET = "fake-entra-id-test-secret";
    public static final String REGISTRATION_ID = "entra";

    // The Entra ID groups a step can be handled by, as the Designer lists them
    // (apps/web/src/designer/groups.ts); the others there are units, or a rule.
    private static final List<String> GROUPS = List.of("Todos os trabalhadores", "Chefias", "RH · Formação");

    private static final FakeEntraId INSTANCE = new FakeEntraId();

    private final RSAKey key = TestTokens.newKey();
    private final HttpServer server;
    private final Map<String, Account> directory = new ConcurrentHashMap<>();
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();
    private volatile String signingIn;
    // Off in the tests; TryUc23 turns it on so that a person picks who signs in
    private volatile boolean signInScreen;

    /**
     * A person in the organization's directory. {@code appRole} is null for people with none;
     * {@code groups} are the names of the groups they belong to.
     */
    public record Account(
            String name, String unit, String jobTitle, String manager, String appRole, List<String> groups) {

        public Account {
            groups = List.copyOf(groups);
        }

        public Account(String name, String unit, String jobTitle, String manager, String appRole) {
            this(name, unit, jobTitle, manager, appRole, List.of());
        }

        /** The person's object id, which tokens carry as {@code oid} and {@code sub}. */
        public String id() {
            return idOf(name);
        }

        /** The person as defiro reads them from their token. */
        public Person person() {
            return new Person(
                    id(),
                    name,
                    jobTitle,
                    unit,
                    groups.stream().map(FakeEntraId::groupId).toList());
        }
    }

    private record Grant(Account account, String nonce) {}

    private FakeEntraId() {
        try {
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/.well-known/openid-configuration", this::discovery);
        server.createContext("/keys", this::keys);
        server.createContext("/authorize", this::authorize);
        server.createContext("/token", this::token);
        server.start();
    }

    /** The one provider every test shares; it starts on first use. */
    public static FakeEntraId instance() {
        return INSTANCE;
    }

    /** Points defiro at this provider, as the Entra ID environment variables do in production. */
    public static void register(DynamicPropertyRegistry registry) {
        String prefix = "spring.security.oauth2.client.";
        registry.add(prefix + "registration." + REGISTRATION_ID + ".client-id", () -> CLIENT_ID);
        registry.add(prefix + "registration." + REGISTRATION_ID + ".client-secret", () -> CLIENT_SECRET);
        registry.add(prefix + "registration." + REGISTRATION_ID + ".scope", () -> "openid,profile");
        registry.add(prefix + "provider." + REGISTRATION_ID + ".issuer-uri", INSTANCE::issuer);
        // Until UC05 keeps the group's id in the specification, defiro finds it from the name.
        for (int k = 0; k < GROUPS.size(); k++) {
            String name = GROUPS.get(k);
            registry.add("defiro.identity.groups[" + k + "].name", () -> name);
            registry.add("defiro.identity.groups[" + k + "].id", () -> groupId(name));
        }
    }

    public String issuer() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    public String authorizationEndpoint() {
        return issuer() + "/authorize";
    }

    /** Replaces the whole directory. */
    public void directory(List<Account> accounts) {
        directory.clear();
        accounts.forEach(this::save);
    }

    public void save(Account account) {
        directory.put(account.name(), account);
    }

    /** Everyone in the group with this name leaves the directory, so the group has nobody. */
    public void empty(String group) {
        directory.values().removeIf(account -> account.groups().contains(group));
    }

    /** Everyone in the directory, as defiro would know them (UC01's people, see {@link Members}). */
    public List<Person> people() {
        return directory.values().stream().map(Account::person).toList();
    }

    public Account account(String name) {
        Account account = directory.get(name);
        if (account == null) {
            throw new IllegalArgumentException("No account in the fake Entra ID for " + name);
        }
        return account;
    }

    /** The object id of the person with this name, whether or not the directory has them now. */
    public static String idOf(String name) {
        return UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString();
    }

    /** The object id Entra ID gives the group with this name; tokens carry it, not the name. */
    public static String groupId(String name) {
        return UUID.nameUUIDFromBytes(("group:" + name).getBytes(StandardCharsets.UTF_8))
                .toString();
    }

    /** The person the next authorization request signs in. */
    public void signInAs(String name) {
        account(name);
        signingIn = name;
    }

    /**
     * Shows a sign-in screen, as Entra ID does: it lists the directory, and the person picks who
     * signs in. For trying the app by hand ({@code TryUc23}); the tests leave it off and use
     * {@link #signInAs}.
     */
    public void showSignInScreen() {
        signInScreen = true;
    }

    private void discovery(HttpExchange exchange) throws IOException {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("issuer", issuer());
        config.put("authorization_endpoint", authorizationEndpoint());
        config.put("token_endpoint", issuer() + "/token");
        config.put("jwks_uri", issuer() + "/keys");
        config.put("response_types_supported", List.of("code"));
        config.put("subject_types_supported", List.of("public"));
        config.put("id_token_signing_alg_values_supported", List.of("RS256"));
        config.put("scopes_supported", List.of("openid", "profile"));
        config.put("token_endpoint_auth_methods_supported", List.of("client_secret_basic"));
        json(exchange, 200, config);
    }

    private void keys(HttpExchange exchange) throws IOException {
        json(exchange, 200, new JWKSet(key.toPublicJWK()).toJSONObject());
    }

    private void authorize(HttpExchange exchange) throws IOException {
        Map<String, String> query = form(exchange.getRequestURI().getRawQuery());
        if (signInScreen) {
            String picked = query.get("login_as");
            if (picked == null || !directory.containsKey(picked)) {
                signInPage(exchange);
                return;
            }
            signingIn = picked;
        }
        if (signingIn == null || !CLIENT_ID.equals(query.get("client_id"))) {
            json(exchange, 400, Map.of("error", "invalid_request"));
            return;
        }
        String code = UUID.randomUUID().toString();
        grants.put(code, new Grant(account(signingIn), query.get("nonce")));
        String location = query.get("redirect_uri") + "?code=" + code + "&state="
                + URLEncoder.encode(query.get("state"), StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    // The directory as links, each the same authorization request with the person picked
    private void signInPage(HttpExchange exchange) throws IOException {
        String self = exchange.getRequestURI().getRawPath() + "?"
                + exchange.getRequestURI().getRawQuery();
        StringBuilder page = new StringBuilder("""
                <!doctype html><html lang="pt"><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Entrar · Entra ID de teste</title>
                <style>body{font-family:system-ui,sans-serif;max-width:32rem;margin:3rem auto;padding:0 1rem}
                a{display:block;padding:.75rem 1rem;margin:.5rem 0;border:1px solid #ccc;border-radius:.5rem;
                color:inherit;text-decoration:none}a:hover,a:focus{border-color:#d9690f}small{color:#666}</style>
                <h1>Entrar como</h1><p><small>Entra ID de teste: escolha a pessoa.</small></p>
                """);
        directory.values().stream()
                .sorted(java.util.Comparator.comparing(Account::name))
                .forEach(account -> page.append("<a href=\"")
                        .append(html(self + "&login_as=" + URLEncoder.encode(account.name(), StandardCharsets.UTF_8)))
                        .append("\">")
                        .append(html(account.name()))
                        .append("<br><small>")
                        .append(html(account.jobTitle() + " · " + account.unit()))
                        .append("</small></a>"));
        byte[] bytes = page.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static String html(String text) {
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private void token(HttpExchange exchange) throws IOException {
        Map<String, String> body = form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        Grant grant = grants.remove(String.valueOf(body.get("code")));
        if (!clientAuthenticated(exchange) || grant == null) {
            json(exchange, 400, Map.of("error", "invalid_grant"));
            return;
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("access_token", UUID.randomUUID().toString());
        response.put("token_type", "Bearer");
        response.put("expires_in", 300);
        response.put("scope", "openid profile");
        response.put("id_token", idToken(grant));
        json(exchange, 200, response);
    }

    private boolean clientAuthenticated(HttpExchange exchange) {
        String expected = "Basic "
                + Base64.getEncoder()
                        .encodeToString((CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8));
        return expected.equals(exchange.getRequestHeaders().getFirst("Authorization"));
    }

    private String idToken(Grant grant) {
        Account account = grant.account();
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(issuer())
                .subject(account.id())
                .audience(CLIENT_ID)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(5, ChronoUnit.MINUTES)))
                .claim("nonce", grant.nonce())
                .claim("oid", account.id())
                .claim("name", account.name())
                .claim("department", account.unit())
                .claim("jobTitle", account.jobTitle())
                .claim("manager", account.manager())
                .claim("roles", account.appRole() == null ? List.of() : List.of(account.appRole()));
        // Like Entra ID, the claim is left out for someone in no group.
        if (!account.groups().isEmpty()) {
            claims.claim(
                    "groups",
                    account.groups().stream().map(FakeEntraId::groupId).toList());
        }
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256)
                            .keyID(key.getKeyID())
                            .build(),
                    claims.build());
            jwt.sign(new RSASSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> form(String encoded) {
        Map<String, String> values = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return values;
        }
        for (String pair : encoded.split("&")) {
            int eq = pair.indexOf('=');
            String name = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            values.put(
                    URLDecoder.decode(name, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return values;
    }

    private static void json(HttpExchange exchange, int status, Map<String, ?> body) throws IOException {
        byte[] bytes = JSONObjectUtils.toJSONString(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
