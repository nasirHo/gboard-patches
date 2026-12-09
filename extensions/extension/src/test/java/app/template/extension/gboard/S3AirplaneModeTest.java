/*
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardS3AirplaneModePolicyTest, v5.0.0), licensed under GPLv3.
 */
package app.template.extension.gboard;

import org.junit.Assert;
import org.junit.Test;

public final class S3AirplaneModeTest {
    @Test
    public void overridesOnlyInAirplaneModeWithAUsableNetwork() {
        for (String usable : new String[] {"METERED", "NON_METERED", "PROXIED"}) {
            Assert.assertTrue(usable, S3AirplaneMode.shouldOverride(false, true, usable));
        }
        for (String unusable : new String[] {
                "UNKNOWN", "NO_CONNECTION", "CONNECTION_UNKNOWN", "", "OTHER", null
        }) {
            Assert.assertFalse(String.valueOf(unusable),
                    S3AirplaneMode.shouldOverride(false, true, unusable));
        }
        Assert.assertFalse("not in airplane mode",
                S3AirplaneMode.shouldOverride(false, false, "NON_METERED"));
        Assert.assertFalse("stock already allowed S3",
                S3AirplaneMode.shouldOverride(true, true, "NON_METERED"));
    }
}
