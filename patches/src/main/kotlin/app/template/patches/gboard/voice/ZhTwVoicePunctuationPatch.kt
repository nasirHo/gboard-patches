/*
 * Traditional Chinese (zh-TW) automatic punctuation for Smart Dictation.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardAdvancedVoiceZhTwPatch, v5.0.0), licensed under GPLv3, without its native split readiness
 * hook (Lsye;->a), which PixelBoard's Advanced Voice Typing by Akshay Kadam
 * (https://github.com/Akshayykadam/PixelBoard, GPLv3) already patches on 18.8.3.
 */
package app.template.patches.gboard.voice

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val RUNTIME = "Lapp/template/extension/gboard/ZhTwVoicePunctuation;"
private const val OBJECT = "Ljava/lang/Object;"
private const val LOCALE = "Ljava/util/Locale;"

/** Smart Dictation eligibility checker (keyboardstate/EligibilityChecker). */
private const val ELIGIBILITY = "Lsyv;"
private val ELIGIBILITY_PARAMS = listOf(
    "Landroid/content/Context;", "Llhc;", "Lvet;", "Labso;", "Lucg;", "Lucg;", "Ltip;",
    "Lucg;", "Labso;", "Labso;", "Llhc;", "Labso;", "Labso;", "Lvki;", "Ltfc;", "Ltjc;",
    "Labso;", "Labso;", "Lszj;", "Lsyi;", "Labso;", "Ladci;", "Ljava/util/Set;",
)
private const val ELIGIBILITY_LOGGER =
    "com/google/android/libraries/inputmethod/voice/smartdictation/service/keyboardstate/EligibilityChecker"

/** Smart Dictation MDD data provider (data/mdd/MddDataProvider). */
private const val MDD_PROVIDER = "Lspq;"
private val MDD_PROVIDER_PARAMS = listOf("Landroid/content/Context;", "Lspr;", "Lspl;", "Ladci;")
private const val MDD_PROVIDER_LOGGER =
    "com/google/android/libraries/inputmethod/voice/smartdictation/service/data/mdd/MddDataProvider"
private const val MDD_HELPER = "morpheRequestZhTwMdd"

/** Smart Dictation interactive formatter (formatter/InteractiveFormatter). */
private const val FORMATTER = "Lssm;"
private val FORMATTER_PARAMS = listOf(
    LOCALE, "Letd;", "Ltev;", "I", "Z", "Lssp;", "Ltkn;", "Lvki;", "Ljava/util/concurrent/Executor;",
)
private const val FORMATTER_LOGGER =
    "com/google/android/libraries/inputmethod/voice/smartdictation/service/formatter/InteractiveFormatter"
private const val FORMATTER_HELPER = "morpheZhTwFormatter"

/**
 * Runtime methods of this patch, Jason Wu's and PixelBoard's zh-TW hooks: a constructor calling
 * one of them was already patched by another patch.
 */
private val RUNTIME_METHOD_NAMES = setOf(
    "includeExactZhTwSupportedLocale", "claimMddRequest", "resetMddRequest", "formatterGate",
    "afterMddProviderConstructed", "beforeFormatterConstructed", "seedApplicationContext",
)

private fun ClassDef.hasString(value: String) = methods.any { method ->
    method.implementation?.instructions?.any {
        it.opcode == Opcode.CONST_STRING &&
            ((it as ReferenceInstruction).reference as StringReference).string == value
    } == true
}

private fun BytecodePatchContext.zhTwConstructor(
    type: String,
    parameters: List<String>,
    logger: String,
): MutableMethod {
    val classDef = mutableClassDefByOrNull(type)
        ?: throw PatchException("Class $type not found; this Gboard version is not supported")
    if (!classDef.hasString(logger)) {
        throw PatchException("$type is not $logger; this Gboard version is not supported")
    }
    val constructor = classDef.methods.singleOrNull {
        it.name == "<init>" && it.parameterTypes.map(CharSequence::toString) == parameters
    } ?: throw PatchException("$type has no constructor (${parameters.joinToString("")})")
    val alreadyHooked = constructor.instructions.any { insn ->
        val reference = (insn as? ReferenceInstruction)?.reference as? MethodReference
        reference != null && (reference.name in RUNTIME_METHOD_NAMES ||
            reference.name == MDD_HELPER || reference.name == FORMATTER_HELPER)
    }
    if (alreadyHooked) {
        throw PatchException("$type constructor already has a zh-TW punctuation hook from another patch")
    }
    return constructor
}

private fun BytecodePatchContext.requireField(type: String, name: String, fieldType: String, static: Boolean) {
    val found = classDefByOrNull(type)?.fields?.any {
        it.name == name && it.type == fieldType && AccessFlags.STATIC.isSet(it.accessFlags) == static
    } == true
    if (!found) throw PatchException("Field $type->$name:$fieldType not found")
}

private fun BytecodePatchContext.requireMethod(
    type: String,
    name: String,
    parameters: List<String>,
    returnType: String,
    static: Boolean,
) {
    val found = classDefByOrNull(type)?.methods?.any {
        it.name == name && it.returnType == returnType &&
            it.parameterTypes.map(CharSequence::toString) == parameters &&
            AccessFlags.STATIC.isSet(it.accessFlags) == static
    } == true
    if (!found) throw PatchException("Method $type->$name(${parameters.joinToString("")})$returnType not found")
}

@Suppress("unused")
val zhTwVoicePunctuationPatch = bytecodePatch(
    name = "Traditional Chinese voice punctuation",
    description = "Adds automatic punctuation to Traditional Chinese (zh-TW) voice typing with " +
        "Advanced Voice Typing (Smart Dictation): admits zh-TW to its features, downloads the zh-TW " +
        "punctuation model once per start, and keeps its formatter on for zh-TW.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    execute {
        val eligibility = zhTwConstructor(ELIGIBILITY, ELIGIBILITY_PARAMS, ELIGIBILITY_LOGGER)
        val mddProvider = zhTwConstructor(MDD_PROVIDER, MDD_PROVIDER_PARAMS, MDD_PROVIDER_LOGGER)
        val formatter = zhTwConstructor(FORMATTER, FORMATTER_PARAMS, FORMATTER_LOGGER)

        // Everything the helper bodies below use.
        requireField(MDD_PROVIDER, "d", "Ladci;", static = false)
        requireField("Letd;", "c", "Lesx;", static = false)
        requireField("Lesx;", "a", "Lesx;", static = true)
        requireField("Lesx;", "H", "Z", static = false)
        requireMethod("Lspp;", "<init>", listOf(MDD_PROVIDER, LOCALE, "Lacvx;"), "V", static = false)
        requireMethod("Lacyz;", "t", listOf("Ladci;", "I", "Lacxw;", "I"), "Lycb;", static = true)
        if (classDefByOrNull("Lspp;")?.interfaces?.contains("Lacxw;") != true) {
            throw PatchException("Lspp; does not implement Lacxw;")
        }

        // 1. Eligibility: add zh-TW to the supported locales (the last parameter, a Set).
        eligibility.addInstructions(
            0,
            """
                invoke-static/range { p23 .. p23 }, $RUNTIME->includeExactZhTwSupportedLocale($OBJECT)$OBJECT
                move-result-object p23
                check-cast p23, Ljava/util/Set;
            """,
        )

        // 2. MDD provider: request the zh-TW download once per process, when constructed.
        val mddHelper = mutableClassDefBy(MDD_PROVIDER).addMethod(
            MDD_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
            "V",
            emptyList(),
            """
                invoke-static {}, $RUNTIME->claimMddRequest()Z
                move-result v0
                if-eqz v0, :done
                iget-object v0, p0, $MDD_PROVIDER->d:Ladci;
                if-eqz v0, :reset
                const-string v1, "zh-TW"
                invoke-static { v1 }, $LOCALE->forLanguageTag(Ljava/lang/String;)$LOCALE
                move-result-object v1
                new-instance v2, Lspp;
                const/4 v3, 0x0
                invoke-direct { v2, p0, v1, v3 }, Lspp;-><init>($MDD_PROVIDER${LOCALE}Lacvx;)V
                const/4 v4, 0x3
                invoke-static { v0, v3, v2, v4 }, Lacyz;->t(Ladci;ILacxw;I)Lycb;
                move-result-object v0
                if-eqz v0, :reset
                :done
                return-void
                move-exception v0
                :reset
                invoke-static {}, $RUNTIME->resetMddRequest()V
                return-void
            """,
        )
        // try { iget-object .. if-eqz } catch (Throwable) { reset }: added through the builder,
        // since the method smali above cannot carry a .catch directive.
        val helperCode = mddHelper.implementation
            ?: throw PatchException("$MDD_PROVIDER->$MDD_HELPER has no code")
        val helperInsns = helperCode.instructions
        val tryStart = helperInsns.indexOfFirst { it.opcode == Opcode.IGET_OBJECT }
        val tryEnd = helperInsns.indexOfFirst { it.opcode == Opcode.RETURN_VOID }
        val handler = helperInsns.indexOfFirst { it.opcode == Opcode.MOVE_EXCEPTION }
        if (tryStart < 0 || tryEnd <= tryStart || handler != tryEnd + 1) {
            throw PatchException("Unexpected $MDD_PROVIDER->$MDD_HELPER code")
        }
        helperCode.addCatch(
            "Ljava/lang/Throwable;",
            helperCode.newLabelForIndex(tryStart),
            helperCode.newLabelForIndex(tryEnd),
            helperCode.newLabelForIndex(handler),
        )
        val voidReturns = mddProvider.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_VOID }
            .map { it.index }
        if (voidReturns.isEmpty()) throw PatchException("$MDD_PROVIDER constructor has no return-void")
        voidReturns.asReversed().forEach {
            mddProvider.addInstructions(it, "invoke-direct { p0 }, $MDD_PROVIDER->$MDD_HELPER()V")
        }

        // 3. Formatter: keep it on for zh-TW unless its config disables it.
        mutableClassDefBy(FORMATTER).addMethod(
            FORMATTER_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.STATIC, AccessFlags.FINAL),
            "Z",
            listOf(LOCALE, "Letd;", "Z"),
            """
                if-eqz p1, :stock
                iget-object v0, p1, Letd;->c:Lesx;
                if-nez v0, :config
                sget-object v0, Lesx;->a:Lesx;
                :config
                if-eqz v0, :stock
                iget-boolean v0, v0, Lesx;->H:Z
                invoke-static { p0, v0, p2 }, $RUNTIME->formatterGate(${LOCALE}ZZ)Z
                move-result p2
                :stock
                return p2
            """,
        )
        formatter.addInstructions(
            0,
            """
                invoke-static { p1, p2, p5 }, $FORMATTER->$FORMATTER_HELPER(${LOCALE}Letd;Z)Z
                move-result p5
            """,
        )
    }
}
