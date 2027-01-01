package local.wazemaps.cluster;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;
import android.widget.TextView;
import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

/** Patches row that chooses how alerts are mirrored to the instrument cluster. */
public final class ClusterAlertSettings {
    static final String PREFS = "morphe_cluster_alerts";
    /** Under the turn card while one is shown, otherwise in its place. */
    static final String BELOW = "below";
    /** Always in the turn card's place, hiding the turn for as long as the alert is open. */
    static final String REPLACE = "replace";
    /** Android Auto's own alert on the cluster, for cars that draw neither card. */
    static final String NATIVE = "native";
    static final String OFF = "off";
    private static final String[] MODES = {BELOW, REPLACE, NATIVE, OFF};
    private static final String[] LABELS = {
        "Below the turn card", "In place of the turn card", "Android Auto alert", "Off"
    };

    static String mode(Context context) {
        String saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("mode", BELOW);
        for (String mode : MODES) if (mode.equals(saved)) return mode;
        return BELOW;
    }

    /** Whether an alert may take the cluster while Waze has no route, by reporting navigation for as long as it is open. */
    static boolean withoutRoute(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("without_route", true);
    }

    public static String summary(Context context) {
        String mode = mode(context);
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(mode)) return LABELS[i];
        return LABELS[0];
    }

    public static View decorate(View original) {
        if (original == null) return null;
        try {
            if (!anchor(original) || original.findViewWithTag("morphe_cluster_alerts") != null) return original;
            Context context = original.getContext();
            Class<?> type = Class.forName("com.waze.settings.tree.views.WazeSettingsView");
            View row = (View) type.getConstructor(Context.class).newInstance(context);
            type.getMethod("N", String.class).invoke(row, "Cluster alerts");
            type.getMethod("P", String.class).invoke(row, summary(context));
            type.getMethod("B", int.class).invoke(row, 1);
            row.setOnClickListener(view -> show(context, row));
            return place(original, row, "morphe_cluster_alerts");
        } catch (Exception error) {
            Log.e("MorpheClusterAlerts", "Could not add cluster alert setting", error);
            return original;
        }
    }

    private static void show(Context context, View row) {
        String mode = mode(context);
        int checked = 0;
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(mode)) checked = i;
        CheckBox idle = new CheckBox(context);
        idle.setText("Also show when no route is set");
        idle.setChecked(withoutRoute(context));
        idle.setOnCheckedChangeListener((button, ticked) ->
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("without_route", ticked).apply());
        int edge = Math.round(20 * context.getResources().getDisplayMetrics().density);
        FrameLayout extra = new FrameLayout(context);
        extra.setPadding(edge, edge / 4, edge, 0);
        extra.addView(idle);
        new AlertDialog.Builder(context).setTitle("Cluster alerts").setView(extra)
            .setSingleChoiceItems(LABELS, checked, (dialog, which) -> {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", MODES[which]).apply();
                try { row.getClass().getMethod("P", String.class).invoke(row, LABELS[which]); }
                catch (Exception error) { Log.e("MorpheClusterAlerts", "Could not update cluster alert label", error); }
                dialog.dismiss();
            })
            .setNegativeButton("Cancel", null).show();
    }

    private static final String[] SECTION_ROWS = {"morphe_themes", "morphe_icon_pack", "morphe_alert_distance", "morphe_cluster_alerts", "morphe_aa_setup"};

    /** Waze's section that holds Planned drive, or that section already wrapped with Patches above it. */
    private static boolean anchor(View view) {
        return "notifications_and_reminders".equals(view.getTag()) || "morphe_patches".equals(view.getTag());
    }

    /** Puts the row in the Patches section, creating the section above the one that holds Planned drive. */
    private static View place(View anchor, View row, String tag) {
        Context context = anchor.getContext();
        Resources resources = context.getResources();
        String app = context.getPackageName();
        boolean wrapped = "morphe_patches".equals(anchor.getTag());
        LinearLayout container = wrapped ? (LinearLayout) anchor : new LinearLayout(context);
        LinearLayout section = wrapped ? (LinearLayout) container.getChildAt(0) : new LinearLayout(context);
        if (!wrapped) {
            section.setOrientation(LinearLayout.VERTICAL);
            section.addView(sectionTitle(context), new LinearLayout.LayoutParams(-1, -2));
            container.setOrientation(LinearLayout.VERTICAL);
            container.setTag("morphe_patches");
        }
        row.setTag(tag);
        View icon = row.findViewById(resources.getIdentifier("settingsViewIcon", "id", app));
        if (icon instanceof ImageView) {
            ((ImageView) icon).setImageDrawable(new Glyph(resources.getDisplayMetrics().density));
            icon.setVisibility(View.VISIBLE);
        }
        int position = 1;
        for (String earlier : SECTION_ROWS) {
            if (earlier.equals(tag)) break;
            if (section.findViewWithTag(earlier) != null) position++;
        }
        section.addView(row, position, new LinearLayout.LayoutParams(-1, -2));
        // Waze draws a line under every row of a section except the last.
        int line = resources.getIdentifier("settingsViewSeparator", "id", app);
        for (int i = 1; i < section.getChildCount(); i++) {
            View separator = section.getChildAt(i).findViewById(line);
            if (separator != null) separator.setVisibility(i == section.getChildCount() - 1 ? View.GONE : View.VISIBLE);
        }
        // Waze's own section is moved last, so a failure above leaves it untouched.
        if (!wrapped) {
            container.addView(section, new LinearLayout.LayoutParams(-1, -2));
            container.addView(anchor, new LinearLayout.LayoutParams(-1, -2));
        }
        return container;
    }

    private static View sectionTitle(Context context) {
        try {
            View title = (View) Class.forName("com.waze.settings.tree.views.SettingsTitleText")
                .getConstructor(Context.class, AttributeSet.class).newInstance(context, null);
            int text = context.getResources().getIdentifier("settingsTitleText", "id", context.getPackageName());
            ((TextView) title.findViewById(text)).setText("Patches");
            return title;
        } catch (Exception | LinkageError unavailable) {
            TextView plain = new TextView(context);
            plain.setText("Patches");
            int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
            plain.setPadding(padding, padding, padding, padding / 2);
            return plain;
        }
    }

    /** The row's icon: a white symbol on a coloured disc, like the icons of Waze's own rows. */
    private static final class Glyph extends Drawable {
        private final int size;

        Glyph(float density) {
            // Waze's row icons are 40 dp discs.
            size = Math.round(40 * density);
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            float unit = Math.min(bounds.width(), bounds.height()) / 40f;
            Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
            fill.setColor(0xFFF0556A);
            canvas.save();
            canvas.translate(bounds.exactCenterX(), bounds.exactCenterY());
            canvas.scale(unit, unit);
            canvas.drawCircle(0, 0, 20, fill);
            fill.setColor(0xFFFFFFFF);
            Paint line = new Paint(fill);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeWidth(2.2f);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            // The symbol is drawn on a 24 by 24 grid centred on the disc, enlarged to the weight of Waze's symbols.
            canvas.scale(1.2f, 1.2f);
            canvas.translate(-12, -12);
            // An instrument dial with its needle.
            canvas.drawArc(new RectF(3.5f, 4.5f, 20.5f, 21.5f), 150, 240, false, line);
            canvas.drawLine(12, 13, 15.5f, 8.5f, line);
            canvas.drawCircle(12, 13, 1.4f, fill);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
