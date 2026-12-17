package io.answercache.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Requires an API key in the {@value #HEADER} header on every request except the health and info
 * probes. Keys are configured as {@code tenant:key} pairs, so each caller is tied to one tenant and
 * the tenant is put on the request for controllers to read with
 * {@code @RequestAttribute(ApiKeyFilter.TENANT)}.
 *
 * <p>Only SHA-256 hashes of the keys are kept in memory, and every request is compared against
 * every key in constant time, so response timing says nothing about how close a guess was.
 */
@Component
@ConditionalOnWebApplication
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ApiKeyFilter extends OncePerRequestFilter {
    public static final String HEADER = "X-API-Key";
    public static final String TENANT = "app.tenant";
    static final int MIN_KEY_LENGTH = 16;

    private static final Pattern TENANT_NAME = Pattern.compile("[A-Za-z0-9_.\\-]{1,64}");
    private static final Set<String> OPEN_PATHS = Set.of("/actuator/health", "/actuator/info");

    private record Credential(String tenant, byte[] keyHash) {
    }

    private final List<Credential> credentials;
    private final ObjectMapper json;

    public ApiKeyFilter(@Value("${app.api-keys:}") String apiKeys, ObjectMapper json) {
        this.credentials = parse(apiKeys);
        this.json = json;
    }

    /** Parses "tenant:key,tenant2:key2". Refuses to start without at least one well-formed key. */
    static List<Credential> parse(String apiKeys) {
        List<Credential> out = new ArrayList<>();
        for (String entry : apiKeys == null ? new String[0] : apiKeys.split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int colon = trimmed.indexOf(':');
            if (colon < 1) {
                throw new IllegalStateException("Each entry of app.api-keys must look like tenant:key");
            }
            String tenant = trimmed.substring(0, colon);
            String key = trimmed.substring(colon + 1);
            if (!TENANT_NAME.matcher(tenant).matches()) {
                throw new IllegalStateException("Tenant names in app.api-keys must be 1-64 letters, digits, '_', '-' or '.'");
            }
            if (key.length() < MIN_KEY_LENGTH) {
                throw new IllegalStateException("API key for tenant " + tenant + " is shorter than "
                        + MIN_KEY_LENGTH + " characters");
            }
            out.add(new Credential(tenant, sha256(key)));
        }
        if (out.isEmpty()) {
            throw new IllegalStateException("No API keys configured. Set APP_API_KEYS to tenant:key pairs, "
                    + "for example APP_API_KEYS=demo:$(openssl rand -hex 24)");
        }
        return List.copyOf(out);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return OPEN_PATHS.contains(path) || path.startsWith("/actuator/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(HEADER);
        String tenant = presented == null ? null : match(presented);
        if (tenant == null) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                    "Missing or invalid " + HEADER + " header");
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            json.writeValue(response.getOutputStream(), problem);
            return;
        }
        request.setAttribute(TENANT, tenant);
        chain.doFilter(request, response);
    }

    private String match(String presented) {
        byte[] hash = sha256(presented);
        String found = null;
        for (Credential c : credentials) {
            if (MessageDigest.isEqual(hash, c.keyHash()) && found == null) {
                found = c.tenant();
            }
        }
        return found;
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
