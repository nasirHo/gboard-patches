/*
 * Rambler auto stop: ends Rambler voice typing after a number of seconds without speech.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardRamblerAutoStopPatch, v5.0.0), licensed under GPLv3. The number of seconds is a patch
 * option instead of a setting.
 */
package app.template.patches.gboard.rambler

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.intOption
import app.template.patches.gboard.shared.addGuardedMethod
import app.template.patches.gboard.shared.requireInstanceField
import app.template.patches.gboard.shared.requireMethod
import app.template.patches.gboard.shared.requireShape
import app.template.patches.shared.Constants.COMPATIBILITY_GBOARD
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction

private const val RUNTIME = "Lapp/template/extension/gboard/RamblerAutoStop;"
private const val SECONDS_STUB = "configuredSeconds"
private const val OBJECT = "Ljava/lang/Object;"
private const val DURATION = "Lj\$/time/Duration;"

/** VoiceInputManager\$RecognizerCallback: g() onStartSuccess, e(int) onSpeechLevelUpdate. */
private const val CALLBACK = "Lkrw;"
/** VoiceInputManager: E (Rambler session), m (timeout timer). */
private const val MANAGER = "Lkrx;"
/** TimeOutTaskRunner: d(Duration) sets the length, a() restarts, f is the length. */
private const val TIMER = "Lkto;"

private const val START_HELPER = "morpheRamblerAutoStopStart"
private const val LEVEL_HELPER = "morpheRamblerAutoStopLevel"

// Jason Wu's fingerprints of the stock 18.8.3 bodies (same canonical form).
private const val START_FINGERPRINT = "c501750b84c6c5b554b22da8da6a77a53b50a307d4cdbaedcbd8d972202d2ecc"
private const val LEVEL_FINGERPRINT = "b79ca81c20573bcbf1cd351911513597f132338ef691fdf53b9e65f005368758"
private const val SETTER_FINGERPRINT = "bff9cd6cb32ed28900026e010cd9c6092c57b1561ce248e19af7eab489f62823"

private const val MIN_SECONDS = 1
private const val MAX_SECONDS = 59
private const val DEFAULT_SECONDS = 5

@Suppress("unused")
val ramblerAutoStopPatch = bytecodePatch(
    name = "Rambler auto stop",
    description = "Ends Rambler voice typing after a number of seconds without speech, keeping " +
        "the text. Standard voice typing keeps Gboard's own timeout.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GBOARD)

    extendWith("extensions/extension.mpe")

    val seconds by intOption(
        key = "rambler_auto_stop_seconds",
        default = DEFAULT_SECONDS,
        values = mapOf("3 seconds" to 3, "5 seconds" to 5, "10 seconds" to 10),
        title = "Seconds without speech",
        description = "How long Rambler keeps listening after you stop speaking " +
            "($MIN_SECONDS to $MAX_SECONDS seconds).",
        required = true,
    ) { it != null && it in MIN_SECONDS..MAX_SECONDS }

    execute {
        val chosen = seconds ?: throw PatchException("rambler_auto_stop_seconds is not set")
        if (chosen !in MIN_SECONDS..MAX_SECONDS) {
            throw PatchException("rambler_auto_stop_seconds must be $MIN_SECONDS to $MAX_SECONDS, not $chosen")
        }

        // Everything the code below uses, checked before anything changes.
        val start = requireMethod(CALLBACK, "g", emptyList(), "V", static = false)
        val level = requireMethod(CALLBACK, "e", listOf("I"), "V", static = false)
        val setter = requireMethod(TIMER, "d", listOf(DURATION), "V", static = false)
        requireMethod(TIMER, "a", emptyList(), "V", static = false)
        requireInstanceField(CALLBACK, "a", MANAGER)
        requireInstanceField(MANAGER, "E", "Z")
        requireInstanceField(MANAGER, "m", TIMER)
        requireInstanceField(TIMER, "f", DURATION, allowPrivate = true)
        val callback = mutableClassDefBy(CALLBACK)
        val timer = mutableClassDefBy(TIMER)
        if (callback.fields.count { !AccessFlags.STATIC.isSet(it.accessFlags) } != 1) {
            throw PatchException("Unexpected fields of $CALLBACK")
        }
        requireShape(start, START_FINGERPRINT, "Rambler start callback")
        requireShape(level, LEVEL_FINGERPRINT, "speech level callback")
        requireShape(setter, SETTER_FINGERPRINT, "timeout length setter")

        // RamblerAutoStop.configuredSeconds() -> the chosen value.
        val stub = mutableClassDefBy(RUNTIME).methods.singleOrNull {
            it.name == SECONDS_STUB && it.returnType == "I" && it.parameterTypes.isEmpty() &&
                AccessFlags.STATIC.isSet(it.accessFlags)
        } ?: throw PatchException("RamblerAutoStop has no stub $SECONDS_STUB()I")
        val stubCode = stub.instructions.toList()
        val isStock = stubCode.size == 2 &&
            stubCode[0].opcode == Opcode.CONST_4 &&
            (stubCode[0] as NarrowLiteralInstruction).narrowLiteral == 0 &&
            stubCode[1].opcode == Opcode.RETURN
        if (!isStock) throw PatchException("RamblerAutoStop.$SECONDS_STUB() is not the stock `return 0` stub")
        stub.addInstructions(
            0,
            """
                const/16 v0, $chosen
                return v0
            """,
        )

        // Timer side of the session start: the length field is private, so the timer reads it.
        timer.addGuardedMethod(
            START_HELPER,
            listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
            "V",
            listOf("Z"),
            """
                iget-object v0, p0, $TIMER->f:$DURATION
                invoke-static { p1, v0 }, $RUNTIME->onSessionStart(Z$OBJECT)$OBJECT
                move-result-object v0
                if-eqz v0, :done
                instance-of v1, v0, $DURATION
                if-eqz v1, :done
                check-cast v0, $DURATION
                invoke-virtual { p0, v0 }, $TIMER->d($DURATION)V
                :done
                return-void
                move-exception v0
                return-void
            """,
        )
        callback.addGuardedMethod(
            START_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
            "V",
            emptyList(),
            """
                iget-object v0, p0, $CALLBACK->a:$MANAGER
                if-eqz v0, :done
                iget-object v1, v0, $MANAGER->m:$TIMER
                if-eqz v1, :done
                iget-boolean v0, v0, $MANAGER->E:Z
                invoke-virtual { v1, v0 }, $TIMER->$START_HELPER(Z)V
                :done
                return-void
                move-exception v0
                return-void
            """,
        )
        callback.addGuardedMethod(
            LEVEL_HELPER,
            listOf(AccessFlags.PRIVATE, AccessFlags.FINAL),
            "V",
            listOf("I"),
            """
                iget-object v0, p0, $CALLBACK->a:$MANAGER
                if-eqz v0, :done
                iget-boolean v1, v0, $MANAGER->E:Z
                invoke-static { v1, p1 }, $RUNTIME->onSpeechLevel(ZI)Z
                move-result v1
                if-eqz v1, :done
                iget-object v0, v0, $MANAGER->m:$TIMER
                if-eqz v0, :done
                invoke-virtual { v0 }, $TIMER->a()V
                :done
                return-void
                move-exception v0
                return-void
            """,
        )

        // Index 0 is not a branch target in either body; Gboard's code runs unchanged afterwards.
        start.addInstructions(0, "invoke-direct { p0 }, $CALLBACK->$START_HELPER()V")
        level.addInstructions(0, "invoke-direct { p0, p1 }, $CALLBACK->$LEVEL_HELPER(I)V")
    }
}
