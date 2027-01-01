package local.wazemaps.themes;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.widget.ImageView;
import android.widget.TextView;
import android.content.Context;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;

/** Independent row in the Patches section of the main settings page. */
public final class AndroidAutoSettings {
    public static View decorate(View original) {
        if (original == null) return null;
        try {
            if (!anchor(original) || original.findViewWithTag("morphe_aa_setup") != null) return original;
            Context context = original.getContext();
            Class<?> type = Class.forName("com.waze.settings.tree.views.WazeSettingsView");
            View row = (View) type.getConstructor(Context.class).newInstance(context);
            type.getMethod("N", String.class).invoke(row, "Android Auto setup");
            type.getMethod("P", String.class).invoke(row, "Install or open Waze AA Installer");
            type.getMethod("B", int.class).invoke(row, 1);
            row.setOnClickListener(view -> CompanionInstaller.open(context));
            return place(original, row, "morphe_aa_setup");
        } catch (Exception error) {
            Log.e("MorpheAA", "Could not add Android Auto setting", error);
            return original;
        }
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
            fill.setColor(0xFF34B876);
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
            // A car seen from the front.
            Path body = new Path();
            body.moveTo(4, 17.5f);
            body.lineTo(4, 12.5f);
            body.lineTo(6.5f, 6.5f);
            body.lineTo(17.5f, 6.5f);
            body.lineTo(20, 12.5f);
            body.lineTo(20, 17.5f);
            body.close();
            canvas.drawPath(body, line);
            canvas.drawLine(4.5f, 12, 19.5f, 12, line);
            canvas.drawLine(6.5f, 17.5f, 6.5f, 19.5f, line);
            canvas.drawLine(17.5f, 17.5f, 17.5f, 19.5f, line);
            canvas.drawCircle(7.5f, 14.75f, 0.9f, fill);
            canvas.drawCircle(16.5f, 14.75f, 0.9f, fill);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
