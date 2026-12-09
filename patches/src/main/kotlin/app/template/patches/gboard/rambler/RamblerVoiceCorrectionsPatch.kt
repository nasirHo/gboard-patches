/*
 * Rambler voice corrections list for the re-signed Gboard.
 *
 * Flags and proto rewrites ported from Jason Wu's Gboard-patches
 * (https://github.com/jasonwu1994/Gboard-patches, GboardRamblerStockPolicy and
 * GboardRamblerVoiceCorrectionsConfig), licensed under GPLv3.
 */
package app.template.patches.gboard.rambler

import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.gboard.flags.FlagOverride
import app.template.patches.gboard.flags.enableFlagOverride
import app.template.patches.gboard.flags.flagOverridesHookPatch
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD

@Suppress("unused")
val ramblerVoiceCorrectionsPatch = bytecodePatch(
    name = "Rambler voice corrections",
    description = "Adds Rambler's voice corrections list to its settings, with \"Remember corrected " +
        "words\", \"Clear all corrected words\" and import/export, and turns on the on-device store " +
        "that keeps the list (up to 500 words). Google enables these with server flags, which a " +
        "re-signed Gboard cannot receive.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    dependsOn(flagOverridesHookPatch)

    execute {
        enableFlagOverride(FlagOverride.RAMBLER_VOICE_CORRECTIONS)
    }
}
