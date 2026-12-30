Put the CurseForge key used for bundled builds in `curseforge.key` in this directory: one line, no quotes, no surrounding whitespace. This file is git-ignored and must never be committed.

The build also accepts `LUMEN_CF_BUNDLED_KEY` (and falls back to `LUMEN_CF_API_KEY`) for CI, where the secret is supplied by the pipeline instead of a local file. A build without a key is valid: the launcher then asks the user for one in Settings → Сеть.

If a bundled key is revoked, issue a new build with a replacement key; users can override it immediately with their own key in Settings → Сеть or via `LUMEN_CF_API_KEY`. Never paste a key into source code, logs, issues, or chat.
