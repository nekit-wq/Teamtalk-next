package org.nekit.ttproplus.gui;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.*;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import org.nekit.ttproplus.R;
import org.nekit.ttproplus.data.Preferences;
import org.nekit.ttproplus.data.ProfileStore;

public class WelcomeActivity extends GuidedScreen {
    private static final int[] TITLES = { R.string.welcome_title, R.string.setup_identity,
            R.string.setup_audio, R.string.setup_speech, R.string.setup_permissions, R.string.setup_ready };
    private SharedPreferences prefs;
    private Bundle draft, requested;
    private int page;
    private LinearProgressIndicator progress;
    private EditText nick, status, client;
    private boolean refreshPermissions;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = ProfileStore.settings(this);
        draft = state == null ? new Bundle() : state.getBundle("draft");
        requested = state == null ? new Bundle() : state.getBundle("requested");
        page = state == null ? 0 : state.getInt("page");
        toolbar.setTitle(R.string.setup_title);
        progress = new LinearProgressIndicator(this);
        progress.setMax(TITLES.length);
        progress.setTrackThickness(dp(4));
        progress.setTrackCornerRadius(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(18), 0, dp(18), dp(6));
        root.addView(progress, 1, lp);
        display();
    }

    private void saveFields() {
        if (nick == null) return;
        draft.putString(Preferences.PREF_GENERAL_NICKNAME, nick.getText().toString().trim());
        draft.putString(Preferences.PREF_GENERAL_STATUSMSG, status.getText().toString().trim());
        draft.putString(Preferences.PREF_GENERAL_CLIENTNAME, client.getText().toString().trim());
        nick = status = client = null;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        if (nick != null) {
            draft.putString(Preferences.PREF_GENERAL_NICKNAME, nick.getText().toString());
            draft.putString(Preferences.PREF_GENERAL_STATUSMSG, status.getText().toString());
            draft.putString(Preferences.PREF_GENERAL_CLIENTNAME, client.getText().toString());
        }
        out.putBundle("draft", draft);
        out.putBundle("requested", requested);
        out.putInt("page", page);
        super.onSaveInstanceState(out);
    }

    private String value(String key) { return draft.getString(key, prefs.getString(key, "")); }

    private void complete(boolean save) {
        SharedPreferences.Editor editor = prefs.edit();
        if (save) {
            saveFields();
            for (String key : draft.keySet()) {
                Object value = draft.get(key);
                if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
                else if (value instanceof String) editor.putString(key, (String) value);
            }
        }
        editor.putBoolean(Preferences.PREF_WELCOME_SHOWN, true).apply();
        finish();
    }

    @Override public void onBackPressed() {
        if (page == 0) complete(false);
        else { saveFields(); page--; display(); }
    }

    private LinearLayout group(int label, int icon) {
        LinearLayout card = card(false);
        heading(card, getString(label), icon, false);
        return card;
    }

    private void toggle(LinearLayout card, int label, String key, boolean fallback) {
        MaterialSwitch sw = new MaterialSwitch(this);
        sw.setText(label);
        sw.setTextSize(16);
        sw.setSwitchPadding(dp(14));
        sw.setMinHeight(dp(54));
        sw.setPadding(0, dp(7), 0, dp(7));
        boolean inverted = key.equals("pref_tts_muted");
        sw.setChecked(draft.getBoolean(key, prefs.getBoolean(key, fallback)) != inverted);
        sw.setOnCheckedChangeListener((v, checked) -> draft.putBoolean(key, checked != inverted));
        card.addView(sw, -1, -2);
    }

    private void display() {
        resetPage();
        progress.setProgressCompat(page + 1, true);
        TextView step = text(body, getString(R.string.setup_step, page + 1, TITLES.length), 14, false);
        step.setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
        text(body, getString(TITLES[page]), 27, true);
        ViewCompat.setAccessibilityPaneTitle(body, getString(TITLES[page]));
        LinearLayout c;
        switch (page) {
            case 0:
                text(body, getString(R.string.welcome_description), 16, false);
                c = card(true);
                heading(c, "TeamTalk Next", R.drawable.ic_nav_channels, true);
                text(c, getString(R.string.setup_intro1), 16, false)
                        .setTextColor(color(com.google.android.material.R.attr.colorOnPrimaryContainer));
                text(group(R.string.action_profiles, R.drawable.ic_pref_serverlist), getString(R.string.setup_intro2), 15, false);
                text(group(R.string.setup_speech, R.drawable.ic_pref_tts), getString(R.string.setup_intro3), 15, false);
                break;
            case 1:
                text(body, getString(R.string.setup_identity_hint), 16, false);
                c = group(R.string.profile_title, R.drawable.ic_pref_nickname);
                nick = input(c, R.string.profile_nickname_title, value(Preferences.PREF_GENERAL_NICKNAME));
                status = input(c, R.string.profile_statusmsg_title, value(Preferences.PREF_GENERAL_STATUSMSG));
                client = input(c, R.string.profile_clientname_title, value(Preferences.PREF_GENERAL_CLIENTNAME));
                toggle(c, R.string.welcome_settings_gender_female, Preferences.PREF_GENERAL_GENDER, false);
                break;
            case 2:
                text(body, getString(R.string.setup_audio_hint), 16, false);
                c = group(R.string.setup_sound, R.drawable.ic_pref_soundsystem);
                toggle(c, R.string.mic_auto_fallback, Preferences.PREF_MIC_AUTO_FALLBACK, true);
                toggle(c, R.string.pref_title_speakerphone_checkbox, Preferences.PREF_SOUNDSYSTEM_SPEAKERPHONE, false);
                toggle(c, R.string.pref_title_bluetooth_headset_checkbox, Preferences.PREF_SOUNDSYSTEM_BLUETOOTH_HEADSET, false);
                toggle(c, R.string.pref_title_voice_processing_checkbox, Preferences.PREF_SOUNDSYSTEM_VOICEPROCESSING, false);
                c = group(R.string.setup_connection, R.drawable.ic_pref_connection);
                toggle(c, R.string.pref_title_seamless_reconnect, Preferences.PREF_CONNECTION_SEAMLESS_RECONNECT, true);
                toggle(c, R.string.pref_title_keep_screen_on, "keep_screen_on_checkbox", false);
                break;
            case 3:
                text(body, getString(R.string.setup_speech_hint), 16, false);
                c = group(R.string.setup_speech, R.drawable.ic_pref_tts);
                toggle(c, R.string.setup_read, "pref_tts_muted", false);
                toggle(c, R.string.pref_title_use_announcements, "pref_use_announcements", false);
                c = group(R.string.setup_movement, R.drawable.ic_nav_channels);
                toggle(c, R.string.pref_title_server_login, "server_login_checkbox", false);
                toggle(c, R.string.pref_title_server_logout, "server_logout_checkbox", false);
                toggle(c, R.string.pref_title_channel_join, "channel_join_checkbox", false);
                toggle(c, R.string.pref_title_channel_leave, "channel_leave_checkbox", false);
                c = group(R.string.setup_chat, R.drawable.ic_nav_chat);
                toggle(c, R.string.pref_title_private_message, "private_message_checkbox", false);
                toggle(c, R.string.pref_title_channel_message, "channel_message_checkbox", false);
                break;
            case 4:
                permissions();
                break;
            default:
                text(body, getString(R.string.setup_ready_hint), 16, false);
                text(group(R.string.action_profiles, R.drawable.ic_pref_serverlist), getString(R.string.setup_intro2), 16, false);
                text(group(R.string.setup_title, R.drawable.ic_pref_general), getString(R.string.setup_again), 16, false);
        }
        button(footer, page == 0 ? R.string.welcome_skip : R.string.action_back, false, v -> onBackPressed());
        button(footer, page == TITLES.length - 1 ? R.string.welcome_finish : R.string.welcome_next, true, v -> {
            saveFields();
            if (page == TITLES.length - 1) complete(true);
            else { page++; display(); }
        });
    }

    private void permissions() {
        text(body, getString(R.string.setup_permissions_hint), 16, false);
        permission(Manifest.permission.RECORD_AUDIO, R.string.setup_mic, R.string.setup_mic_hint, R.drawable.ic_pref_recording);
        if (Build.VERSION.SDK_INT >= 33)
            permission(Manifest.permission.POST_NOTIFICATIONS, R.string.setup_notify, R.string.setup_notify_hint, R.drawable.ic_pref_sound_events);
        if (Build.VERSION.SDK_INT >= 31)
            permission(Manifest.permission.BLUETOOTH_CONNECT, R.string.setup_bt, R.string.setup_bt_hint, R.drawable.ic_pref_soundsystem);
        permission(Manifest.permission.CAMERA, R.string.setup_camera, R.string.setup_camera_hint, R.drawable.ic_nav_media);
        permission(Manifest.permission.READ_PHONE_STATE, R.string.setup_phone, R.string.setup_phone_hint, R.drawable.ic_pref_connection);
        permission(Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE,
                R.string.setup_storage, R.string.setup_storage_hint, R.drawable.ic_nav_files);
        if (Build.VERSION.SDK_INT >= 23) {
            LinearLayout c = group(R.string.setup_battery, R.drawable.ic_pref_battery);
            text(c, getString(R.string.setup_battery_hint), 15, false);
            PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
            if (power != null && power.isIgnoringBatteryOptimizations(getPackageName()))
                text(c, getString(R.string.setup_allowed), 15, true);
            else button(c, R.string.setup_settings, false, v -> settings(true));
        }
    }

    private void settings(boolean battery) {
        Intent details = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
        Intent open = battery ? new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) : details;
        refreshPermissions = true;
        try { startActivity(open); }
        catch (android.content.ActivityNotFoundException e) {
            if (battery) settings(false);
            else startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    private void permission(String key, int title, int hint, int icon) {
        LinearLayout c = group(title, icon);
        text(c, getString(hint), 15, false);
        if (ContextCompat.checkSelfPermission(this, key) == PackageManager.PERMISSION_GRANTED) {
            text(c, getString(R.string.setup_allowed), 15, true)
                    .setTextColor(color(androidx.appcompat.R.attr.colorPrimary));
            return;
        }
        boolean blocked = requested.getBoolean(key) && !shouldShowRequestPermissionRationale(key);
        Button allow = button(c, blocked ? R.string.setup_settings : R.string.setup_allow, false, v -> {
            if (blocked) settings(false);
            else if (Build.VERSION.SDK_INT >= 23) {
                requested.putBoolean(key, true);
                requestPermissions(new String[]{key}, 107);
            }
        });
        allow.setContentDescription(getString(title) + ". " + allow.getText());
    }

    private void refreshAccess() {
        if (page != 4) return;
        int y = scroll.getScrollY();
        display();
        scroll.post(() -> scroll.scrollTo(0, y));
    }

    @Override protected void onResume() {
        super.onResume();
        if (refreshPermissions) {
            refreshPermissions = false;
            refreshAccess();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 107) refreshAccess();
    }
}
