/*
 * Gboard features that Google enables with a single server flag.
 *
 * Flags ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * Use Bluetooth Microphone, Inline Suggestions and Close Proactive Suggestions), licensed under
 * GPLv3.
 */
package app.template.patches.gboard.features

import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.gboard.flags.FlagOverride
import app.template.patches.gboard.flags.enableFlagOverride
import app.template.patches.gboard.flags.flagOverridesHookPatch
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD

private fun flagFeaturePatch(name: String, description: String, override: FlagOverride) =
    bytecodePatch(name = name, description = description, default = true) {
        compatibleWith(COMPATIBILITY_GBOARD)

        extendWith("extensions/extension.mpe")

        dependsOn(flagOverridesHookPatch)

        execute {
            enableFlagOverride(override)
        }
    }

@Suppress("unused")
val bluetoothMicrophonePatch = flagFeaturePatch(
    name = "Bluetooth microphone setting",
    description = "Adds \"Use Bluetooth microphone\" to Voice typing settings " +
        "(flag enable_use_bluetooth_setting).",
    override = FlagOverride.BLUETOOTH_MICROPHONE,
)

@Suppress("unused")
val inlineSuggestionsPatch = flagFeaturePatch(
    name = "Inline suggestions",
    description = "Adds Smart Compose (inline suggestions) to Text correction settings " +
        "(flag enable_inline_suggestions_on_client_side).",
    override = FlagOverride.INLINE_SUGGESTIONS,
)

@Suppress("unused")
val closeProactiveSuggestionsPatch = flagFeaturePatch(
    name = "Close proactive suggestions",
    description = "Adds a close button to the proactive suggestions row " +
        "(flag enable_close_proactive_suggestions_access_point).",
    override = FlagOverride.CLOSE_PROACTIVE_SUGGESTIONS,
)
