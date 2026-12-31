package local.wazemaps.cluster;

import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;

/** Map display row that chooses how alerts are mirrored to the instrument cluster. */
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

    public static String summary(Context context) {
        String mode = mode(context);
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(mode)) return LABELS[i];
        return LABELS[0];
    }

    public static View decorate(View original) {
        if (original == null) return null;
        try {
            if (!"map_mode".equals(original.getTag()) && !"morphe_map_mode".equals(original.getTag())) return original;
            if (original.findViewWithTag("morphe_cluster_alerts") != null) return original;
            Context context = original.getContext();
            Class<?> type = Class.forName("com.waze.settings.tree.views.WazeSettingsView");
            View row = (View) type.getConstructor(Context.class).newInstance(context);
            type.getMethod("N", String.class).invoke(row, "Cluster alerts");
            type.getMethod("P", String.class).invoke(row, summary(context));
            type.getMethod("B", int.class).invoke(row, 1);
            row.setTag("morphe_cluster_alerts");
            row.setOnClickListener(view -> show(context, row));
            boolean wrapped = "morphe_map_mode".equals(original.getTag());
            LinearLayout container = wrapped ? (LinearLayout) original : new LinearLayout(context);
            container.setOrientation(LinearLayout.VERTICAL);
            container.setTag("morphe_map_mode");
            if (!wrapped) container.addView(original, new LinearLayout.LayoutParams(-1, -2));
            // After the theme, icon and alert distance rows; before Android Auto setup.
            int position = 1;
            for (String tag : new String[] {"morphe_themes", "morphe_icon_pack", "morphe_alert_distance"})
                if (container.findViewWithTag(tag) != null) position++;
            container.addView(row, position, new LinearLayout.LayoutParams(-1, -2));
            return container;
        } catch (Exception error) {
            Log.e("MorpheClusterAlerts", "Could not add cluster alert setting", error);
            return original;
        }
    }

    private static void show(Context context, View row) {
        String mode = mode(context);
        int checked = 0;
        for (int i = 0; i < MODES.length; i++) if (MODES[i].equals(mode)) checked = i;
        new AlertDialog.Builder(context).setTitle("Cluster alerts")
            .setSingleChoiceItems(LABELS, checked, (dialog, which) -> {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("mode", MODES[which]).apply();
                try { row.getClass().getMethod("P", String.class).invoke(row, LABELS[which]); }
                catch (Exception error) { Log.e("MorpheClusterAlerts", "Could not update cluster alert label", error); }
                dialog.dismiss();
            })
            .setNegativeButton("Cancel", null).show();
    }
}
