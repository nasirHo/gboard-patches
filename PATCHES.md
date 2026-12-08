# Patches

> Generated from `patches-list.json` — **v1.0.0-dev.1** (`dev`) · **4 patches** across **1 app** · back to [README](README.md)

---

## Gboard (com.google.android.inputmethod.latin)

**Supported versions:** `18.8.3.1022711984-release-arm64-v8a`

| Patch | Details |
|---|---|
| **Change package name** | Changes the package name so the patched Gboard installs alongside the stock (system) Gboard instead of replacing it. Google account features such as sync and server-side settings may not work in the renamed copy.<br><sub>Options: Package name, Signing certificate SHA-256</sub> |
| **Enable Rambler** | Makes Rambler (natural voice typing) selectable in Voice typing settings. Gboard turns it on with server flags, which a renamed, re-signed Gboard cannot receive. |
| **Traditional Chinese double pinyin** | Adds the Pinyin scheme setting (double pinyin: Microsoft, flyPY, Ziranma, Unispim, Pinyin PlusPlus, Intelligent ABC) to the Traditional Chinese pinyin keyboard. |
| **Voice typing fixes** | Saves battery when Rambler is the dictation type, by keeping the Smart Dictation stack that PixelBoard's Advanced Voice Typing turns on at its stock (off) state. Standard voice typing can fall back to Google's server recognizer when the language has no on-device model, and reuses the on-device model check instead of repeating it on every keyboard open. A changed dictation type takes effect after Gboard restarts. |

---
