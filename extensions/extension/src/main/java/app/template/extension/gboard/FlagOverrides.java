/*
 * Shared flag-override dispatcher for the re-signed Gboard.
 *
 * Runs after PixelBoard's Advanced Voice Typing flag policy (GboardAdvancedVoice1803StockPolicy)
 * by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3. The flag
 * choices of the contributors are ported from Jason Wu's Gboard-patches
 * (https://github.com/jasonwu1994/Gboard-patches), licensed under GPLv3.
 */
package app.template.extension.gboard;

/**
 * Calls the flag overrides of every applied patch, in a fixed order.
 *
 * <p>The patches route Gboard's flag reads through {@link #apply(String, Object, Object)}: after
 * PixelBoard's Advanced Voice policy or, without PixelBoard, after every configurable flag read.
 * Each contributor is off unless its patch was applied: the patch replaces the matching
 * {@code ...Applied()} stub below with {@code return true}.
 *
 * <p>Each contributor gets the flag name, the value before PixelBoard's Advanced Voice policy
 * (the compiled default without PixelBoard) and the value after the contributors before it, and
 * returns the new value. It must stay cheap, and a failure keeps the value it got.
 */
@SuppressWarnings("unused")
public final class FlagOverrides {
    private static final boolean VOICE_TYPING_FIXES = voiceTypingFixesApplied();
    private static final boolean RAMBLER_VOICE_CORRECTIONS = ramblerVoiceCorrectionsApplied();
    private static final boolean BLUETOOTH_MICROPHONE = bluetoothMicrophoneApplied();
    private static final boolean INLINE_SUGGESTIONS = inlineSuggestionsApplied();
    private static final boolean CLOSE_PROACTIVE_SUGGESTIONS = closeProactiveSuggestionsApplied();

    private FlagOverrides() {
    }

    /**
     * Called on every flag read; must stay cheap and must not throw.
     *
     * @param name    flag name
     * @param stock   value before PixelBoard's Advanced Voice policy (the compiled default
     *                without PixelBoard)
     * @param current value after PixelBoard's Advanced Voice policy
     * @return the value Gboard sees
     */
    public static Object apply(String name, Object stock, Object current) {
        if (name == null) {
            return current;
        }
        Object value = current;
        if (VOICE_TYPING_FIXES) {
            try {
                value = VoiceTypingFixes.apply(name, stock, value);
            } catch (Throwable ignored) {
                // Keep the value.
            }
        }
        if (RAMBLER_VOICE_CORRECTIONS) {
            try {
                value = RamblerVoiceCorrections.apply(name, stock, value);
            } catch (Throwable ignored) {
                // Keep the value.
            }
        }
        if (BLUETOOTH_MICROPHONE) {
            try {
                value = SmallFeatureFlags.bluetoothMicrophone(name, stock, value);
            } catch (Throwable ignored) {
                // Keep the value.
            }
        }
        if (INLINE_SUGGESTIONS) {
            try {
                value = SmallFeatureFlags.inlineSuggestions(name, stock, value);
            } catch (Throwable ignored) {
                // Keep the value.
            }
        }
        if (CLOSE_PROACTIVE_SUGGESTIONS) {
            try {
                value = SmallFeatureFlags.closeProactiveSuggestions(name, stock, value);
            } catch (Throwable ignored) {
                // Keep the value.
            }
        }
        return value;
    }

    // Patch-replaced stubs: each returns true once its patch is applied. Keep the bodies
    // `return false` (const/4 v0, 0x0; return v0); the patches check for that shape.

    private static boolean voiceTypingFixesApplied() {
        return false;
    }

    private static boolean ramblerVoiceCorrectionsApplied() {
        return false;
    }

    private static boolean bluetoothMicrophoneApplied() {
        return false;
    }

    private static boolean inlineSuggestionsApplied() {
        return false;
    }

    private static boolean closeProactiveSuggestionsApplied() {
        return false;
    }
}
