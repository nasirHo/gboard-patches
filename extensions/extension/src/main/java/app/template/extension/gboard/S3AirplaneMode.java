/*
 * Voice typing (S3 server recognizer) in airplane mode with Wi-Fi.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardS3AirplaneModePolicy, v5.0.0), licensed under GPLv3.
 */
package app.template.extension.gboard;

/**
 * Gboard treats airplane mode as "no network" for its S3 recognizer, even when Wi-Fi is on. This
 * lets S3 through only when Gboard's own network state shows a usable connection; without one the
 * stock answer stands.
 */
@SuppressWarnings("unused")
public final class S3AirplaneMode {
    private S3AirplaneMode() {
    }

    /**
     * @param stockResult      Gboard's answer
     * @param airplaneModeOn   Gboard's airplane mode state
     * @param networkStateName name of Gboard's network state enum constant
     * @return whether S3 may use the network although Gboard said no
     */
    public static boolean shouldOverride(boolean stockResult, boolean airplaneModeOn,
            String networkStateName) {
        if (stockResult || !airplaneModeOn || networkStateName == null) {
            return false;
        }
        return "METERED".equals(networkStateName)
                || "NON_METERED".equals(networkStateName)
                || "PROXIED".equals(networkStateName);
    }
}
