package org.nekit.ttproplus.gui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.nekit.ttproplus.R;
import org.nekit.ttproplus.backend.TeamTalkService;
import org.nekit.ttproplus.data.ProfileRules;
import org.nekit.ttproplus.data.ProfileStore;
import java.util.Map;

public class ProfileManagerActivity extends GuidedScreen {
    private static final int EXPORT_PROFILES = 4627;
    private ProfileStore store;
    private String pendingExport;
    private String expanded;
    private boolean createAndOpen;
    private boolean editing;
    private String rename, source;
    private EditText name;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new ProfileStore(this);
        toolbar.setTitle(R.string.profile_manager_title);
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        toolbar.setNavigationContentDescription(R.string.action_back);
        toolbar.setNavigationOnClickListener(v -> onBackPressed());
        createAndOpen = getIntent().getBooleanExtra("create", false);
        if (state != null) {
            pendingExport = state.getString("export");
            expanded = state.getString("expanded");
            if (state.getBoolean("editing")) {
                edit(state.getString("rename"), state.getString("source"));
                name.setText(state.getString("name"));
                return;
            }
        }
        if (createAndOpen) edit(null, null);
        else showProfiles();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("export", pendingExport);
        out.putString("expanded", expanded);
        out.putBoolean("editing", editing);
        if (editing) {
            out.putString("rename", rename);
            out.putString("source", source);
            out.putString("name", name.getText().toString());
        }
    }

    @Override public void onBackPressed() {
        if (editing && !createAndOpen) showProfiles();
        else finish();
    }

    private void select(String id) {
        setResult(RESULT_OK, new Intent().putExtra("profileId", id));
        finish();
    }

    private String server(String id) {
        TeamTalkService service = TeamTalkService.getInstance();
        return service == null ? null : service.backgroundLabel(id);
    }

    private void showProfiles() {
        editing = false;
        resetPage();
        Map<String,String> names = store.names();
        String active = store.current();
        text(body, getString(R.string.profiles_hint), 15, false);
        profile(active, names.get(active), true);
        if (names.size() > 1) {
            TextView title = text(body, getString(R.string.profiles_saved), 16, true);
            title.setPadding(0, dp(22), 0, 0);
        }
        for (Map.Entry<String,String> e : names.entrySet())
            if (!active.equals(e.getKey())) profile(e.getKey(), e.getValue(), false);
        button(footer, R.string.multi_all, false, v -> exportProfiles(null));
        button(footer, R.string.profile_action_new, true, v -> edit(null, null));
    }

    private void profile(String id, String label, boolean active) {
        LinearLayout group = card(active);
        heading(group, label, active ? R.drawable.ic_check_white : R.drawable.ic_pref_nickname, active);
        String online = server(id);
        String detail = active ? getString(R.string.profile_active_label) : getString(R.string.profiles_offline);
        if (online != null) detail = getString(R.string.multi_connected, online);
        TextView status = text(group, detail, 14, false);
        if (active) status.setTextColor(color(com.google.android.material.R.attr.colorOnPrimaryContainer));
        if (online != null || !active) {
            button(group, online != null ? R.string.multi_resume : R.string.profiles_open, false, v -> select(id));
        }
        android.widget.Button more = button(group, R.string.profiles_actions, false, null);
        more.setContentDescription(getString(R.string.profiles_more, label));
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        group.addView(actions, -1, -2);
        actions.setVisibility(id.equals(expanded) ? android.view.View.VISIBLE : android.view.View.GONE);
        more.setOnClickListener(v -> {
            boolean open = actions.getVisibility() != android.view.View.VISIBLE;
            expanded = open ? id : null;
            actions.setVisibility(open ? android.view.View.VISIBLE : android.view.View.GONE);
            if (open) actions.post(() -> actions.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, actions.getWidth(), Math.min(actions.getHeight(), dp(175)))));
        });
        if (online != null) button(actions, R.string.multi_disconnect, false, v -> {
            TeamTalkService service = TeamTalkService.getInstance();
            if (service != null) service.disconnectBackground(id);
            showProfiles();
        });
        button(actions, R.string.profile_action_rename, false, v -> edit(id, null));
        button(actions, R.string.profile_action_clone, false, v -> edit(null, id));
        button(actions, R.string.multi_export, false, v -> exportProfiles(id));
        if (!active && online == null && !ProfileRules.MAIN.equals(id)) {
            button(actions, R.string.profile_action_delete, false, v ->
                new MaterialAlertDialogBuilder(this).setTitle(R.string.profile_delete_confirm_title)
                    .setMessage(getString(R.string.profile_delete_confirm_msg, label))
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.profile_action_delete, (d,i) -> {
                        boolean ok = server(id) == null && store.delete(id);
                        Toast.makeText(this, ok ? R.string.profile_deleted_toast : R.string.profiles_failed, Toast.LENGTH_SHORT).show();
                        showProfiles();
                    }).show()).setTextColor(color(androidx.appcompat.R.attr.colorError));
        }
    }

    private void edit(String id, String copy) {
        editing = true;
        rename = id;
        source = copy;
        resetPage();
        int title = id != null ? R.string.profile_rename_title :
                copy != null ? R.string.profile_action_clone : R.string.profile_create_title;
        text(body, getString(title), 25, true);
        LinearLayout group = card(false);
        if (id == null) text(group, getString(copy == null ? R.string.profiles_clean_info : R.string.profiles_clone_info), 15, false);
        name = input(group, R.string.profile_name_hint, id == null ? "" : store.names().get(id));
        button(footer, android.R.string.cancel, false, v -> onBackPressed());
        button(footer, R.string.action_save, true, v -> {
            String label = name.getText().toString().trim();
            if (!store.valid(id, label)) {
                name.setError(getString(R.string.profiles_invalid));
                return;
            }
            if (!(id == null ? store.create(label, copy) : store.rename(id, label))) {
                name.setError(getString(R.string.profiles_failed));
                return;
            }
            if (createAndOpen) {
                for (Map.Entry<String,String> e : store.names().entrySet()) {
                    if (label.equals(e.getValue())) { select(e.getKey()); return; }
                }
            }
            showProfiles();
        });
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == EXPORT_PROFILES) {
            String selection = pendingExport;
            pendingExport = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && selection != null)
                writeProfiles(data.getData(), selection);
        }
    }
    void exportProfiles(String id) {
        new MaterialAlertDialogBuilder(this).setTitle(id == null ? R.string.multi_all : R.string.multi_export)
                .setMessage(R.string.multi_privacy)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, button) -> {
                    pendingExport = id == null ? "*" : id;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                            .putExtra(Intent.EXTRA_TITLE, id == null ? "TeamTalk-profiles.json" : "TeamTalk-profile.json");
                    try {
                        startActivityForResult(intent, EXPORT_PROFILES);
                    } catch (android.content.ActivityNotFoundException e) {
                        pendingExport = null;
                        Toast.makeText(this, R.string.multi_failed, Toast.LENGTH_LONG).show();
                    }
                }).show();
    }

    private void writeProfiles(android.net.Uri uri, String selection) {
        Context app = getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            try {
                String json = new ProfileStore(app).exportJson("*".equals(selection) ? null : selection);
                try (java.io.OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new java.io.IOException();
                    out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
                ok = true;
            } catch (Exception ignored) {}
            final int message = ok ? R.string.multi_done : R.string.multi_failed;
            runOnUiThread(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
        }, "ProfileExport").start();
    }

}
