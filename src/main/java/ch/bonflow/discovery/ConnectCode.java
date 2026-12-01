package ch.bonflow.discovery;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Text of the QR code the app scans: the plain address, or, if the server has its own certificate
 * authority, a small JSON object {@code {"url": "...", "ca": "<base64 of the root certificate>"}}.
 */
public final class ConnectCode {

    private ConnectCode() {
    }

    public static String payload(String url, Optional<String> caBase64) {
        if (caBase64.isEmpty()) {
            return url;
        }
        return "{\"url\":" + quote(url) + ",\"ca\":" + quote(caBase64.get()) + "}";
    }

    /** The certificate of the PEM file without its header, footer and line breaks; empty if unreadable. */
    public static Optional<String> readCa(String caFile) {
        if (caFile == null || caFile.isBlank()) {
            return Optional.empty();
        }
        try {
            return stripArmor(Files.readString(Path.of(caFile.strip())));
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    static Optional<String> stripArmor(String pem) {
        String body = pem.lines().map(String::strip)
                .filter(line -> !line.isEmpty() && !line.startsWith("-----")).reduce("", String::concat);
        return body.isEmpty() ? Optional.empty() : Optional.of(body);
    }

    private static String quote(String text) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                default -> out.append(c);
            }
        }
        return out.append('"').toString();
    }
}
