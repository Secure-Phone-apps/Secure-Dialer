# AI Agent Instructions & Guidelines

## Codebase Map Navigation & Maintenance Rule (STRICT)
On EVERY future turn, the AI agent MUST strictly follow this navigation and update protocol:
1. **Read `CODEBASE_MAP.md` First:** Always read `CODEBASE_MAP.md` at the start of the turn instead of listing directories or searching across the whole repo.
2. **Targeted File Inspection:** Open only the specific target files identified from `CODEBASE_MAP.md` before editing.
3. **Keep `CODEBASE_MAP.md` Synchronized:** Update `CODEBASE_MAP.md` at the end of any turn where main source files (`app/src/main/java/...`), key resource/config files, responsibilities, or public symbols were added, removed, or changed.

## Asset & Screenshot Preservation Rule (STRICT)
- **DO NOT** delete, overwrite, re-generate, or modify any files inside `assets/` or `assets/screenshots/` (e.g. `secure_dialer_hero.jpg`, `dialpad.jpg`, `recents.jpg`, `active_call.jpg`, etc.).
- **DO NOT** run `generate_image` or replace existing image files in the repository.
- Preserve all user-provided original screenshots and media assets exactly as they are.
