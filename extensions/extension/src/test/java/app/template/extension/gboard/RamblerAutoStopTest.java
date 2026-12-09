/*
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardRamblerAutoStopFailureBoundaryTest, v5.0.0), licensed under GPLv3.
 */
package app.template.extension.gboard;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;

public final class RamblerAutoStopTest {
    private static final Length LIMIT = Length.ofSeconds(300L);

    @Before
    public void setUp() {
        RamblerAutoStop.resetForTests();
    }

    @After
    public void tearDown() {
        RamblerAutoStop.resetForTests();
    }

    @Test
    public void unpatchedStubKeepsTheFeatureOff() {
        Assert.assertEquals(RamblerAutoStop.OFF, RamblerAutoStop.seconds());
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, LIMIT));
        Assert.assertFalse(RamblerAutoStop.onSpeechLevel(true, 100));
    }

    @Test
    public void onlyRamblerSessionsAreShortened() {
        Assert.assertNull(RamblerAutoStop.onSessionStart(false, 5, LIMIT));
        Object shortened = RamblerAutoStop.onSessionStart(true, 5, LIMIT);
        Assert.assertEquals(Length.ofSeconds(5L), shortened);
        Assert.assertEquals(5, RamblerAutoStop.armedSeconds());
        Assert.assertTrue(RamblerAutoStop.onSpeechLevel(true, 100));
        Assert.assertFalse("standard sessions never restart the timer",
                RamblerAutoStop.onSpeechLevel(false, 100));
        Assert.assertSame("the next standard session gets the keyboard's length back", LIMIT,
                RamblerAutoStop.onSessionStart(false, 0, shortened));
        Assert.assertEquals(0, RamblerAutoStop.armedSeconds());
    }

    @Test
    public void quietLevelsAndRapidSpeechDoNotRestart() {
        long[] now = {10_000L};
        RamblerAutoStop.setClockForTests(() -> now[0]);
        Assert.assertNotNull(RamblerAutoStop.onSessionStart(true, 3, LIMIT));
        Assert.assertFalse(RamblerAutoStop.onSpeechLevel(true, RamblerAutoStop.SPEECH_LEVEL - 1));
        Assert.assertTrue(RamblerAutoStop.onSpeechLevel(true, RamblerAutoStop.SPEECH_LEVEL));
        now[0] += RamblerAutoStop.RESTART_INTERVAL_MS - 1;
        Assert.assertFalse(RamblerAutoStop.onSpeechLevel(true, 100));
        now[0] += 1;
        Assert.assertTrue(RamblerAutoStop.onSpeechLevel(true, 100));
    }

    @Test
    public void speechStopsRestartingNearTheSessionLimit() {
        long[] now = {0L};
        RamblerAutoStop.setClockForTests(() -> now[0]);
        Assert.assertNotNull(RamblerAutoStop.onSessionStart(true, 5, Length.ofSeconds(60L)));
        now[0] = 54_000L;
        Assert.assertTrue(RamblerAutoStop.onSpeechLevel(true, 100));
        now[0] = 55_000L;
        Assert.assertFalse(RamblerAutoStop.onSpeechLevel(true, 100));
    }

    @Test
    public void lengthChangedByGboardIsLeftAlone() {
        Object shortened = RamblerAutoStop.onSessionStart(true, 5, LIMIT);
        Assert.assertNotNull(shortened);
        Length gboards = Length.ofSeconds(120L);
        Assert.assertNull("Gboard's new length is its own again",
                RamblerAutoStop.onSessionStart(false, 0, gboards));
    }

    @Test
    public void failingChecksNeverRestartTheTimer() {
        Assert.assertNotNull(RamblerAutoStop.onSessionStart(true, 3, LIMIT));
        RamblerAutoStop.setClockForTests(() -> {
            throw new LinkageError("clock unavailable");
        });
        Assert.assertFalse(RamblerAutoStop.onSpeechLevel(true, 100));
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, LIMIT));
        Assert.assertEquals("a failed session start still disarms the previous session",
                0, RamblerAutoStop.armedSeconds());
    }

    @Test
    public void chosenSilenceNeverExtendsPastTheSessionLimit() {
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, 30, Length.ofSeconds(10L)));
        Assert.assertEquals(0, RamblerAutoStop.armedSeconds());
    }

    @Test
    public void unknownLengthTypesAreNotChanged() {
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, 3, "300s"));
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, 3, null));
        Assert.assertNull(RamblerAutoStop.onSessionStart(true, 3, new Throwing()));
    }

    @Test
    public void worksWithTheJavaDurationClass() {
        Object shortened = RamblerAutoStop.onSessionStart(true, 3, java.time.Duration.ofMinutes(5));
        Assert.assertEquals(java.time.Duration.ofSeconds(3), shortened);
    }

    /** Stands in for the keyboard's duration class. */
    public static final class Length {
        private final long seconds;

        private Length(long seconds) {
            this.seconds = seconds;
        }

        public static Length ofSeconds(long seconds) {
            return new Length(seconds);
        }

        public long toMillis() {
            return seconds * 1000L;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Length && ((Length) other).seconds == seconds;
        }

        @Override
        public int hashCode() {
            return Long.hashCode(seconds);
        }
    }

    /** A length type whose factory fails. */
    public static final class Throwing {
        public static Throwing ofSeconds(long seconds) {
            throw new LinkageError("factory unavailable");
        }
    }
}
