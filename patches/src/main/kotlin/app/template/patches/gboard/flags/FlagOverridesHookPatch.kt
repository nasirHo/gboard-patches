/*
 * Shared flag-override hook: one wrap of the flag read path that several patches add their flag
 * overrides to.
 *
 * Works on top of PixelBoard's Advanced Voice Typing flag policy by Akshay Kadam
 * (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3. The flag-family idea follows
 * Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches), licensed under GPLv3.
 */
package app.template.patches.gboard.flags

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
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
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

internal const val FLAG_OVERRIDES_CLASS = "Lapp/template/extension/gboard/FlagOverrides;"
private const val APPLY =
    "$FLAG_OVERRIDES_CLASS->apply(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"

private const val PIXELBOARD_PACKAGE = "Lcom/akshaykadam/pixelboard/"
private const val PIXELBOARD_STOCK_POLICY =
    "Lcom/akshaykadam/pixelboard/extension/advancedvoice/GboardAdvancedVoice1803StockPolicy;"
private const val PIXELBOARD_FORCE_METHOD = "maybeForceStockFlag"

/**
 * Name suffix of the wrapped original method. Kept from the earlier Voice typing fixes hook so a
 * second wrap (by an older copy of these patches) is still detected.
 */
private const val ORIGINAL_SUFFIX = "MorpheVoiceFixes"

/**
 * Contributors of [FLAG_OVERRIDES_CLASS], in the order FlagOverrides.apply calls them. Each one is
 * off unless its patch calls [enableFlagOverride], which makes the matching stub
 * (`static boolean <stub>()`, `return false` in the extension) return true.
 */
internal enum class FlagOverride(val stub: String) {
    VOICE_TYPING_FIXES("voiceTypingFixesApplied"),
    RAMBLER_VOICE_CORRECTIONS("ramblerVoiceCorrectionsApplied"),
    BLUETOOTH_MICROPHONE("bluetoothMicrophoneApplied"),
    INLINE_SUGGESTIONS("inlineSuggestionsApplied"),
    CLOSE_PROACTIVE_SUGGESTIONS("closeProactiveSuggestionsApplied"),
}

/** Turns on [override] in FlagOverrides. Call from the execute block of a patch that depends on [flagOverridesHookPatch]. */
internal fun BytecodePatchContext.enableFlagOverride(override: FlagOverride) {
    val stub = mutableClassDefBy(FLAG_OVERRIDES_CLASS).methods.singleOrNull {
        it.name == override.stub && it.returnType == "Z" && it.parameterTypes.isEmpty() &&
            AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("FlagOverrides has no stub ${override.stub}()Z")
    val insns = stub.instructions.toList()
    val isStock = insns.size == 2 &&
        insns[0].opcode == Opcode.CONST_4 &&
        (insns[0] as NarrowLiteralInstruction).narrowLiteral == 0 &&
        insns[1].opcode == Opcode.RETURN
    if (!isStock) {
        throw PatchException("FlagOverrides.${override.stub}() is not the stock `return false` stub")
    }
    stub.addInstructions(
        0,
        """
            const/4 v0, 0x1
            return v0
        """,
    )
}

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
 * `static Object maybeForceStockFlag(String name, Object value)` so FlagOverrides.apply sees the
 * flag name, the value PixelBoard's policy got and the value it chose. PixelBoard calls the
 * policy from the flag getters it hooks (omn.g() and ome.g()), for every flag type including
 * byte[] proto flags, so our value is the one Gboard reads (after PixelBoard's Rambler and AI
 * writing tools policies, which run after this one and change other flags).
 */
private fun BytecodePatchContext.hookPixelBoardPolicy(): Boolean {
    val policyClass = mutableClassDefByOrNull(PIXELBOARD_STOCK_POLICY)
    if (policyClass == null) {
        if (classDefByOrNull { it.type.startsWith(PIXELBOARD_PACKAGE) } != null) {
            throw PatchException(
                "PixelBoard patches found, but not its Advanced Voice policy $PIXELBOARD_STOCK_POLICY. " +
                    "This PixelBoard version is not supported by the flag overrides of these patches.",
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
 * such as Enable Rambler inserted into it. All flag types, byte[] proto flags included, are read
 * through it.
 */
private fun BytecodePatchContext.hookFlagGetter(flagClassType: String) {
    val flagClass = mutableClassDefBy(flagClassType)
    val nameField = flagClass.fields.singleOrNull {
        it.type == STRING && !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("Flag class $flagClassType has no unique String name field")
    val getter = flagClass.methods.singleOrNull {
        it.name == "g" && it.returnType == OBJECT && it.parameterTypes.isEmpty() &&
            !AccessFlags.STATIC.isSet(it.accessFlags)
    } ?: throw PatchException("Flag class $flagClassType has no unique g()Object getter")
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

/**
 * Hooks the flag read path once and routes it through FlagOverrides.apply. Patches that add flag
 * overrides depend on this patch and call [enableFlagOverride].
 */
internal val flagOverridesHookPatch = bytecodePatch(
    description = "Routes Gboard's flag reads through the flag overrides of the applied patches.",
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    lateinit var flagClassType: String

    execute {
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
