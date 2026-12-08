/*
 * Rambler (agentic dictation) flag overrides for the renamed Gboard.
 *
 * The flag list and values are ported from PixelBoard's GboardRambler1803StockPolicy
 * by Akshay Kadam (https://github.com/Akshayykadam/PixelBoard), licensed under GPLv3.
 */
package app.template.extension.gboard;

import java.util.HashMap;

/**
 * The renamed, re-signed Gboard cannot receive Phenotype (server) flags, so every flag stays at
 * its compiled default and Rambler stays off ({@code enable_agentic_dictation=false}). The patch
 * routes every configurable flag read through {@link #override(String, Object)}, which returns the
 * value a Rambler-enabled stock device receives from the server.
 *
 * Overrides are unconditional, like server flags: whether Rambler or Standard dictation is used is
 * still decided by Gboard's own "Dictation type" preference ({@code enable_jetson}).
 */
@SuppressWarnings("unused")
public final class RamblerFlagOverrides {
    private static final HashMap<String, Object> OVERRIDES = new HashMap<>();

    static {
        // Master switches: availability of Rambler and of its settings ("Dictation type").
        OVERRIDES.put("enable_agentic_dictation", Boolean.TRUE);
        OVERRIDES.put("config_agentic_dictation", Boolean.TRUE);
        // Rambler entry in the keyboard toolbar and its UI behaviour.
        OVERRIDES.put("enable_jetson_in_toolbar", Boolean.TRUE);
        OVERRIDES.put("filter_rambler_contributed_input_view_session", Boolean.TRUE);
        OVERRIDES.put("enable_rambler_al_toolbar_overflow_menu", Boolean.TRUE);
        OVERRIDES.put("enable_hide_rambler_al_idling_state", Boolean.TRUE);
        OVERRIDES.put("rambler_motion_with_gradient_color", Boolean.TRUE);
        OVERRIDES.put("agentic_dictation_spot_light2", Boolean.TRUE);
        OVERRIDES.put("agentic_dictation_new_gi_motion", Boolean.TRUE);
        OVERRIDES.put("show_rambler_dict_settings", Boolean.TRUE);
        // Rambler settings page entries ("Use dictionary words", "Clear all corrected words");
        // not in PixelBoard's policy, enabled to match stock Gboard with server flags.
        OVERRIDES.put("show_personal_dict_biasing_settings_toggle", Boolean.TRUE);
        OVERRIDES.put("show_clear_all_corrected_words_settings", Boolean.TRUE);
        OVERRIDES.put("ad_activation_type", Long.valueOf(2L));
        // Quota: skip the pre-session check that needs server-side state.
        OVERRIDES.put("enable_jetson_s3_quota_experiment_override", Boolean.TRUE);
        OVERRIDES.put("agentic_dictation_disable_pre_session_quota_check", Boolean.TRUE);
        OVERRIDES.put("enable_pcm_audio_caching_for_offline_fallback", Boolean.TRUE);
        // Keep recognition in the selected language (PixelBoard issue #154).
        OVERRIDES.put("agentic_dictation_enable_seamless_fallback", Boolean.FALSE);
        OVERRIDES.put("agentic_dictation_enable_proactive_parallel_asr", Boolean.FALSE);
    }

    private RamblerFlagOverrides() {
    }

    /**
     * Called on every flag read; must stay cheap. Returns the override for {@code name} when it
     * has the same type as the stock value, otherwise the stock value unchanged.
     */
    public static Object override(String name, Object value) {
        if (name == null || value == null) {
            return value;
        }
        Object forced = OVERRIDES.get(name);
        if (forced == null || forced.getClass() != value.getClass()) {
            return value;
        }
        return forced;
    }
}
