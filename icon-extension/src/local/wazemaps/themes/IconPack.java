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
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

/** Map texture copies and Java asset reads use the same selected pack. */
public final class IconPack {
    private static Context application() throws Exception {
        return (Context) Class.forName("k.z").getMethod("j", Class.class).invoke(null, Application.class);
    }

    private static final String TAG = "MorpheIcons";
    private static final String PREFS = "morphe_map_themes";
    private static final String KEY = "icon_pack";
    private static final String ROOT = "morphe/iconpacks/";
    private static volatile Context application;
    private static volatile Set<String> paths;
    private static Set<String> fallbackPaths;
    private static volatile boolean google;

    private static boolean selected(Context context) {
        return "google_maps".equals(context.getSharedPreferences(PREFS, 0).getString(KEY, "google_maps"));
    }

    public static String summary(Context context) {
        return selected(context) ? "Google Maps" : "Waze original";
    }

    private static synchronized void initialize(Context context) throws Exception {
        if (paths != null) return;
        Set<String> entries = new LinkedHashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open(ROOT + "paths.txt"), "UTF-8"))) {
            String path;
            while ((path = reader.readLine()) != null) {
                if (path.isEmpty() || path.contains("..") || path.startsWith("/") || path.contains("\\") || !path.endsWith(".png"))
                    throw new IOException("Invalid icon pack path");
                if (!entries.add(path)) throw new IOException("Duplicate icon pack path");
            }
        }
        if (entries.isEmpty()) throw new IOException("Empty icon pack");
        Set<String> fallback = new LinkedHashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(context.getAssets().open(ROOT + "fallback-paths.txt"), "UTF-8"))) {
            String path;
            while ((path = reader.readLine()) != null) {
                if (path.isEmpty()) continue;
                if (path.contains("..") || path.startsWith("/") || path.contains("\\") || !path.endsWith(".png") ||
                        entries.contains(path) || !fallback.add(path)) throw new IOException("Invalid fallback icon path");
            }
        }
        application = context.getApplicationContext();
        google = selected(context);
        fallbackPaths = Collections.unmodifiableSet(fallback);
        paths = Collections.unmodifiableSet(entries);
    }

    /** Hooked before ResourcesNativeManager reads an original skin asset. */
    public static InputStream open(String name) {
        try {
            if (paths == null) {
                Context context = application();
                initialize(context);
            }
            if (!google || name == null || !paths.contains(name)) return null;
            return application.getAssets().open(ROOT + "google_maps/" + name);
        } catch (Exception error) {
            Log.e(TAG, "Could not open icon override", error);
            return null; // Waze's unchanged original loader handles every fallback.
        }
    }

    /** Runs independently after Waze prepares or resets its extracted resources. */
    public static void prepare() {
        try {
            Context context = application();
            prepare(context);
        } catch (Exception error) {
            Log.e(TAG, "Could not prepare icon pack", error);
        }
    }

    public static View decorate(View original) {
        if (original == null) return null;
        try {
            if (!anchor(original) || original.findViewWithTag("morphe_icon_pack") != null) return original;
            Context context = original.getContext();
            Class<?> type = Class.forName("com.waze.settings.tree.views.WazeSettingsView");
            View row = (View) type.getConstructor(Context.class).newInstance(context);
            type.getMethod("N", String.class).invoke(row, "Icon pack");
            type.getMethod("P", String.class).invoke(row, summary(context));
            type.getMethod("B", int.class).invoke(row, 1);
            row.setOnClickListener(view -> show(context));
            return place(original, row, "morphe_icon_pack");
        } catch (Exception error) {
            Log.e(TAG, "Could not add Icon pack setting", error);
            return original;
        }
    }

    private static void restart(Context context) {
        try {
            context.startActivity(Intent.makeRestartActivityTask(new ComponentName(context, "com.waze.FreeMapAppActivity")));
            System.exit(0);
        } catch (Exception error) {
            Log.e(TAG, "Could not restart Waze", error);
            Toast.makeText(context, "Icon pack saved. Close and reopen Waze to apply.", Toast.LENGTH_LONG).show();
        }
    }

    public static void prepare(Context context) throws Exception {
        initialize(context);
        install(context, selected(context));
        google = selected(context);
        Log.i(TAG, "Icon pack prepared: " + summary(context) + " (" + paths.size() + " assets)");
    }

    private static void write(File file, byte[] data) throws Exception {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("Cannot create icon directory");
        File staged = new File(parent, file.getName() + ".morphe-tmp");
        try {
            Files.write(staged.toPath(), data);
            Files.move(staged.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(staged.toPath()); }
    }

    /** Read and validate the whole pack before changing any working texture. */
    private static synchronized void install(Context context, boolean useGoogle) throws Exception {
        initialize(context);
        File root = new File(context.getFilesDir().getParentFile(), "waze/skins/default");
        List<File> targets = new ArrayList<>();
        List<byte[]> before = new ArrayList<>(), after = new ArrayList<>();
        Set<String> allPaths = new LinkedHashSet<>(paths);
        allPaths.addAll(fallbackPaths);
        for (String path : allPaths) {
            boolean override = useGoogle && paths.contains(path);
            String asset = (override ? ROOT + "google_maps/" : "res/skins/default/") + path;
            byte[] bytes;
            try (InputStream input = context.getAssets().open(asset); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192]; int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
                bytes = output.toByteArray();
            }
            if (override && (bytes.length < 24 || bytes[0] != (byte)137 || bytes[1] != 80 || bytes[2] != 78 || bytes[3] != 71))
                throw new IOException("Invalid PNG: " + path);
            File file = new File(root, path);
            targets.add(file);
            before.add(file.isFile() ? Files.readAllBytes(file.toPath()) : null);
            after.add(bytes);
        }
        int written = 0;
        try {
            for (; written < targets.size(); written++) {
                if (!Arrays.equals(before.get(written), after.get(written))) write(targets.get(written), after.get(written));
            }
        } catch (Exception error) {
            for (int i = 0; i < written; i++) {
                try {
                    if (before.get(i) == null) Files.deleteIfExists(targets.get(i).toPath());
                    else write(targets.get(i), before.get(i));
                } catch (Exception restore) { error.addSuppressed(restore); }
            }
            throw error;
        }
    }

    public static void show(Context context) {
        boolean[] draft = {selected(context)};
        AlertDialog.Builder builder = new AlertDialog.Builder(context).setTitle("Icon pack")
                .setSingleChoiceItems(new String[]{"Waze original", "Google Maps"}, draft[0] ? 1 : 0,
                        (choice, which) -> draft[0] = which == 1)
                .setNegativeButton("Cancel", null).setPositiveButton("Apply & restart", null);
        try (InputStream input = context.getAssets().open("morphe/compatibility/icon-pack.txt");
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            String warnings = new String(output.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            if (!warnings.isEmpty()) builder.setNeutralButton("Icon warnings", (choice, which) ->
                new AlertDialog.Builder(context).setTitle("Icon compatibility")
                    .setMessage("Some icons are unavailable or keep Waze's artwork.\n\n" + warnings)
                    .setPositiveButton("OK", null).show());
        } catch (IOException error) {
            Log.w(TAG, "Could not read icon compatibility report", error);
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            apply(context, draft[0], dialog);
        }));
        dialog.show();
    }

    private static void apply(Context context, boolean choice, AlertDialog dialog) {
        Context app = context.getApplicationContext();
        Runnable task = () -> {
            boolean saved = false;
            try {
                boolean old = selected(app);
                install(app, choice);
                if (!app.getSharedPreferences(PREFS, 0).edit().putString(KEY, choice ? "google_maps" : "waze").commit()) {
                    install(app, old);
                    throw new IOException("Could not save icon pack");
                }
                google = choice;
                saved = true;
                Log.i(TAG, "Icon pack saved: " + summary(app));
            } catch (Exception error) { Log.e(TAG, "Could not apply icon pack", error); }
            final boolean didSave = saved;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (didSave) { dialog.dismiss(); restart(context); }
                else {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Toast.makeText(context, "Could not apply icon pack. Please try again.", Toast.LENGTH_LONG).show();
                }
            });
        };
        try {
            Object queued = Class.forName("com.waze.NativeManager").getMethod("Post", Runnable.class).invoke(null, task);
            if (Boolean.FALSE.equals(queued)) throw new IllegalStateException("Map engine unavailable");
        } catch (Exception error) {
            Log.e(TAG, "Could not queue icon update", error);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            Toast.makeText(context, "Map engine is not ready. Please try again.", Toast.LENGTH_LONG).show();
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
            fill.setColor(0xFFFF9140);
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
            // A set of different icons.
            canvas.drawRoundRect(new RectF(3.5f, 3.5f, 10.75f, 10.75f), 1.75f, 1.75f, fill);
            canvas.drawRoundRect(new RectF(13.25f, 13.25f, 20.5f, 20.5f), 1.75f, 1.75f, fill);
            canvas.drawCircle(16.875f, 7.125f, 3.75f, fill);
            Path triangle = new Path();
            triangle.moveTo(7.125f, 14);
            triangle.lineTo(10.5f, 20);
            triangle.lineTo(3.75f, 20);
            triangle.close();
            canvas.drawPath(triangle, fill);
            canvas.drawPath(triangle, line);
            canvas.restore();
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
