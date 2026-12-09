# Patches

> Generated from `patches-list.json` — **v1.0.0-dev.2** (`dev`) · **12 patches** across **1 app** · back to [README](README.md)

---

## Gboard (com.google.android.inputmethod.latin)

**Supported versions:** `18.8.3.1022711984-release-arm64-v8a`

| Patch | Details |
|---|---|
| **Bluetooth microphone setting** | Adds "Use Bluetooth microphone" to Voice typing settings (flag enable_use_bluetooth_setting). |
| **Change package name** | Changes the package name so the patched Gboard installs alongside the stock (system) Gboard instead of replacing it. Google account features such as sync and server-side settings may not work in the renamed copy.<br><sub>Options: Package name, Signing certificate SHA-256</sub> |
| **Close proactive suggestions** | Adds a close button to the proactive suggestions row (flag enable_close_proactive_suggestions_access_point). |
| **Enable Rambler** | Makes Rambler (natural voice typing) selectable in Voice typing settings. Gboard turns it on with server flags, which a renamed, re-signed Gboard cannot receive. |
| **Inline suggestions** | Adds Smart Compose (inline suggestions) to Text correction settings (flag enable_inline_suggestions_on_client_side). |
| **Rambler auto stop** | Ends Rambler voice typing after a number of seconds without speech, keeping the text. Standard voice typing keeps Gboard's own timeout.<br><sub>Options: Seconds without speech</sub> |
| **Rambler selector in voice settings** | With PixelBoard's patches: keeps Rambler selectable on the Voice typing page after switching to Standard, and lets PixelBoard follow the dictation type chosen there. Does nothing without PixelBoard. |
| **Rambler voice corrections** | Adds Rambler's voice corrections list to its settings, with "Remember corrected words", "Clear all corrected words" and import/export, and turns on the on-device store that keeps the list (up to 500 words). Google enables these with server flags, which a re-signed Gboard cannot receive. |
| **Traditional Chinese double pinyin** | Adds the Pinyin scheme setting (double pinyin: Microsoft, flyPY, Ziranma, Unispim, Pinyin PlusPlus, Intelligent ABC) to the Traditional Chinese pinyin keyboard. |
| **Traditional Chinese voice punctuation** | Adds automatic punctuation to Traditional Chinese (zh-TW) voice typing with Advanced Voice Typing (Smart Dictation): admits zh-TW to its features, downloads the zh-TW punctuation model once per start, and keeps its formatter on for zh-TW. |
| **Voice typing fixes** | Saves battery when Rambler is the dictation type, by keeping the Smart Dictation stack that PixelBoard's Advanced Voice Typing turns on at its stock (off) state. Standard voice typing can fall back to Google's server recognizer when the language has no on-device model, and reuses the on-device model check instead of repeating it on every keyboard open. Switching the dictation type in Voice typing settings restarts Gboard and reopens that page, so the new type takes effect right away. |
| **Voice typing in airplane mode over Wi-Fi** | Lets voice typing use Google's server recognizer (S3) in airplane mode when Wi-Fi is connected. Gboard otherwise treats airplane mode as having no network. |

---
