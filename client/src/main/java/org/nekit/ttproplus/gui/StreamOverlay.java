package org.nekit.ttproplus.gui;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.text.TextUtils;
import android.util.Rational;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import org.nekit.ttproplus.R;

/** Inline player. Android owns the floating window and its controls. */
public final class StreamOverlay {
    private final Activity activity;
    private final FrameLayout root, dock;
    private final LinearLayout panel, bar;
    private final TextView name;
    private final ImageView picture;
    private final ImageButton expand;
    private boolean full, pip, active, restoreBar;
    private int width, height;

    public StreamOverlay(Activity activity, Runnable close) {
        this.activity = activity;
        root = activity.findViewById(android.R.id.content);
        dock = activity.findViewById(R.id.stream_dock);
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.BLACK);
        panel.setClickable(true);
        bar = new LinearLayout(activity);
        bar.setBackgroundColor(0xff20242b);
        name = new TextView(activity);
        name.setTextColor(Color.WHITE);
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setPadding(dp(12), 0, 0, 0);
        bar.addView(name, new LinearLayout.LayoutParams(0, -1, 1));
        if (supported()) button(R.drawable.ic_system_pip, R.string.stream_pip, () -> enter(true));
        expand = button(android.R.drawable.ic_menu_view, R.string.stream_full, this::toggle);
        button(android.R.drawable.ic_menu_close_clear_cancel, R.string.stream_close, close);
        panel.addView(bar, -1, dp(48));
        picture = new ImageView(activity);
        picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
        picture.setOnClickListener(v -> toggle());
        panel.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    private ImageButton button(int icon, int label, Runnable action) {
        ImageButton b = new ImageButton(activity);
        b.setImageResource(icon);
        b.setColorFilter(Color.WHITE);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setContentDescription(activity.getString(label));
        b.setOnClickListener(v -> action.run());
        bar.addView(b, dp(48), dp(48));
        return b;
    }

    private int dp(int value) {
        return Math.round(root.getResources().getDisplayMetrics().density * value);
    }

    private boolean supported() {
        return Build.VERSION.SDK_INT >= 26 && activity.getPackageManager()
                .hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
    }

    public void enter(boolean explicit) {
        if (Build.VERSION.SDK_INT < 26 || !active || pip || !supported() || activity.isFinishing()) return;
        try {
            PictureInPictureParams.Builder params = new PictureInPictureParams.Builder();
            if (width > 0 && height > 0) {
                int ratio = Math.max(43, Math.min(230, Math.round(100f * width / height)));
                params.setAspectRatio(new Rational(ratio, 100));
            }
            Rect bounds = new Rect();
            if (picture.getGlobalVisibleRect(bounds)) params.setSourceRectHint(bounds);
            if (activity.enterPictureInPictureMode(params.build())) return;
        } catch (IllegalStateException | IllegalArgumentException | SecurityException ignored) {
            // PiP can be disabled per app or temporarily blocked by the system.
        }
        if (explicit) Toast.makeText(activity, R.string.stream_pip_disabled, Toast.LENGTH_LONG).show();
    }

    public void onPipChanged(boolean enabled) {
        if (pip == enabled) return;
        pip = enabled;
        androidx.appcompat.app.ActionBar action = ((AppCompatActivity) activity).getSupportActionBar();
        if (action != null) {
            if (pip) {
                restoreBar = action.isShowing();
                action.hide();
            } else if (restoreBar) action.show();
        }
        layout();
    }

    private void toggle() {
        if (!pip) {
            full = !full;
            layout();
        }
    }

    private void layout() {
        if (panel.getParent() != null) ((ViewGroup) panel.getParent()).removeView(panel);
        dock.setVisibility(View.GONE);
        if (!active && !pip) return;
        bar.setVisibility(pip ? View.GONE : View.VISIBLE);
        panel.setPadding(0, full && !pip ? dp(28) : 0, 0, full && !pip ? dp(24) : 0);
        if (pip || full) root.addView(panel, -1, -1);
        else {
            dock.setVisibility(View.VISIBLE);
            dock.addView(panel, -1, -1);
        }
        expand.setImageResource(full ? android.R.drawable.ic_menu_revert : android.R.drawable.ic_menu_view);
        expand.setContentDescription(activity.getString(full ? R.string.stream_small : R.string.stream_full));
        picture.setContentDescription(expand.getContentDescription());
    }

    public void show(String title) {
        name.setText(title);
        active = true;
        layout();
    }

    public void frame(Bitmap bitmap) {
        if (bitmap != null) {
            width = bitmap.getWidth();
            height = bitmap.getHeight();
        }
        picture.setImageBitmap(bitmap);
    }

    public boolean back() {
        if (!full || pip) return false;
        toggle();
        return true;
    }

    public void hide() {
        full = active = false;
        width = height = 0;
        picture.setImageDrawable(null);
        layout();
    }
}
