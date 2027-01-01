package local.wazemaps.cluster;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import androidx.car.app.AppManager;
import androidx.car.app.Screen;
import androidx.car.app.model.Alert;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarText;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.model.MessageInfo;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.RoutingInfo;
import androidx.core.graphics.drawable.IconCompat;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;

/**
 * Mirrors the alert Waze shows on the main Android Auto screen to the instrument cluster.
 *
 * The cluster cannot be touched, so the copy has no buttons. It is removed when Waze dismisses
 * the main alert, when the driver closes it on the main screen, and when it times out.
 *
 * Android Auto hands the cluster to a navigation app only while the app reports navigation. Without a
 * route Waze reports none, so for as long as an alert is open this class reports it instead.
 */
public final class ClusterAlerts {
    private static final String TAG = "MorpheClusterAlerts";
    /** Backstop for a main alert whose timeout the car never reports. */
    private static final long GRACE_MS = 1500;
    private static final int CARD_WIDTH = 640, CARD_HEIGHT = 200;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final class Shown {
        int id;
        AppManager source;
        Object callback;
        String title, subtitle;
        CarIcon icon, card;
        long duration;
        /** The cluster AppManager that is showing Android Auto's own copy, if any. */
        AppManager mirrored;
        /** Whether that copy already has this alert's text. */
        boolean sent;
        final Runnable expire = () -> { if (current == this) clear(); };

        /** Everything in one line: clusters draw only the first line, which Waze often uses for the distance alone. */
        String headline() { return subtitle.isEmpty() ? title : title + " - " + subtitle; }

        boolean sameContent(Shown other) {
            return id == other.id && title.equals(other.title) && subtitle.equals(other.subtitle);
        }
    }

    // All state is confined to the main thread, where the car library calls the app.
    private static WeakReference<Screen> cluster = new WeakReference<>(null);
    private static Shown current;
    private static boolean mirroring;
    private static WeakReference<NavigationManager> navigation = new WeakReference<>(null);
    private static Context application;
    /** Whether Waze itself has told the car that it is navigating. */
    private static boolean routed;
    /** The manager this class has reported navigation on, to get the cluster for an alert. */
    private static NavigationManager claimed;
    private static boolean claiming;
    private static final Runnable RECLAIM = () -> onMain(ClusterAlerts::claim);

    private ClusterAlerts() { }

    private static void onMain(Runnable task) {
        Runnable guarded = () -> {
            try { task.run(); } catch (Throwable error) { Log.e(TAG, "Cluster alert update failed", error); }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) guarded.run(); else MAIN.post(guarded);
    }

    private static String text(CarText value) {
        if (value == null) return "";
        String text = value.toString();
        return text == null ? "" : text.trim();
    }

    /** The binder the car calls when the driver closes the alert or it times out. */
    private static Object callbackOf(Alert alert) {
        Object delegate = alert.getCallbackDelegate();
        if (delegate == null) return null;
        try {
            // Part of the library's wire format, so the name survives Waze's shrinker.
            Field field = delegate.getClass().getDeclaredField("mCallback");
            field.setAccessible(true);
            return field.get(delegate);
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(TAG, "Alert callback is not readable; any closed alert will clear the cluster", error);
            return null;
        }
    }

    private static Screen screen() { return cluster.get(); }

    private static AppManager manager(Screen screen) {
        return screen.getCarContext().getCarService(AppManager.class);
    }

    /** Hooked after the cluster screen's superclass constructor. */
    public static void attach(Screen screen) {
        onMain(() -> {
            cluster = new WeakReference<>(screen);
            // A copy sent to an earlier cluster session is gone with that session.
            if (current != null) { current.mirrored = null; current.sent = false; }
            // The first template request picks up a card; Android Auto's own alert has to be sent.
            MAIN.post(() -> onMain(ClusterAlerts::present));
        });
    }

    /** Hooked at the start of NavigationManager.setNavigationManagerCallback. */
    public static void navigation(NavigationManager manager) {
        if (manager != null) onMain(() -> navigation = new WeakReference<>(manager));
    }

    /** Hooked at the start of NavigationManager.navigationStarted. */
    public static void started(NavigationManager manager) { navigating(manager, true); }

    /** Hooked at the start of NavigationManager.navigationEnded. */
    public static void ended(NavigationManager manager) { navigating(manager, false); }

    private static void navigating(NavigationManager manager, boolean started) {
        if (manager == null) return;
        onMain(() -> {
            if (claiming) return;
            navigation = new WeakReference<>(manager);
            routed = started;
            // Waze's own report replaces this class's: a started route keeps the cluster, an ended one gives it up.
            claimed = null;
            // An alert that is still open when the route ends needs the cluster again, once Waze's call is through.
            MAIN.removeCallbacks(RECLAIM);
            if (!started && current != null) MAIN.postDelayed(RECLAIM, 0);
        });
    }

    /** Reports navigation to the car for an alert that is open while Waze has no route. */
    private static void claim() {
        NavigationManager manager = navigation.get();
        if (current == null || routed || claimed != null || manager == null || application == null) return;
        if (ClusterAlertSettings.OFF.equals(ClusterAlertSettings.mode(application)) || !ClusterAlertSettings.withoutRoute(application)) return;
        claiming = true;
        try {
            manager.navigationStarted();
            claimed = manager;
        } catch (RuntimeException error) {
            Log.w(TAG, "Could not get the cluster without a route", error);
        } finally {
            claiming = false;
        }
    }

    private static void release() {
        NavigationManager manager = claimed;
        claimed = null;
        if (manager == null || routed) return;
        claiming = true;
        try { manager.navigationEnded(); }
        catch (RuntimeException error) { Log.w(TAG, "Could not give the cluster back", error); }
        finally { claiming = false; }
    }

    /** Hooked at the start of AppManager.showAlert. */
    public static void shown(AppManager source, Alert alert) {
        if (source == null || alert == null) return;
        onMain(() -> {
            if (mirroring) return;
            Screen screen = screen();
            if (screen != null && manager(screen) == source) return;
            Shown next = new Shown();
            next.id = alert.getId();
            next.source = source;
            next.callback = callbackOf(alert);
            next.title = text(alert.getTitle());
            next.subtitle = text(alert.getSubtitle());
            next.icon = alert.getIcon();
            next.duration = alert.getDurationMillis();
            if (next.title.isEmpty()) return;
            Shown previous = current;
            if (previous != null) MAIN.removeCallbacks(previous.expire);
            boolean updated = previous != null && previous.source == source && previous.id == next.id;
            boolean unchanged = updated && previous.sameContent(next);
            if (updated) {
                // The same alert with new text replaces its copy in place instead of closing it first.
                next.mirrored = previous.mirrored;
                next.sent = unchanged && previous.sent;
                if (unchanged) next.card = previous.card;
            } else if (previous != null) {
                withdraw(previous);
            }
            current = next;
            if (next.duration > 0 && next.duration < Integer.MAX_VALUE) MAIN.postDelayed(next.expire, next.duration + GRACE_MS);
            claim();
            if (!unchanged) present();
        });
    }

    /** Hooked at the start of AppManager.dismissAlert. */
    public static void dismissed(AppManager source, int id) {
        onMain(() -> {
            Shown alert = current;
            if (alert != null && alert.source == source && alert.id == id) clear();
        });
    }

    /** Hooked where the car reports that the driver closed an alert or that it timed out. */
    public static void closed(Object callback) {
        onMain(() -> {
            Shown alert = current;
            if (alert != null && (alert.callback == null || alert.callback == callback)) clear();
        });
    }

    private static void clear() {
        Shown alert = current;
        if (alert == null) return;
        current = null;
        MAIN.removeCallbacks(alert.expire);
        withdraw(alert);
        refresh();
        release();
    }

    private static void withdraw(Shown alert) {
        AppManager target = alert.mirrored;
        alert.mirrored = null;
        alert.sent = false;
        if (target == null) return;
        try { target.dismissAlert(alert.id); }
        catch (RuntimeException error) { Log.w(TAG, "Could not dismiss the cluster alert", error); }
    }

    private static void refresh() {
        Screen screen = screen();
        if (screen == null) return;
        try { screen.invalidate(); }
        catch (RuntimeException error) { Log.w(TAG, "Could not refresh the cluster", error); }
    }

    private static void present() {
        Shown alert = current;
        Screen screen = screen();
        if (alert == null || screen == null) return;
        String mode = ClusterAlertSettings.mode(screen.getCarContext());
        if (ClusterAlertSettings.NATIVE.equals(mode)) {
            if (alert.sent) return;
            long duration = alert.duration > 0 ? alert.duration : Integer.MAX_VALUE;
            Alert.Builder builder = new Alert.Builder(alert.id, CarText.create(alert.headline()), duration);
            if (alert.icon != null) builder.setIcon(alert.icon);
            AppManager target = manager(screen);
            mirroring = true;
            try {
                target.showAlert(builder.build());
                alert.mirrored = target;
                alert.sent = true;
            } finally {
                mirroring = false;
            }
        } else if (!ClusterAlertSettings.OFF.equals(mode)) {
            refresh();
        }
    }

    /** Hooked on the template every screen returns; only the attached cluster screen is changed. */
    public static Template template(Screen screen, Template template) {
        try {
            // Every screen passes here, so the main screen supplies the settings before the first alert.
            if (application == null && screen != null) {
                // Called on the platform type: the car library's context only inherits this method.
                Context context = screen.getCarContext();
                application = context.getApplicationContext();
            }
            Shown alert = current;
            if (alert == null || screen == null || screen != screen() || !(template instanceof NavigationTemplate)) return template;
            String mode = ClusterAlertSettings.mode(screen.getCarContext());
            if (ClusterAlertSettings.OFF.equals(mode) || ClusterAlertSettings.NATIVE.equals(mode)) return template;
            return decorate((NavigationTemplate) template, alert, ClusterAlertSettings.BELOW.equals(mode), screen.getCarContext());
        } catch (Throwable error) {
            Log.e(TAG, "Could not add the alert to the cluster", error);
            return template;
        }
    }

    private static NavigationTemplate decorate(NavigationTemplate original, Shown alert, boolean below, Context context) {
        NavigationTemplate.Builder builder = new NavigationTemplate.Builder();
        if (original.getBackgroundColor() != null) builder.setBackgroundColor(original.getBackgroundColor());
        if (original.getActionStrip() != null) builder.setActionStrip(original.getActionStrip());
        if (original.getMapActionStrip() != null) builder.setMapActionStrip(original.getMapActionStrip());
        if (original.getDestinationTravelEstimate() != null) builder.setDestinationTravelEstimate(original.getDestinationTravelEstimate());
        NavigationTemplate.NavigationInfo info = original.getNavigationInfo();
        RoutingInfo turn = info instanceof RoutingInfo ? (RoutingInfo) info : null;
        if (below && turn != null && !turn.isLoading() && turn.getCurrentStep() != null && turn.getCurrentDistance() != null) {
            if (alert.card == null) alert.card = card(alert, context);
            RoutingInfo.Builder routing = new RoutingInfo.Builder().setCurrentStep(turn.getCurrentStep(), turn.getCurrentDistance());
            if (turn.getNextStep() != null) routing.setNextStep(turn.getNextStep());
            builder.setNavigationInfo(routing.setJunctionImage(alert.card).build());
        } else {
            builder.setNavigationInfo(message(alert, alert.icon));
        }
        return builder.build();
    }

    private static MessageInfo message(Shown alert, CarIcon icon) {
        MessageInfo.Builder message = new MessageInfo.Builder(alert.headline());
        if (icon == null) return message.build();
        try { return message.setImage(icon).build(); }
        catch (RuntimeException rejected) { return message(alert, null); }
    }

    /** The alert drawn as one picture, which the car shows under the turn card. */
    private static CarIcon card(Shown alert, Context context) {
        Bitmap bitmap = Bitmap.createBitmap(CARD_WIDTH, CARD_HEIGHT, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFF202124);
        int padding = 32, left = padding;
        Drawable drawable = null;
        try {
            if (alert.icon != null && alert.icon.getIcon() != null) drawable = alert.icon.getIcon().loadDrawable(context);
        } catch (RuntimeException error) {
            Log.w(TAG, "Alert icon could not be drawn", error);
        }
        if (drawable != null) {
            int size = CARD_HEIGHT - 2 * padding;
            drawable.setBounds(left, padding, left + size, padding + size);
            drawable.draw(canvas);
            left += size + padding;
        }
        float width = CARD_WIDTH - left - padding;
        TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        title.setColor(0xFFFFFFFF);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(54);
        TextPaint detail = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        detail.setColor(0xFFBDC1C6);
        detail.setTextSize(42);
        String first = TextUtils.ellipsize(alert.title, title, width, TextUtils.TruncateAt.END).toString();
        if (alert.subtitle.isEmpty()) {
            canvas.drawText(first, left, CARD_HEIGHT / 2f - (title.ascent() + title.descent()) / 2f, title);
        } else {
            String second = TextUtils.ellipsize(alert.subtitle, detail, width, TextUtils.TruncateAt.END).toString();
            canvas.drawText(first, left, CARD_HEIGHT / 2f - 10, title);
            canvas.drawText(second, left, CARD_HEIGHT / 2f + 10 - detail.ascent(), detail);
        }
        // An immutable bitmap is shared with the car instead of being copied into every template.
        Bitmap shared = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        bitmap.recycle();
        return new CarIcon.Builder(IconCompat.createWithBitmap(shared)).build();
    }
}
