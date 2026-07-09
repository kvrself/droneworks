# Droneworks

Create: Aeronautics addon (Minecraft 1.21.1 + NeoForge).

## Modding knowledge vault
Reusable patterns, API notes, and hard-won gotchas for Create/Aeronautics/Create-Radar
addons live in an Obsidian vault at **`~/modding-vault/`** (index: `00-MOC.md`).

- **Consult it before writing addon code** — check for an existing recipe instead of re-deriving
  (registration, smart block entities, network payloads, mixins, placement helpers, config, the
  Sable/VS2 sub-level API, etc.).
- **Extend it** when a new reusable pattern or hard-won gotcha emerges: copy a `_templates/` note,
  fill it (cite the source file), and add a line to `00-MOC.md`.
