/*
 * Rambler voice corrections list flags for the re-signed Gboard.
 *
 * The flag list and values are ported from Jason Wu's Gboard-patches
 * (https://github.com/jasonwu1994/Gboard-patches, GboardRamblerStockPolicy and
 * GboardRamblerVoiceCorrectionsConfig), licensed under GPLv3.
 */
package app.template.extension.gboard;

/**
 * Turns on Rambler's voice corrections list ("Voice corrections" in Rambler settings) and the
 * on-device store that keeps its words. Google enables these with server flags, which the
 * re-signed Gboard cannot receive.
 *
 * <p>{@code show_rambler_dict_settings} is left to PixelBoard or Enable Rambler.
 */
final class RamblerVoiceCorrections {
    /** Switches Rambler settings to the page that holds the voice corrections list. */
    static final String VOICE_CORRECTION_LIST_SETTING = "enable_rambler_voice_correction_list_setting";
    /** Shows "Remember corrected words"; the switch itself stays the user's choice. */
    static final String PERSONAL_DICT_BIASING_TOGGLE = "show_personal_dict_biasing_settings_toggle";
    static final String CLEAR_ALL_CORRECTED_WORDS = "show_clear_all_corrected_words_settings";
    /** Import and export menu on the voice corrections list. */
    static final String VOICE_CORRECTION_LIST_IMPORT_EXPORT =
            "enable_rambler_voice_correction_list_import_export";
    /** Starts the on-device user feature cache that stores the voice corrections list. */
    static final String USER_FEATURE_CACHE = "enable_user_feature_cache";
    /** Cache stores (serialized proto); the list needs MUSE_STATS. */
    static final String USER_FEATURE_CACHE_FEATURES = "enabled_user_feature_cache_features";
    /** Processor params (serialized proto); its MuseStats config sets the list's word limit. */
    static final String INPUT_ACTIONS_PROCESSOR_PARAMS = "input_actions_processor_params";

    private static final BytesMemo FEATURES_MEMO = new BytesMemo();
    private static final BytesMemo PARAMS_MEMO = new BytesMemo();

    private RamblerVoiceCorrections() {
    }

    static Object apply(String name, Object stock, Object current) {
        switch (name) {
            case VOICE_CORRECTION_LIST_SETTING:
            case PERSONAL_DICT_BIASING_TOGGLE:
            case CLEAR_ALL_CORRECTED_WORDS:
            case VOICE_CORRECTION_LIST_IMPORT_EXPORT:
            case USER_FEATURE_CACHE:
                return stock instanceof Boolean ? Boolean.TRUE : current;
            case USER_FEATURE_CACHE_FEATURES:
                return current instanceof byte[]
                        ? FEATURES_MEMO.features((byte[]) current)
                        : current;
            case INPUT_ACTIONS_PROCESSOR_PARAMS:
                return current instanceof byte[]
                        ? PARAMS_MEMO.params((byte[]) current)
                        : current;
            default:
                return current;
        }
    }

    /**
     * Remembers the last rewrite, so repeated reads of the same stored value return the same
     * array instead of parsing and copying it again.
     */
    private static final class BytesMemo {
        private volatile byte[][] last;

        byte[] features(byte[] value) {
            byte[][] pair = last;
            if (pair != null && pair[0] == value) {
                return pair[1];
            }
            byte[] result = RamblerVoiceCorrectionsConfig.withMuseStatsFeature(value);
            last = new byte[][] {value, result};
            return result;
        }

        byte[] params(byte[] value) {
            byte[][] pair = last;
            if (pair != null && pair[0] == value) {
                return pair[1];
            }
            byte[] result = RamblerVoiceCorrectionsConfig.withMuseStatsWordLimit(value);
            last = new byte[][] {value, result};
            return result;
        }
    }
}
