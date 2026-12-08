/*
 * Startup signing-certificate allowance for the renamed Gboard.
 *
 * Approach ported from PixelBoard's GboardPackageRenameLocalSignerPatch
 * by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3.
 * Rewritten for morphe-patcher 2.8.2 with string-anchored fingerprinting.
 */
package app.template.patches.gboard.packagename

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.BuilderOffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/** Default: SHA-256 of the certificate in gboard-morphe.keystore. */
internal const val DEFAULT_SIGNING_CERTIFICATE_SHA256 =
    "0B4330FF6223962B5B8EEAF0C72A0A505AE619AC959D09DEED4F9C3762A3B835"

private val SHA256_REGEX = Regex("^[0-9A-Fa-f]{64}$")

internal fun isValidSigningCertificateSha256(value: String?) =
    value.isNullOrBlank() || SHA256_REGEX.matches(value.trim())

private const val UNRECOGNIZED_CERTIFICATES_MESSAGE = "APK is signed by unrecognized certificates: "
private const val GET_PACKAGE_NAME = "Landroid/content/Context;->getPackageName()Ljava/lang/String;"

/**
 * Gboard's startup task: verifies the app's own signing certificate against Google's and
 * throws "APK is signed by unrecognized certificates: <sha256>" otherwise.
 */
internal object StartupSigningCheckFingerprint : Fingerprint(
    name = "run",
    returnType = "V",
    parameters = listOf(),
    filters = listOf(string(UNRECOGNIZED_CERTIFICATES_MESSAGE)),
)

/**
 * Keeps the stock certificate check and its rejection, and only adds an allowance on the
 * rejection path: the renamed package is accepted when its signing certificate SHA-256 equals
 * [signingCertificateSha256] (or unconditionally when that is blank).
 */
internal fun localSigningCertificatePatch(
    packageName: () -> String,
    signingCertificateSha256: () -> String?,
) = bytecodePatch(
    description = "Trusts the configured signing certificate in Gboard's startup self-check.",
) {
    execute {
        val newPackage = packageName()
        val digest = signingCertificateSha256()?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (digest != null && !SHA256_REGEX.matches(digest)) {
            throw PatchException("Signing certificate SHA-256 must be 64 hex characters: $digest")
        }

        val method = StartupSigningCheckFingerprint.method
        val instructions = method.instructions

        // invoke-virtual {ctx}, getPackageName ; move-result-object vX ;
        // invoke-static {ctx, vX}, <verifier>->a(Context, String)Z ; move-result vY ; if-nez vY, :accept
        val checkIndex = instructions.indices.singleOrNull { i ->
            val call = instructions[i]
            if (call.opcode != Opcode.INVOKE_STATIC) return@singleOrNull false
            val ref = (call as ReferenceInstruction).reference as MethodReference
            ref.name == "a" && ref.returnType == "Z" &&
                ref.parameterTypes.map { it.toString() } == listOf("Landroid/content/Context;", "Ljava/lang/String;") &&
                instructions.getOrNull(i - 1)?.opcode == Opcode.MOVE_RESULT_OBJECT &&
                instructions.getOrNull(i - 2)?.let {
                    it.opcode == Opcode.INVOKE_VIRTUAL &&
                        ((it as ReferenceInstruction).reference as MethodReference).toString() == GET_PACKAGE_NAME
                } == true &&
                instructions.getOrNull(i + 1)?.opcode == Opcode.MOVE_RESULT &&
                instructions.getOrNull(i + 2)?.opcode == Opcode.IF_NEZ
        } ?: throw PatchException("Could not find Gboard's own signing certificate check")

        val check = instructions[checkIndex] as FiveRegisterInstruction
        val verifier = ((check as ReferenceInstruction).reference as MethodReference).definingClass
        val contextRegister = check.registerC
        val resultRegister = (instructions[checkIndex + 1] as OneRegisterInstruction).registerA
        val branch = instructions[checkIndex + 2] as BuilderOffsetInstruction
        if ((branch as OneRegisterInstruction).registerA != resultRegister) {
            throw PatchException("Unexpected branch register in the signing certificate check")
        }
        val accept = branch.target.location.instruction
            ?: throw PatchException("Unresolved accept target in the signing certificate check")
        val rejectIndex = checkIndex + 3
        val reject = instructions[rejectIndex]

        // The stock rejection path itself starts by overwriting registers, so v0/v1 are free
        // there; verify that before using them as scratch registers.
        if (reject.opcode != Opcode.NEW_INSTANCE || (reject as OneRegisterInstruction).registerA != 0) {
            throw PatchException("Unexpected rejection path in the signing certificate check")
        }
        val messageIndex = instructions.indexOfFirst {
            it.opcode == Opcode.CONST_STRING &&
                (it as ReferenceInstruction).reference.toString() == UNRECOGNIZED_CERTIFICATES_MESSAGE
        }
        if (messageIndex <= rejectIndex) throw PatchException("Rejection message not found after the check")
        if (contextRegister in 0..1) throw PatchException("Context unexpectedly lives in a scratch register")

        // Derive the certificate digest getter and the base16 encoder from the stock rejection path:
        //   invoke-static {ctx}, <verifier>->b(Context)[B ; ... sget-object vE, <Enc>;->f:<Enc> ;
        //   invoke-virtual {vE, vD}, <Enc>->j([B)String
        val rejectPath = instructions.subList(rejectIndex, messageIndex)
        val digestGetter = rejectPath.firstNotNullOfOrNull { insn ->
            if (insn.opcode != Opcode.INVOKE_STATIC) return@firstNotNullOfOrNull null
            ((insn as ReferenceInstruction).reference as MethodReference).takeIf {
                it.definingClass == verifier && it.returnType == "[B" &&
                    it.parameterTypes.map { p -> p.toString() } == listOf("Landroid/content/Context;")
            }
        } ?: throw PatchException("Certificate digest getter not found")
        val encodeIndex = rejectPath.indexOfFirst { insn ->
            insn.opcode == Opcode.INVOKE_VIRTUAL &&
                ((insn as ReferenceInstruction).reference as MethodReference).let {
                    it.returnType == "Ljava/lang/String;" && it.parameterTypes.map { p -> p.toString() } == listOf("[B")
                }
        }
        if (encodeIndex <= 0) throw PatchException("Certificate digest encoder not found")
        val encodeMethod = (rejectPath[encodeIndex] as ReferenceInstruction).reference as MethodReference
        val encoderField = (rejectPath[encodeIndex - 1] as? ReferenceInstruction)?.reference as? FieldReference
        if (rejectPath[encodeIndex - 1].opcode != Opcode.SGET_OBJECT || encoderField == null ||
            encoderField.type != encodeMethod.definingClass
        ) {
            throw PatchException("Certificate digest encoder instance not found")
        }

        val ctx = "v$contextRegister"
        val packageCheck = """
            const-string v0, "$newPackage"
            invoke-virtual {$ctx}, $GET_PACKAGE_NAME
            move-result-object v1
            invoke-virtual {v0, v1}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
            move-result v0
        """.trimIndent()

        if (digest == null) {
            method.addInstructionsWithLabels(
                rejectIndex,
                """
                    $packageCheck
                    if-nez v0, :stock_acceptance
                """.trimIndent(),
                ExternalLabel("stock_acceptance", accept),
            )
        } else {
            method.addInstructionsWithLabels(
                rejectIndex,
                """
                    $packageCheck
                    if-eqz v0, :stock_rejection
                    invoke-static {$ctx}, $digestGetter
                    move-result-object v0
                    if-eqz v0, :stock_rejection
                    sget-object v1, $encoderField
                    invoke-virtual {v1, v0}, $encodeMethod
                    move-result-object v0
                    const-string v1, "$digest"
                    invoke-virtual {v1, v0}, Ljava/lang/String;->equals(Ljava/lang/Object;)Z
                    move-result v0
                    if-nez v0, :stock_acceptance
                """.trimIndent(),
                ExternalLabel("stock_rejection", reject),
                ExternalLabel("stock_acceptance", accept),
            )
        }
    }
}
