/*
 * Strict bytecode shape checks, method wrapping and guarded helper methods shared by the patches.
 *
 * structuralFingerprint is ported from Jason Wu's Gboard-patches
 * (https://github.com/jasonwu1994/Gboard-patches, GboardStructuralFingerprint, v5.0.0), licensed
 * under GPLv3; it hashes the same canonical form, so its values match his for the same method.
 */
package app.template.patches.gboard.shared

import app.morphe.patcher.patch.BytecodePatchContext
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Field
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.DualReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FieldOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.InlineIndexInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.VerificationErrorInstruction
import com.android.tools.smali.dexlib2.iface.instruction.VtableIndexInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import java.security.MessageDigest

/**
 * SHA-256 of the method's registers, instructions (opcodes, registers, references, literals,
 * offsets) and try blocks: any change to the code changes it.
 */
internal fun Method.structuralFingerprint(): String {
    val implementation = implementation
        ?: throw PatchException("$definingClass->$name has no code")
    val canonical = buildString {
        append("registers=").append(implementation.registerCount)
        implementation.instructions.forEachIndexed { index, instruction ->
            append('\n').append(index).append(':').append(instruction.opcode.name)
            when (instruction) {
                is RegisterRangeInstruction -> append("|range=")
                    .append(instruction.startRegister).append(',').append(instruction.registerCount)
                is FiveRegisterInstruction -> append("|registers=")
                    .append(instruction.registerCount).append(',')
                    .append(instruction.registerC).append(',').append(instruction.registerD)
                    .append(',').append(instruction.registerE).append(',')
                    .append(instruction.registerF).append(',').append(instruction.registerG)
                is ThreeRegisterInstruction -> append("|registers=")
                    .append(instruction.registerA).append(',').append(instruction.registerB)
                    .append(',').append(instruction.registerC)
                is TwoRegisterInstruction -> append("|registers=")
                    .append(instruction.registerA).append(',').append(instruction.registerB)
                is OneRegisterInstruction -> append("|register=").append(instruction.registerA)
            }
            if (instruction is ReferenceInstruction) {
                append("|reference=").append(instruction.reference)
            }
            if (instruction is DualReferenceInstruction) {
                append("|reference2=").append(instruction.reference2)
            }
            if (instruction is WideLiteralInstruction) {
                append("|literal=").append(instruction.wideLiteral)
            }
            if (instruction is OffsetInstruction) {
                append("|offset=").append(instruction.codeOffset)
            }
            if (instruction is VerificationErrorInstruction) {
                append("|verification=").append(instruction.verificationError)
            }
            if (instruction is FieldOffsetInstruction) {
                append("|fieldOffset=").append(instruction.fieldOffset)
            }
            if (instruction is VtableIndexInstruction) {
                append("|vtableIndex=").append(instruction.vtableIndex)
            }
            if (instruction is InlineIndexInstruction) {
                append("|inlineIndex=").append(instruction.inlineIndex)
            }
            if (instruction is SwitchPayload) {
                append("|switch=")
                instruction.switchElements.forEach { append(it.key).append('@').append(it.offset).append(',') }
            }
            if (instruction is ArrayPayload) {
                append("|array=").append(instruction.elementWidth).append(':')
                instruction.arrayElements.forEach { append(it).append(',') }
            }
        }
        implementation.tryBlocks.forEach { tryBlock ->
            append("\ntry=").append(tryBlock.startCodeAddress).append(',')
                .append(tryBlock.codeUnitCount).append(':')
            tryBlock.exceptionHandlers.forEach { handler ->
                append(handler.exceptionType).append('@').append(handler.handlerCodeAddress).append(',')
            }
        }
    }
    return MessageDigest.getInstance("SHA-256")
        .digest(canonical.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

/** Fails unless [method] still has the code the patch was written for. */
internal fun requireShape(method: Method, expected: String, role: String) {
    val actual = method.structuralFingerprint()
    if (actual != expected) {
        throw PatchException(
            "Unexpected code in $role ${method.definingClass}->${method.name} (fingerprint $actual); " +
                "this Gboard version is not supported or another patch changed it",
        )
    }
}

private fun Int.has(flag: AccessFlags) = this and flag.value != 0

/** The method [type]->[name]([parameters])[returnType]; [static] and not private unless allowed. */
internal fun BytecodePatchContext.requireMethod(
    type: String,
    name: String,
    parameters: List<String>,
    returnType: String,
    static: Boolean,
    allowPrivate: Boolean = false,
): MutableMethod {
    val classDef = mutableClassDefByOrNull(type)
        ?: throw PatchException("Class $type not found; this Gboard version is not supported")
    val method = classDef.methods.singleOrNull {
        it.name == name && it.returnType == returnType &&
            it.parameterTypes.map(CharSequence::toString) == parameters
    } ?: throw PatchException("Method $type->$name(${parameters.joinToString("")})$returnType not found")
    if (method.accessFlags.has(AccessFlags.STATIC) != static ||
        (!allowPrivate && method.accessFlags.has(AccessFlags.PRIVATE))
    ) {
        throw PatchException("Unexpected access flags of $type->$name")
    }
    return method
}

/** The instance field [type]->[name]:[fieldType]; not private unless allowed. */
internal fun BytecodePatchContext.requireInstanceField(
    type: String,
    name: String,
    fieldType: String,
    allowPrivate: Boolean = false,
): Field {
    val field = classDefByOrNull(type)?.fields?.singleOrNull { it.name == name && it.type == fieldType }
        ?: throw PatchException("Field $type->$name:$fieldType not found")
    if (field.accessFlags.has(AccessFlags.STATIC) ||
        (!allowPrivate && field.accessFlags.has(AccessFlags.PRIVATE))
    ) {
        throw PatchException("Unexpected access flags of $type->$name")
    }
    return field
}

private val NO_FALLTHROUGH = setOf(
    Opcode.RETURN, Opcode.RETURN_VOID, Opcode.RETURN_OBJECT, Opcode.RETURN_WIDE,
    Opcode.GOTO, Opcode.GOTO_16, Opcode.GOTO_32, Opcode.THROW,
)

/**
 * Adds a method whose [smali] body ends with a single `move-exception` handler: everything before
 * the handler is wrapped in `try { } catch (Throwable)`. The catch is added through the method
 * builder, because method smali cannot carry a `.catch` directive.
 */
internal fun MutableClass.addGuardedMethod(
    name: String,
    accessFlags: List<AccessFlags>,
    returnType: String,
    parameters: List<String>,
    smali: String,
): MutableMethod {
    if (methods.any { it.name == name }) {
        throw PatchException("$type->$name already exists; was this patch applied twice?")
    }
    val method = addMethod(name, accessFlags, returnType, parameters, smali)
    val code = method.implementation ?: throw PatchException("$type->$name has no code")
    val instructions = code.instructions
    val handlers = instructions.withIndex().filter { it.value.opcode == Opcode.MOVE_EXCEPTION }
    val handler = handlers.singleOrNull()?.index
    if (handler == null || handler == 0 || instructions[handler - 1].opcode !in NO_FALLTHROUGH) {
        throw PatchException("Unexpected code of $type->$name")
    }
    method.addThrowableCatch(0, handler, handler)
    return method
}

/**
 * Catches every Throwable thrown by instructions [start] (inclusive) to [end] (exclusive) of
 * [this] at instruction [handler]. Method smali cannot carry a `.catch` directive (morphe's
 * addMethod drops it), so the catch is added through the method builder.
 */
internal fun MutableMethod.addThrowableCatch(start: Int, end: Int, handler: Int) {
    val code = implementation ?: throw PatchException("$definingClass->$name has no code")
    val size = code.instructions.size
    if (start < 0 || end <= start || end > size || handler !in 0 until size ||
        code.instructions[handler].opcode != Opcode.MOVE_EXCEPTION
    ) {
        throw PatchException("Bad catch range of $definingClass->$name")
    }
    code.addCatch(
        "Ljava/lang/Throwable;",
        code.newLabelForIndex(start),
        code.newLabelForIndex(end),
        code.newLabelForIndex(handler),
    )
}

/**
 * Moves [method]'s code to a new private method named `<name>[originalSuffix]` in the same class
 * and gives [method] the new [body], which can call the original. Whatever other patches inserted
 * into [method] moves along, so code in [body] runs after all of it. Returns the wrapper, which
 * keeps [method]'s name, signature and access flags.
 */
internal fun MutableClass.wrapMethod(
    method: MutableMethod,
    originalSuffix: String,
    body: String,
): MutableMethod {
    val originalName = method.name + originalSuffix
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
    return addMethod(
        method.name,
        AccessFlags.getAccessFlagsForMethod(method.accessFlags).toList(),
        method.returnType,
        method.parameterTypes.map { it.toString() },
        body,
    )
}
