package io.github.dante1055dx.equivium;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import io.github.dante1055dx.equivium.bootstrap.FixSpecs;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.SystemProperties;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The session folder ({@code <game dir>/equivium/<date_time>/}) and its JSONL files: one line per event, no player data. Written only when
 * {@code -Dequivium.log=true} asks for it or the build itself does: the public jar does not write them.
 */
public final class DiagnosticLog {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static Path directory;
    private static boolean noDirectory = !requested();

    private DiagnosticLog() {}

    private static boolean requested() {
        String log = SystemProperties.get("log");
        return SystemProperties.get("root") != null || Boolean.parseBoolean(log != null ? log : Version.read().getProperty("diagnostic_log"));
    }

    static synchronized Path directory() {
        if (directory == null && !noDirectory) {
            try {
                String rootProperty = SystemProperties.get("root");
                Path base = rootProperty != null ? Path.of(rootProperty) : FMLPaths.GAMEDIR.get().resolve("equivium");
                directory = Files.createDirectories(base.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"))));
            } catch (IOException | RuntimeException e) {
                noDirectory = true;
                LOG.warn("Equivium: could not create the session folder; no file logging", e);
            }
        }
        return directory;
    }

    public static synchronized void append(String file, String event, Map<String, Object> fields) {
        Path dir = directory();
        if (dir == null) return;
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("t", LocalDateTime.now().toString());
        line.put("ev", event);
        line.putAll(fields);
        try {
            Files.writeString(dir.resolve(file), GSON.toJson(line) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.warn("Equivium: could not write {}", file, e);
        }
    }

    public static void counters(String when) {
        for (Fix fix : Fixes.all()) {
            Map<String, Object> line = fix.fields();
            line.put("when", when);
            FixSpecs.FixSpec spec = FixSpecs.of(fix);
            line.put("capability", spec.capability);
            line.put("kind", spec.kind.name());
            line.put("validation", spec.validation.name());
            append("fixes.jsonl", "counters", line);
        }
    }
}
