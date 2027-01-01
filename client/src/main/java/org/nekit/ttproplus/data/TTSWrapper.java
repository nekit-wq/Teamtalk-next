package org.nekit.ttproplus.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeech.EngineInfo;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import java.util.ArrayList;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.tts.UtteranceProgressListener;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

public class TTSWrapper {
    private static final String TAG = "bearware";
    public static final String defaultEngineName = "com.google.android.tts";
    private static final AtomicLong sUtteranceCounter = new AtomicLong(0);

    private Context mContext;
    private String mCurrentEngineName;
    private static final String MUTED = "pref_tts_muted";
    private static WeakReference<TTSWrapper> active = new WeakReference<>(null);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SpeechQueue queue = new SpeechQueue();
    private final SharedPreferences preferences;
    private int generation;
    private String speaking;
    private final Runnable timeout = this::stopOverdue;
    private boolean accessibilityStream;
    private volatile boolean mTtsReady;
    private TextToSpeech tts;
    public Boolean useAnnouncements;


    public TTSWrapper(Context context) {
        this(context, defaultEngineName);
    }

    public TTSWrapper(Context context, String engineName) {
        this.useAnnouncements = false;
        this.mCurrentEngineName = engineName;
        this.mTtsReady = false;

        this.mContext = context != null ? context.getApplicationContext() : null;
        preferences = ProfileStore.settings(mContext);
        useAnnouncements = preferences.getBoolean("pref_use_announcements", false);
        accessibilityStream = preferences.getBoolean("pref_a11y_volume", false);
        initEngine(this.mContext, engineName);
    }

    private void initEngine(Context context, String engineName) {
        final int token = ++generation;
        TextToSpeech.OnInitListener listener = status -> main.post(() -> {
            if (generation == token) onTtsInit(status);
        });
        try {
            if (engineName != null && !engineName.isEmpty() && !defaultEngineName.equals(engineName)) {
                this.tts = new TextToSpeech(context, listener, engineName);
            } else {
                this.tts = new TextToSpeech(context, listener);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to instantiate TextToSpeech", e);
            try {
                this.tts = new TextToSpeech(context, listener);
            } catch (Exception ex) {
                Log.e(TAG, "Fallback default TextToSpeech failed", ex);
            }
        }
    }

    private Locale getCurrentAppLocale(Context context) {
        if (context == null) return Locale.getDefault();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return context.getResources().getConfiguration().getLocales().get(0);
        }
        return context.getResources().getConfiguration().locale;
    }

    private void onTtsInit(int status) {
        this.mTtsReady = (status == TextToSpeech.SUCCESS);
        if (this.mTtsReady && this.tts != null) {
            try {
                SharedPreferences prefs = ProfileStore.settings(this.mContext);
                String behavior = prefs.getString("pref_tts_language_behavior", "follow_app");
                if ("follow_app".equals(behavior)) {
                    Locale locale = getCurrentAppLocale(this.mContext);
                    int result = this.tts.setLanguage(locale);
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        Log.w(TAG, "Language " + locale + " is NOT supported or missing data, falling back to default");
                        this.tts.setLanguage(Locale.getDefault());
                    } else {
                        Log.d(TAG, "TTS initialized for language: " + locale);
                    }
                } else {
                    Log.d(TAG, "TTS initialized using system default language (behavior: " + behavior + ")");
                }
            } catch (Exception e) {
                Log.e(TAG, "Error configuring TTS locale", e);
            }

            setAccessibilityStream(accessibilityStream);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { main.post(() -> finish(id)); }
                @Override public void onError(String id) { onDone(id); }
                @Override public void onStop(String id, boolean interrupted) { onDone(id); }
            });
            drain();
        } else {
            releaseEngine();
        }
    }

    public void setLanguage(Locale locale) {
        if (this.tts != null && locale != null) {
            try {
                int result = this.tts.setLanguage(locale);
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w(TAG, "Language " + locale + " is NOT supported or missing data during update");
                } else {
                    Log.d(TAG, "TTS updated to language: " + locale);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error setting TTS language", e);
            }
        }
    }

    public void shutdown() {
        if (active.get() == this) active.clear();
        queue.clear();
        releaseEngine();
    }

    private void releaseEngine() {
        ++generation;
        speaking = null;
        main.removeCallbacks(timeout);
        if (this.tts != null) {
            try {
                this.tts.stop();
                this.tts.shutdown();
            } catch (Exception e) {
                Log.e(TAG, "Error shutting down TTS", e);
            }
            this.tts = null;
        }
        this.mTtsReady = false;
    }

    public void setAccessibilityStream(boolean bEnable) {
        accessibilityStream = bEnable;
        if (this.tts == null) {
            return;
        }
        try {
            this.tts.setAudioAttributes(new AudioAttributes.Builder()
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .setUsage(bEnable ? AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY : AudioAttributes.USAGE_MEDIA)
                .build());
        } catch (Exception e) {
            Log.e(TAG, "Failed to set TTS audio attributes", e);
        }
    }

    public static TTSWrapper currentSpeaker() { return active.get(); }

    public void activate() {
        TTSWrapper previous = active.get();
        if (previous != null && previous != this) previous.clearSpeech();
        active = new WeakReference<>(this);
    }

    public boolean isMuted() {
        return preferences.getBoolean(MUTED, false);
    }

    public void setMuted(boolean muted) {
        preferences.edit().putBoolean(MUTED, muted).apply();
        if (muted) clearSpeech();
    }

    public void clearSpeech() {
        queue.clear();
        stopOverdue();
    }

    private void stopOverdue() {
        if (speaking == null) return;
        String id = speaking;
        try {
            tts.stop();
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot stop speech", e);
        }
        finish(id);
    }

    private void finish(String id) {
        if (id == null || !id.equals(speaking)) return;
        main.removeCallbacks(timeout);
        speaking = null;
        drain();
    }

    public boolean changed(String key, String state) {
        return active.get() == this && !isMuted()
            && queue.changed(key, state, SystemClock.elapsedRealtime());
    }

    public void speak(String text) {
        speak(null, text);
    }

    public void speak(String key, String text) {
        org.nekit.ttproplus.backend.TeamTalkService service =
                org.nekit.ttproplus.backend.TeamTalkService.getInstance();
        if (service != null && text != null && !text.trim().isEmpty()) text = service.foregroundSpeech(text);
        speakNamed(key, text);
    }

    public void speakNamed(String key, String text) {
        if (active.get() != this || isMuted() || text == null || text.trim().isEmpty()) return;
        if (Boolean.TRUE.equals(useAnnouncements)) {
            AccessibilityManager manager = (AccessibilityManager) mContext.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (manager != null && manager.isEnabled()) {
                AccessibilityEvent event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_ANNOUNCEMENT);
                event.getText().add(text);
                manager.sendAccessibilityEvent(event);
                return;
            }
        }
        queue.add(key, text, SystemClock.elapsedRealtime());
        if (tts == null) initEngine(mContext, mCurrentEngineName);
        drain();
    }

    private void drain() {
        if (active.get() != this || isMuted() || !mTtsReady || speaking != null) return;
        String text = queue.poll(SystemClock.elapsedRealtime());
        if (text == null) return;
        speaking = "tt_" + sUtteranceCounter.incrementAndGet();
        try {
            if (tts.speak(text, TextToSpeech.QUEUE_ADD, null, speaking) == TextToSpeech.SUCCESS) {
                main.postDelayed(timeout, 10000L + 200L * text.length());
                return;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Speech failed", e);
        }
        // Never replay a rejected utterance in a reinitialization loop.
        releaseEngine();
        initEngine(mContext, mCurrentEngineName);
    }

    public List<EngineInfo> getEngines() {
        if (this.tts == null) return new ArrayList<>();
        try {
            return this.tts.getEngines();
        } catch (Exception e) {
            Log.e(TAG, "Failed to get engines", e);
            return new ArrayList<>();
        }
    }

    public void reinitialize(Context context, String engineName) {
        queue.clear();
        releaseEngine();
        this.mContext = context != null ? context.getApplicationContext() : null;
        this.mCurrentEngineName = engineName;
        initEngine(this.mContext, engineName);
    }

    public TTSWrapper switchEngine(String engineName) {
        if (engineName != null && engineName.equals(this.mCurrentEngineName)) {
            return this;
        }
        reinitialize(this.mContext, engineName);
        return this;
    }
}
