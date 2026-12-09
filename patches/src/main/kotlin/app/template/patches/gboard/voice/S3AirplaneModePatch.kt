/*
 * Voice typing (S3 server recognizer) in airplane mode with Wi-Fi.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardS3AirplaneModePatch, v5.0.0), licensed under GPLv3.
 */
package app.template.patches.gboard.voice

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.template.patches.gboard.shared.addGuardedMethod
import app.template.patches.gboard.shared.requireInstanceField
import app.template.patches.gboard.shared.requireMethod
import app.template.patches.gboard.shared.requireShape
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod

private const val RUNTIME = "Lapp/template/extension/gboard/S3AirplaneMode;"
private const val STRING = "Ljava/lang/String;"

/** Owner of the static S3 network check d(boolean). */
private const val S3_CHECK_OWNER = "Ltma;"
/** Network info module: b network state, c airplane mode. */
private const val NETWORK_INFO = "Lrji;"
/** Network state enum (UNKNOWN, NO_CONNECTION, METERED, NON_METERED, CONNECTION_UNKNOWN, PROXIED). */
private const val NETWORK_STATE = "Lrjh;"
/** Module locator: static c() instance, b(Class) module lookup. */
private const val MODULE_LOCATOR = "Lqpm;"
private const val MODULE = "Lqpi;"

private const val STOCK_HELPER = "morpheS3NetworkStock"
private const val OVERRIDE_HELPER = "morpheS3AirplaneOverride"

// Jason Wu's fingerprint of the stock 18.8.3 body (same canonical form).
private const val S3_CHECK_FINGERPRINT = "ff04ec8bf3ce43a1cd533f1d62d282eb8e1898b43301958254cb47d2a697093c"

@Suppress("unused")
val s3AirplaneModePatch = bytecodePatch(
    name = "Voice typing in airplane mode over Wi-Fi",
    description = "Lets voice typing use Google's server recognizer (S3) in airplane mode when " +
        "Wi-Fi is connected. Gboard otherwise treats airplane mode as having no network.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    execute {
        // Everything the code below uses, checked before anything changes.
        val check = requireMethod(S3_CHECK_OWNER, "d", listOf("Z"), "Z", static = true)
        requireShape(check, S3_CHECK_FINGERPRINT, "S3 network check")
        requireInstanceField(NETWORK_INFO, "b", NETWORK_STATE)
        requireInstanceField(NETWORK_INFO, "c", "Z")
        if (classDefBy(NETWORK_STATE).superclass != "Ljava/lang/Enum;") {
            throw PatchException("$NETWORK_STATE is not an enum")
        }
        if (MODULE !in classDefBy(NETWORK_INFO).interfaces) {
            throw PatchException("$NETWORK_INFO is not a Gboard module")
        }
        requireMethod(MODULE_LOCATOR, "c", emptyList(), MODULE_LOCATOR, static = true)
        requireMethod(MODULE_LOCATOR, "b", listOf("Ljava/lang/Class;"), MODULE, static = false)

        val owner = mutableClassDefBy(S3_CHECK_OWNER)
        if (owner.methods.any { it.name == STOCK_HELPER || it.name == OVERRIDE_HELPER }) {
            throw PatchException("$S3_CHECK_OWNER->d is already patched")
        }

        // Move the stock check to a private helper; d(boolean) asks it first.
        val stock = ImmutableMethod(
            S3_CHECK_OWNER,
            STOCK_HELPER,
            check.parameters,
            check.returnType,
            AccessFlags.PRIVATE.value or AccessFlags.STATIC.value,
            check.annotations,
            check.hiddenApiRestrictions,
            check.implementation,
        ).toMutable()
        if (!owner.methods.remove(check) || !owner.methods.add(stock)) {
            throw PatchException("Could not move $S3_CHECK_OWNER->d")
        }

        // Only a stock "no" can become "yes": airplane mode on and a usable network.
        owner.addGuardedMethod(
            OVERRIDE_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.STATIC),
            "Z",
            listOf("Z"),
            """
                if-nez p0, :stock
                invoke-static {}, $MODULE_LOCATOR->c()$MODULE_LOCATOR
                move-result-object v0
                if-eqz v0, :stock
                const-class v1, $NETWORK_INFO
                invoke-virtual { v0, v1 }, $MODULE_LOCATOR->b(Ljava/lang/Class;)$MODULE
                move-result-object v0
                instance-of v1, v0, $NETWORK_INFO
                if-eqz v1, :stock
                check-cast v0, $NETWORK_INFO
                iget-object v1, v0, $NETWORK_INFO->b:$NETWORK_STATE
                if-eqz v1, :stock
                invoke-virtual { v1 }, Ljava/lang/Enum;->name()$STRING
                move-result-object v1
                iget-boolean v0, v0, $NETWORK_INFO->c:Z
                invoke-static { p0, v0, v1 }, $RUNTIME->shouldOverride(ZZ$STRING)Z
                move-result v0
                return v0
                :stock
                return p0
                move-exception v0
                return p0
            """,
        )
        owner.addMethod(
            "d",
            AccessFlags.getAccessFlagsForMethod(check.accessFlags).toList(),
            "Z",
            listOf("Z"),
            """
                invoke-static { p0 }, $S3_CHECK_OWNER->$STOCK_HELPER(Z)Z
                move-result v0
                invoke-static { v0 }, $S3_CHECK_OWNER->$OVERRIDE_HELPER(Z)Z
                move-result v0
                return v0
            """,
        )
    }
}
