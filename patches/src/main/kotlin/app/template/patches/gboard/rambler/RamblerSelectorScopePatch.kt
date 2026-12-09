/*
 * Rambler selector in voice settings: keeps the Rambler choice of Gboard's Voice typing page
 * available when Standard is the selected dictation type.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardRamblerOfficialSelectorPatch, v5.0.0: the voice settings scope wrappers and the selection
 * write and read observers), licensed under GPLv3. The wrappers call the official selection
 * runtime of PixelBoard's Advanced Voice Typing by Akshay Kadam
 * (https://github.com/Akshayykadam/PixelBoard, GboardRambler1803OfficialSelectionRuntime),
 * licensed under GPLv3, whose own selector patch has no Gboard 18.8.3 targets.
 */
package app.template.patches.gboard.rambler

import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.template.patches.gboard.shared.addThrowableCatch
import app.template.patches.gboard.shared.requireMethod
import app.template.patches.gboard.shared.structuralFingerprint
import app.template.patches.gboard.shared.wrapMethod
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode

private const val PIXELBOARD_PACKAGE = "Lcom/akshaykadam/pixelboard/"
private const val RUNTIME =
    "Lcom/akshaykadam/pixelboard/extension/rambler/GboardRambler1803OfficialSelectionRuntime;"
private const val ENTER_SCOPE = "enterVoiceSettingsScope"
private const val EXIT_SCOPE = "exitVoiceSettingsScope"
private const val UPDATE_SELECTION = "updateOfficialSelection"

private const val VOICE_SETTINGS =
    "Lcom/google/android/apps/inputmethod/latin/preference/VoiceSettingsFragment;"
private const val SELECTOR =
    "Lcom/google/android/libraries/inputmethod/preferencewidgets/CustomSelectorWithWidgetPreference;"
private const val CONTEXT = "Landroid/content/Context;"

/** Name suffix of the wrapped original methods, which stay in their class. */
private const val ORIGINAL_SUFFIX = "MorpheRamblerSelector"

private enum class Role {
    /** The body runs inside PixelBoard's voice settings scope (Rambler flags on). */
    SCOPE,
    /** Static `void (boolean rambler, ...)`: PixelBoard learns the choice after the write. */
    SELECTION_WRITE,
    /** Static `boolean (Context)`: PixelBoard learns the stored choice after the read. */
    SELECTION_READ,
}

private class Target(
    val type: String,
    val name: String,
    val parameters: List<String>,
    val returnType: String,
    val static: Boolean,
    val role: Role,
    /** structuralFingerprint of the stock 18.8.3 body; any earlier change by a patch fails. */
    val fingerprint: String,
    val description: String,
) {
    val descriptor get() = "$type->$name(${parameters.joinToString("")})$returnType"
}

/*
 * How Gboard 18.8.3 builds the Voice typing page (VoiceSettingsFragment, "VSF"), and which call
 * decides whether Rambler can be chosen:
 *  - onCreate VSF.e(Bundle): aN() (enable_agentic_dictation && config_agentic_dictation) picks the
 *    unified layout (with the Rambler / Standard selector) or the legacy one.
 *  - onStart: the settings lifecycle callback (rgi) calls CommonPreferenceFragment.bd(), which
 *    calls VSF.aD() (layout resource, aN() again), VSF.aE() (aN() -> aK(): the selector setup,
 *    which attaches the Rambler click handlers only when both flags are on) and then the
 *    preference initializers, where LatinVoiceInputPreferenceInitializer (fcq.b) hides or disables
 *    the Rambler choice when config_agentic_dictation is off.
 *  - onResume VSF.ab(): aN() -> aK() again.
 * Jason Wu wraps e, aD and ab; aE and fcq.b also run outside them (from bd()), so they are
 * wrapped here too.
 */
private val TARGETS = listOf(
    Target(
        VOICE_SETTINGS, "e", listOf("Landroid/os/Bundle;"), "V", static = false, Role.SCOPE,
        "0317b4878f6f7ca10ba42409d1d1fe2edef6e3bc1884528124d79849b75150be",
        "voice settings onCreate",
    ),
    Target(
        VOICE_SETTINGS, "aD", emptyList(), "I", static = false, Role.SCOPE,
        "db6de9b25e1061315a74da3e80f27bc483952625a072532fd20aae03a2eaf707",
        "voice settings layout",
    ),
    Target(
        VOICE_SETTINGS, "aE", emptyList(), "V", static = false, Role.SCOPE,
        "2343873272f03c53e28d9c4c94e1d1c0c311897cc6f185214b2072613c2ff060",
        "voice settings preference setup",
    ),
    Target(
        VOICE_SETTINGS, "ab", emptyList(), "V", static = false, Role.SCOPE,
        "9f187d7790f27160a85170f60d847e0f4af34dd84a040b4c987cda153ff7a7a6",
        "voice settings onResume",
    ),
    Target(
        "Lfcq;", "b", listOf(CONTEXT, "Lrfs;"), "V", static = false, Role.SCOPE,
        "27bd05ea35a6ff767126a5ebd4b6174db761b557e84c6e38060f52d050d45f8b",
        "voice preference initializer",
    ),
    Target(
        VOICE_SETTINGS, "aF", listOf("Z", "Lqzm;", SELECTOR, SELECTOR), "V", static = true,
        Role.SELECTION_WRITE,
        "eac313cc9a454314bb8ab1ce15c9fe1b4beeb66a140108f09c39e5601c38c24a",
        "dictation type write",
    ),
    Target(
        "Lndi;", "a", listOf(CONTEXT), "Z", static = true, Role.SELECTION_READ,
        "1584b006e899568eee8fecd3aa084b8345063970e4f173d1594846356a241d22",
        "dictation type read",
    ),
)

/**
 * Whether PixelBoard's official selection runtime is present. Fails when PixelBoard is
 * present without the runtime this patch calls.
 */
private fun BytecodePatchContext.pixelBoardRuntimePresent(): Boolean {
    if (classDefByOrNull(RUNTIME) == null) {
        if (classDefByOrNull { it.type.startsWith(PIXELBOARD_PACKAGE) } != null) {
            throw PatchException(
                "PixelBoard patches found, but not its Rambler selection runtime $RUNTIME. " +
                    "This PixelBoard version is not supported by Rambler selector in voice settings.",
            )
        }
        return false
    }
    listOf(
        Triple(ENTER_SCOPE, emptyList(), "V"),
        Triple(EXIT_SCOPE, emptyList(), "V"),
        Triple(UPDATE_SELECTION, listOf("Z"), "V"),
    ).forEach { (name, parameters, returnType) ->
        val method = requireMethod(RUNTIME, name, parameters, returnType, static = true)
        if (!AccessFlags.PUBLIC.isSet(method.accessFlags)) {
            throw PatchException("$RUNTIME->$name is not public")
        }
    }
    return true
}

private fun Target.wrapperBody(original: String, words: Int): String {
    val arguments = (0 until words).joinToString(", ") { "p$it" }
    val invoke = "invoke-${if (static) "static" else "direct"} { $arguments }, $original"
    val returns = returnType != "V"
    val moveResult = if (returns) "move-result v0" else ""
    val returnInstruction = if (returns) "return v0" else "return-void"
    return when (role) {
        // The catch (instructions from the original call up to the first exit call) is added
        // afterwards; method smali cannot carry it.
        Role.SCOPE -> """
            invoke-static { }, $RUNTIME->$ENTER_SCOPE()V
            $invoke
            $moveResult
            invoke-static { }, $RUNTIME->$EXIT_SCOPE()V
            $returnInstruction
            move-exception v1
            invoke-static { }, $RUNTIME->$EXIT_SCOPE()V
            throw v1
        """
        Role.SELECTION_WRITE -> """
            $invoke
            invoke-static { p0 }, $RUNTIME->$UPDATE_SELECTION(Z)V
            return-void
        """
        Role.SELECTION_READ -> """
            $invoke
            move-result v0
            invoke-static { v0 }, $RUNTIME->$UPDATE_SELECTION(Z)V
            return v0
        """
    }
}

@Suppress("unused")
val ramblerSelectorScopePatch = bytecodePatch(
    name = "Rambler selector in voice settings",
    description = "With PixelBoard's patches: keeps Rambler selectable on the Voice typing page " +
        "after switching to Standard, and lets PixelBoard follow the dictation type chosen " +
        "there. Does nothing without PixelBoard.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    // In finalize, after every patch has executed: PixelBoard's extension classes are merged by
    // then, and a change any patch made to the targets fails the shape check below.
    finalize {
        if (!pixelBoardRuntimePresent()) {
            return@finalize
        }

        // Everything the wrappers use, checked before anything changes.
        val methods = TARGETS.map { target ->
            val method = requireMethod(
                target.type, target.name, target.parameters, target.returnType, target.static,
            )
            val words = target.parameters.size + if (target.static) 0 else 1
            if (words > 5 || target.parameters.any { it == "J" || it == "D" }) {
                throw PatchException("Unexpected parameters of ${target.descriptor}")
            }
            target to method
        }
        val changed = methods.mapNotNull { (target, method) ->
            val actual = method.structuralFingerprint()
            if (actual == target.fingerprint) null else "${target.description} ${target.descriptor} ($actual)"
        }
        if (changed.isNotEmpty()) {
            throw PatchException(
                "Unexpected code (this Gboard version is not supported, or another patch already " +
                    "changed it): ${changed.joinToString("; ")}",
            )
        }

        methods.forEach { (target, method) ->
            val owner = mutableClassDefBy(target.type)
            val words = target.parameters.size + if (target.static) 0 else 1
            val original = "${target.type}->${target.name}$ORIGINAL_SUFFIX" +
                "(${target.parameters.joinToString("")})${target.returnType}"
            val wrapper = owner.wrapMethod(method, ORIGINAL_SUFFIX, target.wrapperBody(original, words))
            if (target.role == Role.SCOPE) {
                // enter(); original() [move-result]; exit(); return; move-exception; exit(); throw
                val code = wrapper.instructions
                val call = 1
                val exit = if (target.returnType == "V") 2 else 3
                val handler = code.indexOfFirst { it.opcode == Opcode.MOVE_EXCEPTION }
                if (target.static || code.size != exit + 5 ||
                    code[0].opcode != Opcode.INVOKE_STATIC ||
                    code[call].opcode != Opcode.INVOKE_DIRECT ||
                    code[exit].opcode != Opcode.INVOKE_STATIC ||
                    handler != exit + 2
                ) {
                    throw PatchException("Unexpected wrapper code of ${target.descriptor}")
                }
                // try { original() [move-result] } catch (Throwable) { exit(); throw }
                wrapper.addThrowableCatch(call, exit, handler)
            }
        }
    }
}
