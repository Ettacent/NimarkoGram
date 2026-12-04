/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

final class CardEndpoint {
    private static final int MAX_URL = 512;
    private static final Pattern DNS_NAME = Pattern.compile(
            "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?");
    private static final Pattern URL_PATH = Pattern.compile("(?:/[A-Za-z0-9._~/-]*)?");
    private static final Pattern CREDENTIAL_SEGMENT = Pattern.compile(
            "(?:api[-_]?keys?|auth(?:entication|orization)?|bearer|credentials?|passwords?|"
                    + "(?:(?:access|auth|refresh)[-_]?)?tokens?|secrets?|signatures?)(?:[-_.].*)?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern OPAQUE_SEGMENT = Pattern.compile(
            "[a-fA-F0-9]{24,}|[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}|"
                    + "(?:gh[pousr]_|github_pat_|sk-)[A-Za-z0-9_-]{12,}|"
                    + "eyJ[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+){2}|[A-Za-z0-9_-]{40,}|"
                    + "(?=[A-Za-z0-9_-]{24,}$)(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9])[A-Za-z0-9_-]+");
    private static final String[] LOCAL_SUFFIXES = {
            "localhost", "local", "localdomain", "internal", "intranet", "lan", "home", "home.arpa", "onion"
    };

    static String normalize(String value) {
        if (value == null || value.length() > MAX_URL) {
            throw UserCards.invalid(UserCards.Problem.URL);
        }
        String trimmed = value.trim();
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException e) {
            throw UserCards.invalid(UserCards.Problem.URL);
        }
        String host = uri.getHost();
        String path = uri.getRawPath();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || host.length() > 253
                || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || path == null || !URL_PATH.matcher(path).matches()) {
            throw UserCards.invalid(UserCards.Problem.URL);
        }
        host = host.toLowerCase(Locale.ROOT);
        String authority = uri.getRawAuthority().toLowerCase(Locale.ROOT);
        if ((!authority.equals(host) && !authority.equals(host + ":443"))
                || !DNS_NAME.matcher(host).matches()) {
            throw UserCards.invalid(UserCards.Problem.URL);
        }
        for (String suffix : LOCAL_SUFFIXES) {
            if (host.equals(suffix) || host.endsWith("." + suffix)) {
                throw UserCards.invalid(UserCards.Problem.URL);
            }
        }
        for (String part : path.split("/")) {
            if (part.equals(".") || part.equals("..") || CREDENTIAL_SEGMENT.matcher(part).matches()
                    || OPAQUE_SEGMENT.matcher(part).matches()) {
                throw UserCards.invalid(UserCards.Problem.URL);
            }
        }
        return "https://" + host + (path.isEmpty() ? "/" : path);
    }

    private CardEndpoint() {}
}
