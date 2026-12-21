package io.github.dante1055dx.equivium.fixes;

import java.util.Map;

/**
 * Names used by Cadence and by Equivium before 0.1.0-alpha.1, when configuration keys and system properties were in Spanish. They are still
 * read so that existing configuration files and launch arguments keep working; Equivium only ever writes the current English names.
 * No game classes and no other Equivium classes: the mixin plugin reads it before Forge has loaded anything.
 */
public final class LegacyNames {
    private LegacyNames() {}

    /** Current fix name (the configuration key) to the name it had before. */
    private static final Map<String, String> FIXES = Map.ofEntries(
            Map.entry("registry_snapshot_reuse", "foto_registros"),
            Map.entry("entity_collision_section_skip", "colisiones_entidades"),
            Map.entry("selector_type_index", "selectores_por_tipo"),
            Map.entry("selector_score_index", "selectores_por_puntaje"),
            Map.entry("selector_tag_candidate_cache", "candidatas_guardadas"),
            Map.entry("event_bus_direct_dispatch", "reparto_bus"),
            Map.entry("structure_search_metrics", "medir_localizar"),
            Map.entry("no_empty_region_files", "regiones_sin_crear"),
            Map.entry("direct_tag_lookup", "etiquetas_directas"),
            Map.entry("shader_vertex_bulk_write", "vertices_con_shaders"),
            Map.entry("entity_vertex_bulk_write", "vertices_directos"),
            Map.entry("parallel_structure_search", "localizar_en_paralelo"),
            Map.entry("thread_priorities", "prioridades_hilos"),
            Map.entry("sound_start_no_wait", "sonido_sin_esperar"),
            Map.entry("sound_full_channels_no_wait", "canales_llenos"),
            Map.entry("entity_box_index", "cajas_juntas"),
            Map.entry("lan_double_click_fix", "clic_lan"),
            Map.entry("pathfinding_neighbor_skip", "caminos_vecinas"),
            Map.entry("turtle_egg_search_skip", "huevos_sin_buscar"),
            Map.entry("lostcities_street_plan_cache", "manzanas_guardadas"),
            Map.entry("lostcities_chunk_plan_cache", "casillas_recordadas"),
            Map.entry("create_texture_race_fix", "create_sin_carrera"),
            Map.entry("itemblacklist_slot_lookup", "huecos_una_vez"));

    /** Current system property name (after {@code equivium.}) to the one it had before; the per-fix ones are derived in {@link #property}. */
    private static final Map<String, String> PROPERTIES = Map.of(
            "root", "raiz",
            "log", "registro",
            "structure_search.threads", "localizar.hilos",
            "structure_search.limit_ms", "localizar.limite_ms",
            "structure_search.window", "localizar.ventana",
            "event_bus_direct_dispatch.threshold", "reparto_bus.umbral");

    /** The old name of a fix, or null if it never had another one. */
    public static String fix(String name) { return FIXES.get(name); }

    /** The old configuration table: {@code [arreglos]}, today {@code [fixes]}. */
    public static final String CONFIG_TABLE = "arreglos";

    /**
     * The old name of a system property, or null: {@code fix.<name>} was {@code arreglo.<old name>}, {@code control.<name>} was
     * {@code control.<old name>}, and a few others had Spanish names.
     */
    public static String property(String name) {
        String old = PROPERTIES.get(name);
        if (old != null) return old;
        if (name.startsWith("fix.")) {
            String fix = fix(name.substring(4));
            return fix != null ? "arreglo." + fix : null;
        }
        if (name.startsWith("control.")) {
            String fix = fix(name.substring(8));
            return fix != null ? "control." + fix : null;
        }
        return null;
    }
}
