package app.template.extension.gboard;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;

import org.junit.Assert;
import org.junit.Test;

public final class FlagContributorsTest {
    @Test
    public void dispatcherChangesNothingWithoutAppliedPatches() {
        // Unpatched stubs: every contributor is off.
        Object current = Boolean.FALSE;
        Assert.assertSame(current, FlagOverrides.apply(
                "enable_use_bluetooth_setting", Boolean.FALSE, current));
        Assert.assertSame(current, FlagOverrides.apply(null, Boolean.FALSE, current));
    }

    @Test
    public void smallFeatureFlagsForceOnlyTheirOwnBooleanFlag() {
        Assert.assertEquals(Boolean.TRUE, SmallFeatureFlags.bluetoothMicrophone(
                "enable_use_bluetooth_setting", Boolean.FALSE, Boolean.FALSE));
        Assert.assertEquals(Boolean.TRUE, SmallFeatureFlags.inlineSuggestions(
                "enable_inline_suggestions_on_client_side", Boolean.FALSE, Boolean.FALSE));
        Assert.assertEquals(Boolean.TRUE, SmallFeatureFlags.closeProactiveSuggestions(
                "enable_close_proactive_suggestions_access_point", Boolean.FALSE, Boolean.FALSE));
        Assert.assertEquals(Boolean.FALSE, SmallFeatureFlags.bluetoothMicrophone(
                "enable_inline_suggestions_on_client_side", Boolean.FALSE, Boolean.FALSE));
        Assert.assertEquals("x", SmallFeatureFlags.bluetoothMicrophone(
                "enable_use_bluetooth_setting", "x", "x"));
    }

    @Test
    public void zhTwIsAddedToTheSupportedLocales() {
        Set<Locale> stock = Collections.singleton(Locale.forLanguageTag("en-US"));
        Set<?> expanded = (Set<?>) ZhTwVoicePunctuation.includeExactZhTwSupportedLocale(stock);
        Assert.assertTrue(expanded.contains(Locale.forLanguageTag("zh-TW")));
        Assert.assertTrue(expanded.contains(Locale.forLanguageTag("en-US")));
        Set<Locale> withZhTw = Collections.singleton(Locale.forLanguageTag("zh-TW"));
        Assert.assertSame(withZhTw, ZhTwVoicePunctuation.includeExactZhTwSupportedLocale(withZhTw));
        Assert.assertNull(ZhTwVoicePunctuation.includeExactZhTwSupportedLocale(null));
    }

    @Test
    public void formatterIsKeptOnOnlyForZhTw() {
        Locale zhTw = Locale.forLanguageTag("zh-TW");
        Assert.assertFalse(ZhTwVoicePunctuation.formatterGate(zhTw, false, true));
        Assert.assertTrue(ZhTwVoicePunctuation.formatterGate(zhTw, true, true));
        Assert.assertFalse(ZhTwVoicePunctuation.formatterGate(zhTw, false, false));
        Assert.assertTrue(ZhTwVoicePunctuation.formatterGate(
                Locale.forLanguageTag("zh-CN"), false, true));
        Assert.assertTrue(ZhTwVoicePunctuation.formatterGate(null, false, true));
    }

    @Test
    public void mddRequestIsClaimedOncePerProcess() {
        ZhTwVoicePunctuation.resetMddRequest();
        Assert.assertTrue(ZhTwVoicePunctuation.claimMddRequest());
        Assert.assertFalse(ZhTwVoicePunctuation.claimMddRequest());
        ZhTwVoicePunctuation.resetMddRequest();
        Assert.assertTrue(ZhTwVoicePunctuation.claimMddRequest());
    }
}
