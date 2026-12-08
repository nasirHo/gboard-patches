package app.template.patches.gboard.shuangpin

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val SETTING_MANAGER_CLASS = "Lcom/google/android/apps/inputmethod/libs/hmm/SettingManagerImpl;"
internal const val TW_PINYIN_PROCESSOR_CLASS = "Lcom/google/android/apps/inputmethod/libs/zhuyin/PinyinHmmDecodeProcessor;"
internal const val CN_PINYIN_PROCESSOR_CLASS = "Lcom/google/android/apps/inputmethod/libs/pinyin/AbstractHmmPinyinDecodeProcessor;"

/** SettingManagerImpl.a(String engineId, byte[] scheme): Java wrapper of nativeEnrollSettingScheme. */
internal object EnrollSettingSchemeFingerprint : Fingerprint(
    definingClass = SETTING_MANAGER_CLASS,
    returnType = "Z",
    parameters = listOf("Ljava/lang/String;", "[B"),
    filters = listOf(
        methodCall(definingClass = SETTING_MANAGER_CLASS, name = "nativeEnrollSettingScheme"),
    ),
)

/** Static initializer of ZhuyinHmmEngineFactory (zh_TW engines), used to find the class. */
internal object ZhuyinEngineFactoryClassFingerprint : Fingerprint(
    name = "<clinit>",
    strings = listOf(
        "com/google/android/apps/inputmethod/libs/zhuyin/ZhuyinHmmEngineFactory",
        "zh-hant-t-i0-pinyin",
        "pinyin_setting_scheme",
    ),
)

/**
 * ZhuyinHmmEngineFactory.readPreferences(): calls super, reads the zh_TW Chinese/English
 * mixed input preference and registers its listener with `prefs.addListener(listener, resId)`.
 */
internal object ZhuyinEngineFactoryRegisterListenerFingerprint : Fingerprint(
    classFingerprint = ZhuyinEngineFactoryClassFingerprint,
    returnType = "V",
    parameters = listOf(),
    filters = listOf(
        opcode(Opcode.INVOKE_SUPER),
        opcode(Opcode.IPUT_BOOLEAN),
        opcode(Opcode.IGET_OBJECT),
        opcode(Opcode.INVOKE_VIRTUAL),
        opcode(Opcode.RETURN_VOID),
    ),
    custom = { method, _ ->
        // The listener registration: invoke-virtual {prefs, listener, int}, ...(L...;I)V
        method.implementation?.instructions?.any { instruction ->
            if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@any false
            val ref = (instruction as ReferenceInstruction).reference as MethodReference
            ref.returnType == "V" && ref.parameterTypes.size == 2 &&
                ref.parameterTypes[0].startsWith("L") && ref.parameterTypes[1] == "I"
        } == true
    },
)

/** PinyinHmmDecodeProcessor.n(KeyData): `return isLetter(keyData);` (zh_TW pinyin key filter). */
internal object TwPinyinKeyFilterFingerprint : Fingerprint(
    definingClass = TW_PINYIN_PROCESSOR_CLASS,
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Z",
    parameters = listOf("L"),
    filters = listOf(
        opcode(Opcode.INVOKE_STATIC),
        opcode(Opcode.MOVE_RESULT),
        opcode(Opcode.RETURN),
    ),
    custom = { method, _ -> method.implementation?.instructions?.count() == 3 },
)

/** PinyinHmmDecodeProcessor.o(Event): key handling, routes letters to the engine. */
internal object TwPinyinHandleEventFingerprint : Fingerprint(
    definingClass = TW_PINYIN_PROCESSOR_CLASS,
    returnType = "Z",
    parameters = listOf("L"),
    strings = listOf("SPACE"),
)

/** PinyinHmmDecodeProcessor.J(State): sets keyboard state on activation. */
internal object TwPinyinOnStateFingerprint : Fingerprint(
    definingClass = TW_PINYIN_PROCESSOR_CLASS,
    returnType = "V",
    parameters = listOf("L"),
    strings = listOf("qwerty_with_english_setting_scheme"),
)

/** AbstractHmmPinyinDecodeProcessor.n(KeyData) of zh_CN pinyin: accepts ';' for MS/Ziguang. */
internal object CnPinyinKeyFilterFingerprint : Fingerprint(
    definingClass = CN_PINYIN_PROCESSOR_CLASS,
    returnType = "Z",
    parameters = listOf("L"),
    strings = listOf(";"),
)

/** AbstractHmmPinyinDecodeProcessor.J(State): sets SHUANGPIN_MS_ZIGUANG keyboard state. */
internal object CnPinyinOnStateFingerprint : Fingerprint(
    definingClass = CN_PINYIN_PROCESSOR_CLASS,
    returnType = "V",
    parameters = listOf("L"),
    filters = listOf(
        opcode(Opcode.CONST_WIDE_HIGH16),
        methodCall(returnType = "V", parameters = listOf("J", "Z")),
    ),
)
