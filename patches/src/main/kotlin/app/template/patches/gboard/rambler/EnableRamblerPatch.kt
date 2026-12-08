/*
 * Enables Gboard's Rambler (agentic dictation) in builds that get no server flags.
 *
 * Approach ported from PixelBoard's flag-getter hook (GboardFlagFamilyComposer) and
 * GboardRambler1803StockPolicy by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard),
 * licensed under GPLv3. Rewritten for morphe-patcher 2.8.2 with structural fingerprinting.
 */
package app.template.patches.gboard.rambler

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.addMethod
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference

private const val EXTENSION_CLASS = "Lapp/template/extension/gboard/RamblerFlagOverrides;"
private const val OVERRIDE = "$EXTENSION_CLASS->override(Ljava/lang/String;Ljava/lang/Object;)Ljava/lang/Object;"
private const val OBJECT = "Ljava/lang/Object;"
private const val STRING = "Ljava/lang/String;"
private const val CONSTANT_FLAG_HELPER = "morpheFlagValue"

/**
 * Value getter of Gboard's configurable flag (omn.g() in 18.8.3):
 * returns the current value, or throws "Invalid flag: <flag>" when none is set.
 */
internal object ConfigurableFlagGetterFingerprint : Fingerprint(
    name = "g",
    returnType = OBJECT,
    parameters = listOf(),
    filters = listOf(string("Invalid flag: ")),
)

private fun ClassDef.nameField(): FieldReference = fields
    .filter { it.type == STRING && !AccessFlags.STATIC.isSet(it.accessFlags) }
    .singleOrNull() ?: throw PatchException("Flag class $type has no unique String name field")

private fun Method.isConstantValueGetter(): Boolean {
    if (name != "g" || returnType != OBJECT || parameterTypes.isNotEmpty()) return false
    val insns = implementation?.instructions?.toList() ?: return false
    return insns.size == 2 && insns[0].opcode == Opcode.IGET_OBJECT && insns[1].opcode == Opcode.RETURN_OBJECT
}

@Suppress("unused")
val enableRamblerPatch = bytecodePatch(
    name = "Enable Rambler",
    description = "Makes Rambler (natural voice typing) selectable in Voice typing settings. " +
        "Gboard turns it on with server flags, which a renamed, re-signed Gboard cannot receive.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    execute {
        // 1. Configurable flags (omn): every Rambler flag is one of these.
        val getter = ConfigurableFlagGetterFingerprint.method
        val flagClass = ConfigurableFlagGetterFingerprint.originalClassDef
        val nameField = flagClass.nameField()
        val insns = getter.instructions
        // ... iget-object vValue, vHolder, <holder>.a:Object ; return-object vValue
        val returnIndex = insns.indexOfFirst { it.opcode == Opcode.RETURN_OBJECT }
        val load = insns.getOrNull(returnIndex - 1)
        if (returnIndex < 1 || load?.opcode != Opcode.IGET_OBJECT) {
            throw PatchException("Unexpected flag getter shape in ${flagClass.type}")
        }
        val valueRegister = (insns[returnIndex] as OneRegisterInstruction).registerA
        val holderRegister = (load as TwoRegisterInstruction).registerB
        val impl = getter.implementation!!
        val thisRegister = impl.registerCount - 1 // ins = 1 (this)
        val nameRegister = (0 until thisRegister).firstOrNull { it != holderRegister && it != valueRegister }
            ?: throw PatchException("No free register in ${flagClass.type}->g()")

        getter.addInstructions(
            returnIndex,
            """
                invoke-static { v$nameRegister, v$valueRegister }, $OVERRIDE
                move-result-object v$valueRegister
            """,
        )
        // Read the name before the value load can overwrite "this".
        getter.addInstruction(returnIndex - 1, "iget-object v$nameRegister, p0, $nameField")

        // 2. Constant flags (ome), the fallback flag type PixelBoard also hooks. Found as the other
        // class implementing the same flag interface whose g() just returns a field.
        val constantClass = classDefByOrNull { def ->
            def.type != flagClass.type &&
                def.interfaces == flagClass.interfaces &&
                def.methods.any { it.isConstantValueGetter() }
        } ?: return@execute
        val mutableConstantClass = mutableClassDefBy(constantClass)
        val constantGetter = mutableConstantClass.methods.first { it.isConstantValueGetter() }
        val valueField = (constantGetter.instructions[0] as ReferenceInstruction).reference as FieldReference
        val constantName = constantClass.nameField()

        // static Object morpheFlagValue(Flag f) { return override(f.name, f.value); }
        mutableConstantClass.addMethod(
            CONSTANT_FLAG_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.STATIC),
            OBJECT,
            listOf(constantClass.type),
            """
                iget-object v0, p0, $constantName
                iget-object v1, p0, $valueField
                invoke-static { v0, v1 }, $OVERRIDE
                move-result-object v0
                return-object v0
            """,
        )
        // g() has a single register (this): delegate to the helper.
        constantGetter.replaceInstruction(
            0,
            "invoke-static { p0 }, ${constantClass.type}->$CONSTANT_FLAG_HELPER(${constantClass.type})$OBJECT",
        )
        constantGetter.addInstruction(1, "move-result-object p0")
    }
}
