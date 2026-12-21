# Changelog

## 0.1.0-alpha.1

First public release. Minecraft 1.20.1, Forge 47.4.4 or newer. Every change below has its own entry in the `[fixes]` table of `config/equivium-common.toml` and can be turned off. How much each one helps depends on the modpack, the world and the hardware: some only matter with many entities, data packs or specific mods.

### Server and world (on by default)

- `entity_collision_section_skip`: collision checks skip 16×16×16 sections that hold no collidable entity.
- `selector_type_index`, `selector_score_index`, `selector_tag_candidate_cache`: `@e[type=...]` and `@e[scores=...]` selectors walk only the entities that can match, in vanilla order.
- `direct_tag_lookup`: tag checks on blocks, items and entities use a direct index instead of a hash lookup.
- `pathfinding_neighbor_skip`: pathfinding skips the danger checks of neighbour blocks that cannot burn, prick or wet.
- `turtle_egg_search_skip`: zombies skip their turtle egg search when no nearby section contains turtle eggs.
- `no_empty_region_files`: structure lookups no longer create empty region files for regions that are not on disk.
- `registry_snapshot_reuse`: the registry snapshot written into `level.dat` is built once and reused while no registry changes.
- `event_bus_direct_dispatch`: frequently posted Forge events call their listeners directly, only with the reviewed event bus 6.2.33.

### Client (on by default)

- `entity_vertex_bulk_write`: entity and item vertices are written in fewer, larger writes.
- `shader_vertex_bulk_write`: with a shader pack (Oculus), the vanilla part of each vertex is still written in one go.
- `sound_start_no_wait`, `sound_full_channels_no_wait`: starting a sound no longer waits for the whole sound queue when the answer is already known.

### Bug fixes (on by default)

- `lan_double_click_fix`: joining a LAN game with a double click no longer crashes when a mod changes the screen's buttons on close.
- `create_texture_race_fix`: Create 6.0.6 and 6.0.8 and their add-ons no longer fail to start, sometimes, because textures were registered from several threads at once.

### Other mods (on by default, only when the mod's code is the reviewed one)

- `lostcities_street_plan_cache`, `lostcities_chunk_plan_cache`: The Lost Cities 7.5.9 builds each street plan and chunk plan once.

### Off by default

- `entity_box_index`: an index of entity boxes for nearby-entity searches. It relies on no other mod writing an entity's box behind the game's back.
- `itemblacklist_slot_lookup`: Item Blacklist 1.1.5 reads only the slot it checks. Not yet compared inside the game.
- `parallel_structure_search`: structure searches (`/locate`, maps, Eye of Ender) check candidates on worker threads. Experimental.
- `thread_priorities`: lower priority for world generation worker threads, following the idea of Smooth Boot (Reloaded). Experimental; measured on one machine only.
- `structure_search_metrics`: only measures structure searches.

### Diagnostics

- `"check"` mode runs the original and the new code side by side, counts differences and always keeps the original result.
- `-Dequivium.log=true` writes per-session diagnostic files to the `equivium` folder.
