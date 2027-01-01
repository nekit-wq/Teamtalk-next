package org.nekit.ttproplus.gui;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.*;
import org.nekit.ttproplus.R;

abstract class GuidedScreen extends AppCompatActivity {
    LinearLayout root, body, footer;
    ScrollView scroll;
    MaterialToolbar toolbar;
    int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    int color(int attr) { return MaterialColors.getColor(root, attr); }

    @Override protected void onCreate(Bundle state) {
        ThemeHelper.applyTheme(this);
        super.onCreate(state);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(color(com.google.android.material.R.attr.colorSurface));
        toolbar = new MaterialToolbar(this);
        root.addView(toolbar, -1, -2);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), dp(8), dp(18), dp(24));
        scroll.addView(body, -1, -2);
        footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(12), dp(6), dp(12), dp(8));
        root.addView(footer, -1, -2);
        setContentView(root);
        EdgeToEdgeHelper.enableEdgeToEdge(this);
    }

    TextView text(LinearLayout parent, CharSequence content, int size, boolean bold) {
        TextView t = new TextView(this);
        t.setText(content);
        t.setTextSize(size);
        t.setTextColor(color(bold ? com.google.android.material.R.attr.colorOnSurface : com.google.android.material.R.attr.colorOnSurfaceVariant));
        t.setLineSpacing(dp(2), 1);
        t.setPadding(0, dp(4), 0, dp(5));
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
            ViewCompat.setAccessibilityHeading(t, true);
        }
        parent.addView(t, -1, -2);
        return t;
    }

    LinearLayout card(boolean highlighted) {
        MaterialCardView card = new MaterialCardView(this);
        card.setRadius(dp(22));
        card.setCardElevation(0);
        card.setStrokeWidth(0);
        card.setCardBackgroundColor(color(highlighted ? com.google.android.material.R.attr.colorPrimaryContainer : com.google.android.material.R.attr.colorSurfaceContainer));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        body.addView(card, params);
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setPadding(dp(18), dp(13), dp(18), dp(13));
        card.addView(group, -1, -2);
        return group;
    }

    TextView heading(LinearLayout group, String title, int icon, boolean highlighted) {
        TextView t = text(group, title, 18, true);
        int tint = color(highlighted ? com.google.android.material.R.attr.colorOnPrimaryContainer : androidx.appcompat.R.attr.colorPrimary);
        t.setTextColor(tint);
        android.graphics.drawable.Drawable drawable = androidx.appcompat.content.res.AppCompatResources.getDrawable(this, icon).mutate();
        drawable.setTintList(ColorStateList.valueOf(tint));
        drawable.setBounds(0, 0, dp(23), dp(23));
        t.setCompoundDrawablesRelative(drawable, null, null, null);
        t.setCompoundDrawablePadding(dp(10));
        return t;
    }

    MaterialButton button(LinearLayout parent, int label, boolean primary, View.OnClickListener click) {
        MaterialButton b = new MaterialButton(this, null, primary ? com.google.android.material.R.attr.materialButtonStyle : com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(label);
        b.setAllCaps(false);
        b.setMinHeight(dp(50));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = parent == footer ? new LinearLayout.LayoutParams(0, -2, 1)
                : new LinearLayout.LayoutParams(-1, -2);
        if (parent == footer) lp.setMargins(dp(4), 0, dp(4), 0);
        parent.addView(b, lp);
        return b;
    }

    TextInputEditText input(LinearLayout parent, int label, String value) {
        TextInputLayout box = new TextInputLayout(this);
        box.setHint(getString(label));
        TextInputEditText field = new TextInputEditText(box.getContext());
        field.setSingleLine();
        field.setText(value);
        box.addView(field, -1, -2);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(box, lp);
        return field;
    }

    void resetPage() {
        body.removeAllViews();
        footer.removeAllViews();
        scroll.scrollTo(0, 0);
    }
}
