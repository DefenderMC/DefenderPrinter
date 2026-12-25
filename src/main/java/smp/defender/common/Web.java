package smp.defender.common;

import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

/** Downloads files from links that were already checked. */
public final class Web {
    private Web() {}
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();

    /** Blocks. Returns up to max + 1 bytes, so the caller can see that a file is too big. */
    public static byte[] get(URI link, int max, String what) throws Problem {
        try {
            var answer = HTTP.send(HttpRequest.newBuilder(link).timeout(Duration.ofSeconds(25)).header("User-Agent", "Mozilla/5.0").build(), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = answer.body()) {
                if (answer.statusCode() != 200) throw new Problem("That link did not work (error " + answer.statusCode() + ").");
                return in.readNBytes(max + 1);
            }
        } catch (IOException e) { throw new Problem("Could not download that " + what + "."); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new Problem("The server is shutting down."); }
    }

    /** Only https links to these hosts, so nobody can make the server open something else. */
    public static URI check(String link, Set<String> hosts, String otherwise) throws Problem {
        URI uri;
        try { uri = URI.create(link.trim()); } catch (IllegalArgumentException e) { throw new Problem("That is not a link."); }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
            || !hosts.contains(uri.getHost().toLowerCase(Locale.ROOT))) throw new Problem(otherwise);
        return uri;
    }

    /** Turns what a player typed into a safe file name. */
    public static String cleanName(String raw) {
        String n = raw.trim().replaceAll("\\s+", "_").replaceAll("[^A-Za-z0-9_-]", "");
        return n.length() > 16 ? n.substring(0, 16) : n;
    }
}
