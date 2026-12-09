/*
 * Restarts Gboard after the dictation type changes in Voice typing settings.
 *
 * Ported from Jason Wu's Gboard-patches (https://github.com/jasonwu1994/Gboard-patches,
 * GboardRamblerOfficialSelectionRuntime: restart into the voice settings page, settings close
 * tracking and the settings header lookup), licensed under GPLv3. Instead of wrapping the voice
 * settings selector, which PixelBoard's Advanced Voice Typing by Akshay Kadam
 * (https://github.com/Akshayykadam/PixelBoard, GPLv3) owns, it observes the selection preference.
 */
package app.template.extension.gboard;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.preference.PreferenceManager;
import android.util.Log;

import org.xmlpull.v1.XmlPullParser;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Restarts Gboard once the dictation type (Rambler or Standard) chosen in Voice typing settings
 * differs from the one {@link VoiceTypingFixes} latched for this process, and reopens the Voice
 * typing settings page.
 *
 * <p>Gboard stores the choice in the {@code enable_jetson} preference. A listener on Gboard's
 * preferences (registered once the latch is set) sees every write of it. A restart is requested
 * only when all of these hold:
 * <ul>
 *   <li>the preference had a value before and has one now, and the value changed: the first
 *       write of a missing preference (Gboard's or PixelBoard's default {@code true}) never
 *       counts;</li>
 *   <li>the new value differs from the latched one;</li>
 *   <li>the write comes from Gboard's Voice typing settings page. Gboard notifies the listener
 *       inside the writing call (on the main thread), so the settings page is on the stack. Writes
 *       from the keyboard itself (the Rambler onboarding and promo) do not restart the keyboard
 *       under the user.</li>
 * </ul>
 * A restart is requested at most once per process; the new process latches the stored choice, so
 * it never restarts again for the same value.</p>
 */
public final class DictationTypeRestart {
    private static final String TAG = "MorpheVoiceFixes";

    static final String PREF_KEY = "enable_jetson";
    static final String VOICE_SETTINGS_FRAGMENT =
            "com.google.android.apps.inputmethod.latin.preference.VoiceSettingsFragment";
    private static final String SETTINGS_ACTIVITY =
            "com.google.android.apps.inputmethod.latin.preference.SettingsActivity";
    private static final String ENTER_PREF_HEADER_EXTRA = "ENTER_PREF_HEADER";
    private static final String ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android";
    private static final String[] SETTINGS_HEADER_XML = {"settings", "settings_legacy"};

    /** Delay before reopening settings and restarting; the choice is saved asynchronously. */
    private static final long RELAUNCH_DELAY_MS = 500L;
    /** Delay after the last Gboard activity stopped before restarting. */
    private static final long RESTART_DELAY_MS = 1_000L;

    private static final AtomicBoolean WATCHING = new AtomicBoolean(false);
    private static final AtomicBoolean RESTART_SCHEDULED = new AtomicBoolean(false);

    /** Strong reference: SharedPreferences keeps its listeners only weakly. */
    private static volatile SelectionListener listener;
    private static volatile SharedPreferences preferences;
    private static volatile boolean latched;

    /** Replaced in tests. */
    static volatile Runnable restartAction = DictationTypeRestart::restartIntoVoiceSettings;
    /** Replaced in tests: whether the current call comes from the Voice typing settings page. */
    static volatile CallerCheck callerCheck = DictationTypeRestart::calledFromVoiceSettings;

    interface CallerCheck {
        boolean fromVoiceSettings();
    }

    private DictationTypeRestart() {
    }

    /**
     * Starts watching the dictation type preference once per process. Called by
     * {@link VoiceTypingFixes} right after it latched {@code ramblerSelected}; never throws.
     */
    static void watch(Context context, boolean ramblerSelected) {
        if (context == null || !WATCHING.compareAndSet(false, true)) {
            return;
        }
        try {
            SharedPreferences prefs = gboardPreferences(context);
            if (prefs == null) {
                WATCHING.set(false);
                return;
            }
            latched = ramblerSelected;
            preferences = prefs;
            SelectionListener selectionListener = new SelectionListener(read(prefs));
            listener = selectionListener;
            prefs.registerOnSharedPreferenceChangeListener(selectionListener);
        } catch (Throwable failure) {
            listener = null;
            preferences = null;
            WATCHING.set(false);
            logWarning("Cannot watch the dictation type", failure);
        }
    }

    /**
     * Gboard's preferences (its Preferences class): the default SharedPreferences of the
     * device-protected storage context. The same file name gives the same cached instance, so
     * Gboard's writes reach the listener.
     */
    private static SharedPreferences gboardPreferences(Context context) {
        Context storage = context;
        if (!context.isDeviceProtectedStorage()) {
            Context deviceProtected = context.createDeviceProtectedStorageContext();
            if (deviceProtected != null) {
                storage = deviceProtected;
            }
        }
        return PreferenceManager.getDefaultSharedPreferences(storage);
    }

    /** The stored choice, or null while the preference has no value. */
    private static Boolean read(SharedPreferences prefs) {
        return prefs.contains(PREF_KEY) ? Boolean.valueOf(prefs.getBoolean(PREF_KEY, false)) : null;
    }

    /** Whether a write of the dictation type asks for a restart. */
    static boolean shouldRestart(boolean latchedSelection, Boolean previous, Boolean current,
            boolean fromVoiceSettings) {
        return previous != null && current != null && !previous.equals(current)
                && current.booleanValue() != latchedSelection && fromVoiceSettings;
    }

    /** Handles one observed change; runs the restart action at most once. */
    static void onSelectionChanged(boolean latchedSelection, Boolean previous, Boolean current) {
        if (previous == null || current == null || previous.equals(current)
                || current.booleanValue() == latchedSelection) {
            return;
        }
        if (!shouldRestart(latchedSelection, previous, current, callerCheck.fromVoiceSettings())) {
            logInfo("Dictation type changed outside Voice typing settings; "
                    + "it takes effect after Gboard restarts");
            return;
        }
        if (!RESTART_SCHEDULED.compareAndSet(false, true)) {
            return;
        }
        try {
            logInfo("Dictation type changed to " + (current.booleanValue() ? "Rambler" : "Standard")
                    + "; restarting Gboard");
            restartAction.run();
        } catch (Throwable failure) {
            RESTART_SCHEDULED.set(false);
            logWarning("Cannot restart Gboard for the new dictation type", failure);
        }
    }

    private static boolean calledFromVoiceSettings() {
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String className = frame.getClassName();
            if (className != null && (className.equals(VOICE_SETTINGS_FRAGMENT)
                    || className.startsWith(VOICE_SETTINGS_FRAGMENT + "$"))) {
                return true;
            }
        }
        return false;
    }

    /** Whether the stored choice still differs from the latched one. */
    private static boolean restartStillNeeded() {
        SharedPreferences prefs = preferences;
        if (prefs == null) {
            return false;
        }
        Boolean current = read(prefs);
        return current != null && current.booleanValue() != latched;
    }

    /**
     * Gboard built its dictation stack for the latched choice, so the new one only takes effect
     * in a new process. Reopen the Voice typing settings page (where the switch was made) and
     * restart; the system rebinds the input method. If the user already left settings, or the
     * page cannot be reopened, restart once every Gboard activity has stopped instead, so no open
     * page closes. If the user switches back before that, nothing restarts.
     */
    private static void restartIntoVoiceSettings() {
        Application application = currentApplication();
        if (application == null) {
            throw new IllegalStateException("Application unavailable");
        }
        PendingRestart pending = new PendingRestart(application, new Handler(Looper.getMainLooper()));
        application.registerActivityLifecycleCallbacks(pending.callbacks);
        pending.handler.postDelayed(pending::relaunch, RELAUNCH_DELAY_MS);
    }

    private static final class PendingRestart {
        final Application application;
        final Handler handler;
        final SettingsCloseTracker tracker = new SettingsCloseTracker();
        final Application.ActivityLifecycleCallbacks callbacks;
        private boolean finished;

        PendingRestart(Application application, Handler handler) {
            this.application = application;
            this.handler = handler;
            this.callbacks = createSettingsCloseCallbacks(tracker, handler, this::restartIfAllStopped);
        }

        /** Main thread, shortly after the switch. */
        void relaunch() {
            try {
                if (finished) {
                    return;
                }
                if (!restartStillNeeded()) {
                    cancel();
                    return;
                }
                if (!tracker.allStopped()) {
                    flushPreferences();
                    if (reopenVoiceSettings(application)) {
                        kill();
                    }
                }
                // Otherwise the lifecycle callbacks restart once every activity stopped.
            } catch (Throwable ignored) {
                // Never crash Gboard from a delayed restart callback.
            }
        }

        /** Main thread, a while after the last activity stopped. */
        void restartIfAllStopped() {
            try {
                if (finished || !tracker.allStopped()) {
                    return;
                }
                if (restartStillNeeded()) {
                    flushPreferences();
                    kill();
                } else {
                    cancel();
                }
            } catch (Throwable ignored) {
                // Never crash Gboard from a delayed restart callback.
            }
        }

        private void cancel() {
            finished = true;
            try {
                application.unregisterActivityLifecycleCallbacks(callbacks);
            } catch (Throwable ignored) {
                // Nothing left to undo.
            }
            RESTART_SCHEDULED.set(false);
            logInfo("Dictation type switched back; no restart needed");
        }

        private void kill() {
            finished = true;
            Process.killProcess(Process.myPid());
        }
    }

    /** Waits for the asynchronous write of the choice, so the new process reads it. */
    private static void flushPreferences() {
        try {
            SharedPreferences prefs = preferences;
            if (prefs != null) {
                // Queued after Gboard's apply() and waits for it.
                prefs.edit().commit();
            }
        } catch (Throwable ignored) {
            // The write normally finished long ago.
        }
    }

    static Application.ActivityLifecycleCallbacks createSettingsCloseCallbacks(
            SettingsCloseTracker tracker, Handler handler, Runnable onAllStopped) {
        return new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityStarted(Activity activity) {
                try {
                    tracker.started();
                } catch (Throwable ignored) {
                    // Lifecycle callbacks must never crash Gboard.
                }
            }

            @Override public void onActivityStopped(Activity activity) {
                try {
                    boolean changingConfigurations =
                            activity != null && activity.isChangingConfigurations();
                    if (tracker.stopped(changingConfigurations)) {
                        handler.postDelayed(onAllStopped, RESTART_DELAY_MS);
                    }
                } catch (Throwable ignored) {
                    // Lifecycle callbacks must never crash Gboard.
                }
            }

            @Override public void onActivityCreated(Activity activity, Bundle state) { }
            @Override public void onActivityResumed(Activity activity) { }
            @Override public void onActivityPaused(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        };
    }

    /** Reopens Gboard's settings on the Voice typing page in a fresh task; false when unavailable. */
    private static boolean reopenVoiceSettings(Context context) {
        try {
            int headerKey = voiceSettingsHeaderKey(context);
            if (headerKey == 0) {
                return false;
            }
            // The activity keeps its class name in a renamed package.
            ComponentName settings = new ComponentName(context.getPackageName(), SETTINGS_ACTIVITY);
            // The main settings list goes under the voice page, so Back still leads there.
            Intent main = new Intent().setComponent(settings);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            Intent voice = new Intent().setComponent(settings);
            voice.putExtra(ENTER_PREF_HEADER_EXTRA, headerKey);
            context.startActivities(new Intent[] {main, voice});
            return true;
        } catch (Throwable unavailable) {
            return false;
        }
    }

    /**
     * The settings activity opens a page from the string resource id of its header key
     * ({@code settings_header_unified_ime} in 18.8.3). Read it from the header list, where the
     * voice header is the entry that opens the voice settings fragment. Resources keep Gboard's
     * original package name in a renamed app, so look them up through the app icon's package.
     */
    private static int voiceSettingsHeaderKey(Context context) {
        Resources resources = context.getResources();
        String resourcePackage = context.getPackageName();
        int icon = context.getApplicationInfo().icon;
        if (icon != 0) {
            try {
                resourcePackage = resources.getResourcePackageName(icon);
            } catch (Throwable ignored) {
                // Keep the application package.
            }
        }
        for (String name : SETTINGS_HEADER_XML) {
            int xml = resources.getIdentifier(name, "xml", resourcePackage);
            if (xml == 0) {
                continue;
            }
            XmlResourceParser parser = resources.getXml(xml);
            try {
                int key = findHeaderKey(parser, VOICE_SETTINGS_FRAGMENT);
                if (key != 0) {
                    return key;
                }
            } catch (Throwable ignored) {
                // Try the next header list.
            } finally {
                parser.close();
            }
        }
        return 0;
    }

    static int findHeaderKey(XmlResourceParser parser, String fragmentClass) throws Exception {
        for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT;
                event = parser.next()) {
            if (event == XmlPullParser.START_TAG
                    && fragmentClass.equals(parser.getAttributeValue(ANDROID_NAMESPACE, "fragment"))) {
                return parser.getAttributeResourceValue(ANDROID_NAMESPACE, "key", 0);
            }
        }
        return 0;
    }

    private static Application currentApplication() {
        try {
            Object application = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication").invoke(null);
            return application instanceof Application ? (Application) application : null;
        } catch (Throwable unavailable) {
            return null;
        }
    }

    /** Counts started Gboard activities; the switch happens on the open voice settings page. */
    static final class SettingsCloseTracker {
        private int started = 1;

        synchronized void started() {
            started++;
        }

        /** Returns true when the last started activity stopped for good. */
        synchronized boolean stopped(boolean changingConfigurations) {
            started = Math.max(0, started - 1);
            return started == 0 && !changingConfigurations;
        }

        synchronized boolean allStopped() {
            return started == 0;
        }
    }

    /** Remembers the last value seen, so only a change of an existing choice counts. */
    private static final class SelectionListener
            implements SharedPreferences.OnSharedPreferenceChangeListener {
        private Boolean lastSeen;

        SelectionListener(Boolean initial) {
            lastSeen = initial;
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            try {
                // A null key: the preferences were cleared.
                if (key != null && !PREF_KEY.equals(key)) {
                    return;
                }
                Boolean current = read(prefs);
                Boolean previous;
                synchronized (this) {
                    previous = lastSeen;
                    lastSeen = current;
                }
                onSelectionChanged(latched, previous, current);
            } catch (Throwable failure) {
                logWarning("Dictation type change not handled", failure);
            }
        }
    }

    private static void logInfo(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable notOnDevice) {
            // Host tests run without the Android logger.
        }
    }

    private static void logWarning(String message, Throwable failure) {
        try {
            Log.w(TAG, message, failure);
        } catch (Throwable notOnDevice) {
            // Host tests run without the Android logger.
        }
    }

    static void resetForTests() {
        RESTART_SCHEDULED.set(false);
        WATCHING.set(false);
        listener = null;
        preferences = null;
        latched = false;
        restartAction = DictationTypeRestart::restartIntoVoiceSettings;
        callerCheck = DictationTypeRestart::calledFromVoiceSettings;
    }
}
