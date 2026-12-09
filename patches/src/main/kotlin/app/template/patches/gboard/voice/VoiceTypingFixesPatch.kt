/*
 * Voice typing flag fixes: Rambler battery fix and Smart Dictation S3 fallback / SbG check caching,
 * plus a Gboard restart when the dictation type changes in Voice typing settings.
 *
 * Flag choices ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * Advanced Voice Typing), licensed under GPLv3. Works on top of PixelBoard's Advanced Voice Typing
 * by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3.
 */
package app.template.patches.gboard.voice

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.gboard.flags.FlagOverride
import app.template.patches.gboard.flags.enableFlagOverride
import app.template.patches.gboard.flags.flagOverridesHookPatch
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags

private const val EXTENSION_CLASS = "Lapp/template/extension/gboard/VoiceTypingFixes;"
private const val SELECTION_STUB = "readRamblerSelection"
private const val CONTEXT = "Landroid/content/Context;"

/** Resource id of the `enable_jetson` preference key ("Dictation type" is Rambler) in 18.8.3. */
private const val ENABLE_JETSON_PREF_KEY = 0x7f140956

/**
 * Gboard's Rambler selection check (ndi.a(Context) in 18.8.3):
 * `return Preferences.get(context).getBoolean(R.string.enable_jetson, false);`
 */
internal object RamblerSelectedFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "Z",
    parameters = listOf(CONTEXT),
    filters = listOf(literal(ENABLE_JETSON_PREF_KEY)),
    custom = { method, _ -> method.implementation?.instructions?.count() == 7 },
)

@Suppress("unused")
val voiceTypingFixesPatch = bytecodePatch(
    name = "Voice typing fixes",
    description = "Saves battery when Rambler is the dictation type, by keeping the Smart Dictation " +
        "stack that PixelBoard's Advanced Voice Typing turns on at its stock (off) state. " +
        "Standard voice typing can fall back to Google's server recognizer when the language has " +
        "no on-device model, and reuses the on-device model check instead of repeating it on " +
        "every keyboard open. Switching the dictation type in Voice typing settings restarts " +
        "Gboard and reopens that page, so the new type takes effect right away.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    dependsOn(flagOverridesHookPatch)

    execute {
        // VoiceTypingFixes.readRamblerSelection(Context) -> Gboard's own check.
        val selection = RamblerSelectedFingerprint.method
        val stub = mutableClassDefBy(EXTENSION_CLASS).methods.single { it.name == SELECTION_STUB }
        stub.addInstructions(
            0,
            """
                invoke-static { p0 }, ${selection.definingClass}->${selection.name}($CONTEXT)Z
                move-result v0
                return v0
            """,
        )

        // FlagOverrides calls VoiceTypingFixes.apply on every flag read.
        enableFlagOverride(FlagOverride.VOICE_TYPING_FIXES)
    }
}
