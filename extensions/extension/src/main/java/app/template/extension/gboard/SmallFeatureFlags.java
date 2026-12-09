/*
 * Single-flag Gboard features for the re-signed Gboard.
 *
 * Flags ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardBluetoothMicrophonePolicy, GboardFeatureFlagsRuntime and
 * GboardCloseProactiveSuggestionsPolicy), licensed under GPLv3.
 */
package app.template.extension.gboard;

/**
 * Features Google enables with a single server flag, which the re-signed Gboard cannot receive.
 * Each one is called by {@link FlagOverrides} only when its patch was applied, and turns its flag
 * on when the stock value is a Boolean.
 */
final class SmallFeatureFlags {
    /** "Use Bluetooth microphone" in Voice typing settings. */
    static final String BLUETOOTH_MICROPHONE = "enable_use_bluetooth_setting";
    /** Smart Compose / inline suggestions in Text correction settings. */
    static final String INLINE_SUGGESTIONS = "enable_inline_suggestions_on_client_side";
    /** Close button on the proactive suggestions row. */
    static final String CLOSE_PROACTIVE_SUGGESTIONS =
            "enable_close_proactive_suggestions_access_point";

    private SmallFeatureFlags() {
    }

    static Object bluetoothMicrophone(String name, Object stock, Object current) {
        return force(BLUETOOTH_MICROPHONE, name, stock, current);
    }

    static Object inlineSuggestions(String name, Object stock, Object current) {
        return force(INLINE_SUGGESTIONS, name, stock, current);
    }

    static Object closeProactiveSuggestions(String name, Object stock, Object current) {
        return force(CLOSE_PROACTIVE_SUGGESTIONS, name, stock, current);
    }

    private static Object force(String flag, String name, Object stock, Object current) {
        return flag.equals(name) && stock instanceof Boolean ? Boolean.TRUE : current;
    }
}
