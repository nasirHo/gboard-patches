/*
 * Restart cases ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardRamblerOfficialSelectionRuntimeTest, v5.0.0), licensed under GPLv3.
 */
package app.template.extension.gboard;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public final class DictationTypeRestartTest {
    private final AtomicInteger restarts = new AtomicInteger();
    private boolean fromVoiceSettings = true;

    @Before
    public void setUp() {
        DictationTypeRestart.resetForTests();
        DictationTypeRestart.restartAction = restarts::incrementAndGet;
        DictationTypeRestart.callerCheck = () -> fromVoiceSettings;
    }

    @After
    public void tearDown() {
        DictationTypeRestart.resetForTests();
    }

    @Test
    public void switchingAwayFromTheLatchedTypeRestartsOnce() {
        // Latched Rambler; switching to Standard in Voice typing settings.
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.FALSE);
        Assert.assertEquals(1, restarts.get());
        DictationTypeRestart.onSelectionChanged(true, Boolean.FALSE, Boolean.TRUE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.FALSE);
        Assert.assertEquals("a restart is requested once per process", 1, restarts.get());
    }

    @Test
    public void writesOfTheLatchedValueNeverRestart() {
        DictationTypeRestart.onSelectionChanged(true, Boolean.FALSE, Boolean.TRUE);
        DictationTypeRestart.onSelectionChanged(false, Boolean.TRUE, Boolean.FALSE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.TRUE);
        Assert.assertEquals(0, restarts.get());
    }

    @Test
    public void firstWriteOfAMissingPreferenceNeverRestarts() {
        // Gboard or PixelBoard storing the default "Rambler" while the latch says Standard.
        DictationTypeRestart.onSelectionChanged(false, null, Boolean.TRUE);
        // Preferences cleared.
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, null);
        Assert.assertEquals(0, restarts.get());
        Assert.assertFalse(DictationTypeRestart.shouldRestart(false, null, Boolean.TRUE, true));
    }

    @Test
    public void writesOutsideVoiceSettingsNeverRestart() {
        fromVoiceSettings = false;
        DictationTypeRestart.onSelectionChanged(false, Boolean.FALSE, Boolean.TRUE);
        Assert.assertEquals(0, restarts.get());
        fromVoiceSettings = true;
        DictationTypeRestart.onSelectionChanged(false, Boolean.FALSE, Boolean.TRUE);
        Assert.assertEquals(1, restarts.get());
    }

    @Test
    public void failedRestartCanBeRetriedOnTheNextSwitch() {
        AtomicInteger attempts = new AtomicInteger();
        DictationTypeRestart.restartAction = () -> {
            if (attempts.incrementAndGet() == 1) {
                throw new IllegalStateException("no looper");
            }
        };
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.FALSE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.FALSE, Boolean.TRUE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.FALSE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.FALSE, Boolean.TRUE);
        DictationTypeRestart.onSelectionChanged(true, Boolean.TRUE, Boolean.FALSE);
        Assert.assertEquals(2, attempts.get());
    }

    @Test
    public void realCallerCheckIsFalseOutsideTheSettingsPage() {
        DictationTypeRestart.resetForTests();
        DictationTypeRestart.restartAction = restarts::incrementAndGet;
        DictationTypeRestart.onSelectionChanged(false, Boolean.FALSE, Boolean.TRUE);
        Assert.assertEquals(0, restarts.get());
    }

    @Test
    public void restartWaitsUntilEveryActivityStoppedForGood() {
        DictationTypeRestart.SettingsCloseTracker tracker =
                new DictationTypeRestart.SettingsCloseTracker();
        tracker.started(); // a second settings page opened over the voice page
        Assert.assertFalse(tracker.stopped(false));
        Assert.assertFalse(tracker.stopped(true)); // rotation, not leaving
        Assert.assertTrue(tracker.allStopped());
        tracker.started(); // recreated after rotation
        Assert.assertFalse(tracker.allStopped());
        Assert.assertTrue(tracker.stopped(false));
        Assert.assertTrue(tracker.allStopped());
    }

    @Test
    public void settingsCloseCallbacksNeverThrowOnNullDependencies() {
        DictationTypeRestart.SettingsCloseTracker tracker =
                new DictationTypeRestart.SettingsCloseTracker();
        android.app.Application.ActivityLifecycleCallbacks callbacks =
                DictationTypeRestart.createSettingsCloseCallbacks(tracker, null, null);
        callbacks.onActivityStarted(null);
        callbacks.onActivityStopped(null);
        callbacks.onActivityStopped(null);

        android.app.Application.ActivityLifecycleCallbacks brokenCallbacks =
                DictationTypeRestart.createSettingsCloseCallbacks(null, null, null);
        brokenCallbacks.onActivityStarted(null);
        brokenCallbacks.onActivityStopped(null);
    }

    @Test
    public void watchWithoutContextDoesNothing() {
        DictationTypeRestart.watch(null, true);
    }

    @Test
    public void voiceHeaderKeyIsReadFromTheEntryThatOpensTheVoiceFragment() throws Exception {
        String ns = "http://schemas.android.com/apk/res/android";
        String voice = DictationTypeRestart.VOICE_SETTINGS_FRAGMENT;
        String[][] tags = {
                {"PreferenceScreen", null, "0"},
                {"HeaderPreference", "com.example.OtherFragment", "11"},
                {"HeaderPreference", voice, "2132019833"},
                {"HeaderPreference", voice + "Other", "13"},
        };
        int[] index = {0};
        android.content.res.XmlResourceParser parser =
                (android.content.res.XmlResourceParser) java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[] {android.content.res.XmlResourceParser.class},
                        (proxy, method, args) -> {
                            switch (method.getName()) {
                                case "getEventType":
                                    return org.xmlpull.v1.XmlPullParser.START_DOCUMENT;
                                case "next":
                                    return index[0] < tags.length
                                            ? org.xmlpull.v1.XmlPullParser.START_TAG
                                            : org.xmlpull.v1.XmlPullParser.END_DOCUMENT;
                                case "getAttributeValue":
                                    Assert.assertEquals(ns, args[0]);
                                    Assert.assertEquals("fragment", args[1]);
                                    return tags[index[0]++][1];
                                case "getAttributeResourceValue":
                                    Assert.assertEquals("key", args[1]);
                                    return Integer.parseInt(tags[index[0] - 1][2]);
                                default:
                                    throw new UnsupportedOperationException(method.getName());
                            }
                        });
        Assert.assertEquals(2132019833, DictationTypeRestart.findHeaderKey(parser, voice));
    }
}
