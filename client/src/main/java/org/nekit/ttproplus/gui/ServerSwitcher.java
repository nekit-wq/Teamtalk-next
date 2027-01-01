package org.nekit.ttproplus.gui;

import android.app.Activity;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import com.google.android.material.chip.Chip;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import org.nekit.ttproplus.R;
import org.nekit.ttproplus.backend.TeamTalkService;
import org.nekit.ttproplus.data.ProfileStore;
import org.nekit.ttproplus.data.ServerEntry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

final class ServerSwitcher {
    interface Select { void open(String id, boolean connected); }

    static void render(Activity host, TeamTalkService service, boolean inServer, Select select) {
        View bar = host.findViewById(R.id.server_switcher);
        if (service == null || (!inServer && !service.hasBackgroundServers())) {
            bar.setVisibility(View.GONE);
            return;
        }
        ProfileStore store = new ProfileStore(host);
        Map<String,String> names = store.names();
        Map<String,String> online = new LinkedHashMap<>();
        String current = inServer ? store.current() : null;
        ServerEntry entry = service.getServerEntry();
        // Preserve the order across switches so the buttons stay in predictable positions.
        for (String id : names.keySet()) {
            String label = id.equals(current) && entry != null
                    ? (TextUtils.isEmpty(entry.servername) ? entry.ipaddr : entry.servername)
                    : service.backgroundLabel(id);
            if (label != null) online.put(id, label);
        }
        LinearLayout row = host.findViewById(R.id.server_buttons);
        row.removeAllViews();
        for (Map.Entry<String,String> item : online.entrySet()) {
            String id = item.getKey();
            String label = item.getValue();
            boolean active = id.equals(current);
            if (TextUtils.isEmpty(label)) label = names.get(id);
            boolean duplicate = java.util.Collections.frequency(online.values(), label) > 1;
            Chip chip = new Chip(host);
            chip.setText(duplicate ? label + " · " + names.get(id) : label);
            chip.setMaxWidth(Math.round(180 * host.getResources().getDisplayMetrics().density));
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setContentDescription(host.getString(active ? R.string.quick_current : R.string.quick_open,
                    label, names.get(id)));
            float density = host.getResources().getDisplayMetrics().density;
            chip.setChipCornerRadius(16 * density);
            chip.setChipStrokeWidth(0);
            chip.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(
                    com.google.android.material.color.MaterialColors.getColor(chip, active
                            ? com.google.android.material.R.attr.colorPrimaryContainer
                            : com.google.android.material.R.attr.colorSurfaceContainer)));
            chip.setTextColor(com.google.android.material.color.MaterialColors.getColor(chip, active
                    ? com.google.android.material.R.attr.colorOnPrimaryContainer
                    : com.google.android.material.R.attr.colorOnSurfaceVariant));
            chip.setCheckable(active);
            chip.setChecked(active);
            chip.setSelected(active);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setClickable(!active);
            if (!active) chip.setOnClickListener(v -> select.open(id, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(Math.round(6 * host.getResources().getDisplayMetrics().density));
            row.addView(chip, lp);
            if (active) chip.post(() -> chip.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, chip.getWidth(), chip.getHeight()), true));
        }
        bar.setVisibility(View.VISIBLE);
        host.findViewById(R.id.server_add_connection).setOnClickListener(v -> {
            ArrayList<String> ids = new ArrayList<>();
            for (String id : names.keySet()) if (!online.containsKey(id)) ids.add(id);
            if (ids.isEmpty()) {
                select.open(null, false);
                return;
            }
            String[] options = new String[ids.size() + 1];
            for (int i = 0; i < ids.size(); i++) options[i] = names.get(ids.get(i));
            options[ids.size()] = host.getString(R.string.profile_action_new);
            new MaterialAlertDialogBuilder(host).setTitle(R.string.quick_pick)
                    .setItems(options, (d, i) -> select.open(i == ids.size() ? null : ids.get(i), false))
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
    }
}
