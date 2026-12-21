package io.github.dante1055dx.equivium;

import io.github.dante1055dx.equivium.fixes.Fixes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

/** Which jar is running: the build writes it inside the jar, it is not taken from the file name. */
public final class Version {
    private Version() {}

    /** What the build wrote; empty if it cannot be read. */
    static Properties read() {
        Properties properties = new Properties();
        try (InputStream in = Version.class.getResourceAsStream("/equivium.version.properties")) {
            if (in != null) properties.load(in);
        } catch (IOException e) {
            properties.setProperty("commit", e.toString());
        }
        return properties;
    }

    /** product, minecraft, loader, built_against and commit of the jar; config_fingerprint, the fingerprint of the modes it started with. */
    public static Map<String, Object> fields() {
        Map<String, Object> fields = new LinkedHashMap<>();
        Properties properties = read();
        for (String key : new String[] {"product", "minecraft", "loader", "built_against", "commit"}) fields.put(key, properties.getProperty(key, "?"));
        fields.put("config_fingerprint", fingerprint(Fixes.modeSummary()));
        return fields;
    }

    static String fingerprint(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)), 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
