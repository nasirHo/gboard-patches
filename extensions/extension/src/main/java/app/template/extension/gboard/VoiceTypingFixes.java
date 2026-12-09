/*
 * Voice typing flag fixes for the re-signed Gboard.
 *
 * The flag choices and their rationale are ported from Jason Wu's Gboard-patches
 * (https://github.com/jasonwu1994/Gboard-patches, GboardAdvancedVoiceStockPolicy and
 * GboardRamblerOfficialSelectionRuntime, 4.6.0 "Rambler battery" fix), licensed under GPLv3.
 * They complement PixelBoard's Advanced Voice Typing policy
 * (GboardAdvancedVoice1803StockPolicy) by Akshay Kadam
 * (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3.
 */
package app.template.extension.gboard;

import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Adjusts the Smart Dictation flags of Gboard's voice typing.
 *
 * <p>PixelBoard's Advanced Voice Typing forces the Smart Dictation (SD) stack flags on. When
 * Rambler is the selected dictation type it records through its own recognizer, so an enabled
 * SD stack only costs battery: it connects the speech recognizer service each time the keyboard
 * opens. While Rambler is selected, those flags therefore keep their stock value. With Standard
 * dictation, PixelBoard's values stay, and S3 fallback is turned on as well.
 *
 * <p>{@link FlagOverrides} calls {@link #apply(String, Object, Object)} after PixelBoard's flag
 * policy or, without PixelBoard, after every configurable flag read.
 */
@SuppressWarnings("unused")
public final class VoiceTypingFixes {
    private static final String TAG = "MorpheVoiceFixes";

    /** Kind of a flag this class adjusts. */
    private static final int NONE = 0;
    /** SD stack flag: stock value while Rambler is selected, otherwise left as is. */
    private static final int SD_STACK = 1;
    /** S3 fallback: stock value while Rambler is selected, otherwise true. */
    private static final int S3_FALLBACK = 2;
    /** SbG availability check caching: always true. */
    private static final int ALWAYS_TRUE = 3;

    /** Rambler selection of this process, read once; null until the first read. */
    private static volatile Boolean ramblerSelected;
    private static final ThreadLocal<Boolean> RESOLVING = new ThreadLocal<>();
    private static final Object LOCK = new Object();

    private VoiceTypingFixes() {
    }

    private static int kindOf(String name) {
        switch (name) {
            // Flags PixelBoard forces on that Jason Wu's patches keep at stock for Rambler.
            case "enable_nga":
            case "enable_advanced_features_in_consolidated_sd_stack":
            case "enable_dictation_feature_split_install":
            case "handle_fallback_inside_sd_stack":
            case "enable_soda_longform_experiment":
                return SD_STACK;
            // Lets Smart Dictation use the S3 (server) recognizer when the on-device one is
            // unavailable for the language, instead of always picking on-device recognition.
            case "enable_s3_as_fallback_in_smart_dictation":
                return S3_FALLBACK;
            // Reuses the on-device recognizer availability result instead of checking again
            // (connecting the speech recognizer service) each time the keyboard opens.
            case "cache_and_coalesce_sbg_availability_checks":
                return ALWAYS_TRUE;
            default:
                return NONE;
        }
    }

    /**
     * Called on flag reads; must stay cheap.
     *
     * @param name    flag name
     * @param stock   value before PixelBoard's Advanced Voice policy (the compiled default
     *                without PixelBoard)
     * @param current value after the other overrides
     * @return the value Gboard sees
     */
    public static Object apply(String name, Object stock, Object current) {
        if (name == null) {
            return current;
        }
        int kind = kindOf(name);
        if (kind == NONE || !(stock instanceof Boolean)) {
            return current;
        }
        switch (kind) {
            case SD_STACK:
                // Not forced (for example without PixelBoard): nothing to undo.
                if (stock.equals(current)) {
                    return current;
                }
                return isRamblerSelected() ? stock : current;
            case S3_FALLBACK:
                return isRamblerSelected() ? stock : Boolean.TRUE;
            default:
                return Boolean.TRUE;
        }
    }

    /**
     * Whether Rambler was the selected dictation type when this process first asked. Kept for the
     * whole process, as in Jason Wu's patches: Gboard builds its dictation stack once, so following
     * a later switch would leave that stack half enabled. Switching the dictation type in Voice
     * typing settings therefore restarts Gboard ({@link DictationTypeRestart}).
     */
    static boolean isRamblerSelected() {
        Boolean latched = ramblerSelected;
        return latched != null ? latched.booleanValue() : resolveRamblerSelected();
    }

    private static boolean resolveRamblerSelected() {
        if (RESOLVING.get() != null) {
            // A flag read while reading the preference; answer without latching.
            return false;
        }
        boolean selected = false;
        Context context = null;
        boolean read = false;
        RESOLVING.set(Boolean.TRUE);
        try {
            context = applicationContext();
            if (context != null) {
                selected = readRamblerSelection(context);
                read = true;
            } else {
                Log.w(TAG, "No application context yet, using Standard dictation flags");
            }
        } catch (Throwable failure) {
            Log.w(TAG, "Could not read the dictation type, using Standard dictation flags", failure);
        } finally {
            RESOLVING.remove();
        }
        boolean latchedNow = false;
        boolean result;
        synchronized (LOCK) {
            if (ramblerSelected == null) {
                ramblerSelected = Boolean.valueOf(selected);
                latchedNow = true;
                Log.i(TAG, "Dictation type for this process: "
                        + (selected ? "Rambler (Smart Dictation flags kept at stock)"
                                : "Standard (S3 fallback on)"));
            }
            result = ramblerSelected.booleanValue();
        }
        if (latchedNow && read) {
            // Restart Gboard when the dictation type is switched in Voice typing settings.
            DictationTypeRestart.watch(context, result);
        }
        return result;
    }

    /**
     * Gboard's own "Dictation type is Rambler" check ({@code enable_jetson} preference). The patch
     * replaces this body with a call to Gboard's method.
     */
    public static boolean readRamblerSelection(Context context) {
        return false;
    }

    private static Context applicationContext() {
        Context context = reflectedContext("android.app.ActivityThread", "currentApplication");
        if (context == null) {
            context = reflectedContext("android.app.AppGlobals", "getInitialApplication");
        }
        return context;
    }

    private static Context reflectedContext(String className, String methodName) {
        try {
            Method method = Class.forName(className).getMethod(methodName);
            Object value = method.invoke(null);
            return value instanceof Context ? (Context) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
