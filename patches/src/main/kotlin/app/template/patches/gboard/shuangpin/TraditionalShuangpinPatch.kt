package app.template.patches.gboard.shuangpin

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.util.addMethod
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

private const val EXTENSION_CLASS = "Lapp/template/extension/gboard/TraditionalShuangpinPatch;"

/** Must match TraditionalShuangpinPatch.PREF_KEY in the extension. */
private const val PREF_KEY = "pinyin_scheme_zh_tw"

/** Must match ASSET_DIR in the extension. */
private const val ASSET_DIR = "assets/morphe_zh_tw_shuangpin"
private val SCHEMES = listOf("abc", "flypy", "jiajia", "ms", "ziguang", "ziranma")

/** Name of the helper method added to the zh_TW pinyin processor. */
private const val ACCEPT_KEY_METHOD = "morpheAcceptKey"

private val traditionalShuangpinResourcePatch = resourcePatch {
    execute {
        // Generated double pinyin token dictionaries (tools/hmm-token-dict).
        SCHEMES.forEach { scheme ->
            val name = "zh_tw_shuangpin_${scheme}_token"
            val input = object {}.javaClass.getResourceAsStream("/gboard/shuangpin/$name")
                ?: throw PatchException("Missing bundled dictionary $name")
            val target = get("$ASSET_DIR/$name")
            target.parentFile.mkdirs()
            input.use { inp -> target.outputStream().use { inp.copyTo(it) } }
        }

        // Resource names are obfuscated, so find the preferences by the values of their keys.
        // Read-only lookups parse the files directly: document() writes files back on close.
        fun parse(path: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(get(path))

        val stringNames = HashMap<String, String>()
        parse("res/values/strings.xml").let { doc ->
            val strings = doc.getElementsByTagName("string")
            for (i in 0 until strings.length) {
                val e = strings.item(i) as Element
                stringNames.putIfAbsent(e.textContent, e.getAttribute("name"))
            }
        }
        val cnSchemeKey = "@string/" + (stringNames["pinyin_scheme"]
            ?: throw PatchException("pinyin_scheme key string not found"))
        val twMixedInputKey = "@string/" + (stringNames["chinese_english_mixed_input_zh_tw"]
            ?: throw PatchException("chinese_english_mixed_input_zh_tw key string not found"))

        // Resources are decoded on request; preference screens live in the default xml folder.
        decode("res/xml/*.xml")
        val xmlFiles = get("res/xml").listFiles { f -> f.name.endsWith(".xml") }?.sortedBy { it.name }
            ?.takeIf { it.isNotEmpty() }
            ?: throw PatchException("res/xml not found")

        fun findPreference(key: String): Pair<String, Element>? {
            for (file in xmlFiles) {
                if (!file.readText().contains(key)) continue
                val path = "res/xml/${file.name}"
                val all = parse(path).getElementsByTagName("*")
                for (i in 0 until all.length) {
                    val e = all.item(i) as Element
                    if (e.getAttribute("android:key") == key) return path to (e.cloneNode(false) as Element)
                }
            }
            return null
        }

        // The Simplified pinyin "Pinyin scheme" list: reuse its title, entries and values.
        val (_, cnSchemePreference) = findPreference(cnSchemeKey)
            ?: throw PatchException("Simplified pinyin scheme preference not found")
        val (twSettingsPath, _) = findPreference(twMixedInputKey)
            ?: throw PatchException("Traditional Zhuyin/Pinyin settings not found")

        document(twSettingsPath).use { doc ->
            val all = doc.getElementsByTagName("*")
            var anchor: Element? = null
            for (i in 0 until all.length) {
                val e = all.item(i) as Element
                if (e.getAttribute("android:key") == twMixedInputKey) anchor = e
                if (e.getAttribute("android:key") == PREF_KEY) return@use // Already patched.
            }
            anchor ?: throw PatchException("Mixed input preference not found in $twSettingsPath")

            val list = doc.importNode(cnSchemePreference, false) as Element
            list.setAttribute("android:key", PREF_KEY)
            list.removeAttribute("android:dependency")
            // Default: full pinyin (first entry value of the shared list).
            list.setAttribute("android:defaultValue", "quanpin")
            list.setAttribute("android:persistent", "true")
            anchor.parentNode.insertBefore(list, anchor as Node)
        }
    }
}

@Suppress("unused")
val traditionalShuangpinPatch = bytecodePatch(
    name = "Traditional Chinese double pinyin",
    description = "Adds the Pinyin scheme setting (double pinyin: Microsoft, flyPY, Ziranma, " +
        "Unispim, Pinyin PlusPlus, Intelligent ABC) to the Traditional Chinese pinyin keyboard.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    dependsOn(traditionalShuangpinResourcePatch)

    extendWith("extensions/extension.mpe")

    execute {
        // 1. Swap the token dictionary of the zh_TW pinyin engine setting scheme
        //    (and enroll the double pinyin dictionaries first).
        EnrollSettingSchemeFingerprint.method.apply {
            val pointerField = instructions.first { it.opcode == Opcode.IGET_WIDE }
                .let { (it as ReferenceInstruction).reference as FieldReference }
            addInstructions(
                0,
                """
                    iget-wide v0, p0, $pointerField
                    invoke-static { v0, v1, p1, p2 }, $EXTENSION_CLASS->rewriteSettingScheme(JLjava/lang/String;[B)[B
                    move-result-object p2
                """,
            )
        }

        // 2. Re-enroll the zh_TW engine settings when the scheme preference changes:
        //    register the factory's existing preference listener for our key too.
        ZhuyinEngineFactoryRegisterListenerFingerprint.method.apply {
            val registerIndex = instructions.indexOfLast { instruction ->
                instruction.opcode == Opcode.INVOKE_VIRTUAL &&
                    ((instruction as ReferenceInstruction).reference as MethodReference).let {
                        it.returnType == "V" && it.parameterTypes.size == 2 && it.parameterTypes[1] == "I"
                    }
            }
            val registerCall = getInstruction<FiveRegisterInstruction>(registerIndex)
            val registerByResId = (registerCall as ReferenceInstruction).reference as MethodReference

            // prefs.addListener(listener, int resId) delegates to prefs.addListener(listener, String key).
            val registerByKey = classDefBy(registerByResId.definingClass).methods.first {
                it.name == registerByResId.name && it.parameterTypes.map(CharSequence::toString) ==
                    registerByResId.parameterTypes.map(CharSequence::toString)
            }.implementation!!.instructions.firstNotNullOf { instruction ->
                ((instruction as? ReferenceInstruction)?.reference as? MethodReference)?.takeIf {
                    it.definingClass == registerByResId.definingClass && it.returnType == "V" &&
                        it.parameterTypes.map(CharSequence::toString) ==
                        listOf(registerByResId.parameterTypes[0].toString(), "Ljava/lang/String;")
                }
            }

            val prefs = registerCall.registerC
            val listener = registerCall.registerD
            val free = registerCall.registerE // Resource id, unused after the call.
            if (getInstruction(registerIndex + 1).opcode != Opcode.RETURN_VOID) {
                throw PatchException("Unexpected code after listener registration")
            }
            addInstructions(
                registerIndex + 1,
                """
                    const-string v$free, "$PREF_KEY"
                    invoke-virtual { v$prefs, v$listener, v$free }, $registerByKey
                """,
            )
        }

        // 3. Microsoft / Ziguang double pinyin type ';' as a final, mirror zh_CN pinyin.
        val cnKeyFilter = CnPinyinKeyFilterFingerprint.method
        val cnInstructions = cnKeyFilter.instructions.toList()
        val semicolonIndex = cnInstructions.indexOfFirst {
            it.opcode == Opcode.CONST_STRING && (it as ReferenceInstruction).reference.toString() == ";"
        }
        val isTextKeyIndex = cnInstructions.subList(0, semicolonIndex).indexOfLast { it.opcode == Opcode.INVOKE_STATIC }
        val composingField = cnInstructions.subList(0, isTextKeyIndex).last { it.opcode == Opcode.IGET_BOOLEAN }
            .let { (it as ReferenceInstruction).reference as FieldReference }
        val keyDataField = cnInstructions.subList(0, semicolonIndex).last { it.opcode == Opcode.IGET_OBJECT }
            .let { (it as ReferenceInstruction).reference as FieldReference }

        val twKeyFilter = TwPinyinKeyFilterFingerprint.method
        val isLetter = twKeyFilter.getInstruction<ReferenceInstruction>(0).reference as MethodReference
        val keyDataType = twKeyFilter.parameterTypes[0].toString()
        // Same field, resolved through the zh_TW processor (both inherit it from AbstractHmmDecodeProcessor).
        val twComposingField = "$TW_PINYIN_PROCESSOR_CLASS->${composingField.name}:${composingField.type}"

        // static boolean morpheAcceptKey(PinyinHmmDecodeProcessor, KeyData):
        //     isLetter(key) || (composing && extension.isShuangpinSemicolon(key.data))
        TwPinyinKeyFilterFingerprint.classDef.addMethod(
            ACCEPT_KEY_METHOD,
            listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
            "Z",
            listOf(TW_PINYIN_PROCESSOR_CLASS, keyDataType),
            """
                invoke-static { p1 }, $isLetter
                move-result v0
                if-nez v0, :accept
                iget-boolean v0, p0, $twComposingField
                if-eqz v0, :reject
                iget-object v0, p1, $keyDataField
                invoke-static { v0 }, $EXTENSION_CLASS->isShuangpinSemicolon(Ljava/lang/Object;)Z
                move-result v0
                :reject
                return v0
                :accept
                return v0
            """,
        )
        val acceptKey = "$TW_PINYIN_PROCESSOR_CLASS->$ACCEPT_KEY_METHOD($TW_PINYIN_PROCESSOR_CLASS$keyDataType)Z"

        // n(key): return morpheAcceptKey(this, key)
        twKeyFilter.replaceInstruction(0, "invoke-static { p0, p1 }, $acceptKey")

        // o(event): the letter check that routes keys to the engine.
        TwPinyinHandleEventFingerprint.method.apply {
            val index = instructions.indexOfLast {
                it.opcode == Opcode.INVOKE_STATIC && (it as ReferenceInstruction).reference.toString() == isLetter.toString()
            }
            if (index < 0) throw PatchException("Letter check not found in key handler")
            val keyRegister = getInstruction<FiveRegisterInstruction>(index).registerC
            replaceInstruction(index, "invoke-static { p0, v$keyRegister }, $acceptKey")
        }

        // J(state): keyboard state SHUANGPIN_MS_ZIGUANG swaps in the ';' key on layouts that support it.
        val cnOnState = CnPinyinOnStateFingerprint.method
        val stateFlag = cnOnState.instructions.first { it.opcode == Opcode.CONST_WIDE_HIGH16 }
            .let { (it as WideLiteralInstruction).wideLiteral }
        val setState = cnOnState.instructions.first {
            it.opcode == Opcode.INVOKE_VIRTUAL && ((it as ReferenceInstruction).reference as MethodReference)
                .let { ref -> ref.returnType == "V" && ref.parameterTypes.map(CharSequence::toString) == listOf("J", "Z") }
        }.let { (it as ReferenceInstruction).reference as MethodReference }

        TwPinyinOnStateFingerprint.method.addInstructions(
            1,
            """
                invoke-static { }, $EXTENSION_CLASS->usesSemicolon()Z
                move-result v0
                const-wide/high16 v1, ${"0x%x".format(stateFlag)}L
                invoke-virtual { p0, v1, v2, v0 }, $setState
            """,
        )
    }
}
