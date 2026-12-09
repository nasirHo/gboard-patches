/*
 * Traditional Chinese (zh-TW) automatic punctuation for Smart Dictation.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardAdvancedVoiceRuntime.includeExactZhTwSupportedLocale / claimMddRequest /
 * resetMddRequest / formatterGate and GboardAdvancedVoicePolicy.maybeEnableExactZhTwFormatter),
 * licensed under GPLv3. Jason Wu's version is behind a settings toggle; here it is always on
 * once the patch is applied.
 */
package app.template.extension.gboard;

import android.util.Log;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lets Smart Dictation punctuate zh-TW: admits zh-TW to the locales with Smart Dictation
 * features, requests the zh-TW punctuation model download once per process, and keeps the
 * interactive formatter on for zh-TW. The patch calls these from Gboard's constructors.
 */
@SuppressWarnings("unused")
public final class ZhTwVoicePunctuation {
    private static final String TAG = "MorpheZhTwPunctuation";
    private static final String ZH_TW = "zh-TW";
    private static final AtomicBoolean MDD_REQUESTED = new AtomicBoolean();

    private ZhTwVoicePunctuation() {
    }

    /** Smart Dictation eligibility: returns the supported locales with zh-TW added. */
    public static Object includeExactZhTwSupportedLocale(Object stockLocales) {
        try {
            if (!(stockLocales instanceof Set<?>)) {
                return stockLocales;
            }
            Locale zhTw = Locale.forLanguageTag(ZH_TW);
            Set<?> stock = (Set<?>) stockLocales;
            if (stock.contains(zhTw)) {
                return stockLocales;
            }
            LinkedHashSet<Object> expanded = new LinkedHashSet<Object>(stock);
            expanded.add(zhTw);
            return expanded;
        } catch (Throwable failure) {
            log("zh-TW locale expansion failed", failure);
            return stockLocales;
        }
    }

    /** True for the first caller in this process: that caller requests the zh-TW MDD download. */
    public static boolean claimMddRequest() {
        return MDD_REQUESTED.compareAndSet(false, true);
    }

    /** The request could not be started; let the next MDD provider try again. */
    public static void resetMddRequest() {
        MDD_REQUESTED.set(false);
    }

    /**
     * Interactive formatter gate.
     *
     * @param locale         dictation locale
     * @param configDisabled the formatter config's own "disabled" bit
     * @param stockDisabled  whether Gboard disables the formatter
     * @return whether the formatter stays disabled
     */
    public static boolean formatterGate(Locale locale, boolean configDisabled, boolean stockDisabled) {
        try {
            if (locale == null
                    || !ZH_TW.equals(locale.toLanguageTag())
                    || configDisabled
                    || !stockDisabled) {
                return stockDisabled;
            }
            return false;
        } catch (Throwable failure) {
            return stockDisabled;
        }
    }

    private static void log(String message, Throwable failure) {
        try {
            Log.w(TAG, message, failure);
        } catch (Throwable ignored) {
            // Logging must not affect Gboard.
        }
    }
}
