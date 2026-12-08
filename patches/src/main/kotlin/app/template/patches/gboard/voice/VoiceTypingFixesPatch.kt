/*
 * Voice typing flag fixes: Rambler battery fix and Smart Dictation S3 fallback / SbG check caching.
 *
 * Flag choices ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * Advanced Voice Typing), licensed under GPLv3. Works on top of PixelBoard's Advanced Voice Typing
 * by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3.
 */
package app.template.patches.gboard.voice

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.literal
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.template.patches.gboard.rambler.ConfigurableFlagGetterFingerprint
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val EXTENSION_CLASS = "Lapp/template/extension/gboard/VoiceTypingFixes;"
private const val APPLY =
    "$EXTENSION_CLASS->apply(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
private const val SELECTION_STUB = "readRamblerSelection"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val CONTEXT = "Landroid/content/Context;"

private const val PIXELBOARD_PACKAGE = "Lcom/akshaykadam/pixelboard/"
private const val PIXELBOARD_STOCK_POLICY =
    "Lcom/akshaykadam/pixelboard/extension/advancedvoice/GboardAdvancedVoice1803StockPolicy;"
private const val PIXELBOARD_FORCE_METHOD = "maybeForceStockFlag"

/** Name the wrapped original method is moved to. */
private const val ORIGINAL_SUFFIX = "MorpheVoiceFixes"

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

/**
 * Moves [method]'s code to a private method named `<name>MorpheVoiceFixes` and gives [method]
 * the new [body], which can call the original. Whatever other patches inserted into [method]
 * moves along, so code in [body] runs after all of it.
 */
private fun MutableClass.wrapMethod(method: MutableMethod, body: String): String {
    val originalName = method.name + ORIGINAL_SUFFIX
    if (methods.any { it.name == originalName }) {
        throw PatchException("$type->${method.name} is already wrapped")
    }
    val isStatic = AccessFlags.STATIC.isSet(method.accessFlags)
    val original = ImmutableMethod(
        type,
        originalName,
        method.parameters,
        method.returnType,
        AccessFlags.PRIVATE.value or (if (isStatic) AccessFlags.STATIC.value else 0),
        method.annotations,
        method.hiddenApiRestrictions,
        method.implementation,
    ).toMutable()
    if (!methods.remove(method) || !methods.add(original)) {
        throw PatchException("Could not move $type->${method.name}")
    }
    addMethod(
        method.name,
        AccessFlags.getAccessFlagsForMethod(method.accessFlags).toList(),
        method.returnType,
        method.parameterTypes.map { it.toString() },
        body,
    )
    return originalName
}

/**
 * Combined with PixelBoard: wrap its Advanced Voice policy
 * `static Object maybeForceStockFlag(String name, Object value)` so our [APPLY] sees the flag
 * name, the value PixelBoard got and the value PixelBoard chose. PixelBoard calls the policy from
 * the flag getters it hooks, so our value is the one Gboard reads.
 */
private fun BytecodePatchContext.hookPixelBoardPolicy(): Boolean {
    val policyClass = mutableClassDefByOrNull(PIXELBOARD_STOCK_POLICY)
    if (policyClass == null) {
        if (classDefByOrNull { it.type.startsWith(PIXELBOARD_PACKAGE) } != null) {
            throw PatchException(
                "PixelBoard patches found, but not its Advanced Voice policy $PIXELBOARD_STOCK_POLICY. " +
                    "This PixelBoard version is not supported by Voice typing fixes.",
            )
        }
        return false
    }
    val force = policyClass.methods.singleOrNull {
        it.name == PIXELBOARD_FORCE_METHOD &&
            AccessFlags.STATIC.isSet(it.accessFlags) &&
            it.returnType == OBJECT &&
            it.parameterTypes.map(CharSequence::toString) == listOf(STRING, OBJECT)
    } ?: throw PatchException("Unexpected PixelBoard policy: no $PIXELBOARD_FORCE_METHOD(String, Object)")

    val original = "${PIXELBOARD_FORCE_METHOD}$ORIGINAL_SUFFIX"
    policyClass.wrapMethod(
        force,
        """
            invoke-static { p0, p1 }, $PIXELBOARD_STOCK_POLICY->$original($STRING$OBJECT)$OBJECT
            move-result-object v0
            invoke-static { p0, p1, v0 }, $APPLY
            move-result-object v0
            return-object v0
        """,
    )
    return true
}

/**
 * Without PixelBoard: wrap the configurable flag getter (omn.g()), after anything other patches
 * such as Enable Rambler inserted into it.
 */
private fun BytecodePatchContext.hookFlagGetter(flagClassType: String) {
    val flagClass = mutableClassDefBy(flagClassType)
    val nameField = flagClass.fields.singleOrNull {
        it.type == STRING && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("Flag class $flagClassType has no unique String name field")
    val getter = flagClass.methods.single {
        it.name == "g" && it.returnType == OBJECT && it.parameterTypes.isEmpty() &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    }
    val original = "g$ORIGINAL_SUFFIX"
    flagClass.wrapMethod(
        getter,
        """
            invoke-direct { p0 }, $flagClassType->$original()$OBJECT
            move-result-object v0
            iget-object v1, p0, $flagClassType->${nameField.name}:$STRING
            invoke-static { v1, v0, v0 }, $APPLY
            move-result-object v0
            return-object v0
        """,
    )
}

@Suppress("unused")
val voiceTypingFixesPatch = bytecodePatch(
    name = "Voice typing fixes",
    description = "Saves battery when Rambler is the dictation type, by keeping the Smart Dictation " +
        "stack that PixelBoard's Advanced Voice Typing turns on at its stock (off) state. " +
        "Standard voice typing can fall back to Google's server recognizer when the language has " +
        "no on-device model, and reuses the on-device model check instead of repeating it on " +
        "every keyboard open. A changed dictation type takes effect after Gboard restarts.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    lateinit var flagClassType: String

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

        flagClassType = ConfigurableFlagGetterFingerprint.originalClassDef.type
    }

    // Hook in finalize, after every patch has executed: PixelBoard's extension classes are merged
    // by then, and wrapping the getter keeps our call after Enable Rambler's hook.
    // PixelBoard hooks the flag getters in its own finalize, which runs after this one, and
    // requires them unmodified; with PixelBoard present we therefore hook its policy instead.
    finalize {
        if (!hookPixelBoardPolicy()) {
            hookFlagGetter(flagClassType)
        }
    }
}
