package local.wazemaps.cluster;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Handler;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.*;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.model.*;
import androidx.core.graphics.drawable.IconCompat;

/** Drives the production extension through car library fixtures that carry the patch's hooks. */
public class ValidateClusterAlerts {
    static final class TestScreen extends Screen { TestScreen(CarContext context) { super(context); } }

    static final Context application = new Context();
    static final CarContext mainContext = new CarContext(application), clusterContext = new CarContext(application);
    static final TestScreen mainScreen = new TestScreen(mainContext), cluster = new TestScreen(clusterContext);
    static final ActionStrip strip = new ActionStrip();
    static final CarColor black = new CarColor();
    static final TravelEstimate estimate = new TravelEstimate();
    static final Step step = new Step(), next = new Step();
    static final Distance distance = new Distance();
    static final NavigationTemplate idle = new NavigationTemplate.Builder().setActionStrip(strip).build();
    static final NavigationTemplate turn = new NavigationTemplate.Builder().setActionStrip(strip).setBackgroundColor(black)
        .setDestinationTravelEstimate(estimate)
        .setNavigationInfo(new RoutingInfo.Builder().setCurrentStep(step, distance).setNextStep(next).build()).build();
    static final NavigationTemplate loading = new NavigationTemplate.Builder().setActionStrip(strip)
        .setNavigationInfo(new RoutingInfo.Builder().setLoading(true).build()).build();
    static final CarIcon icon = new CarIcon.Builder(IconCompat.createWithResource(mainContext, 42)).build();

    static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }

    static void mode(String value) {
        application.getSharedPreferences("morphe_cluster_alerts", 0).edit().putString("mode", value).apply();
    }

    /** The main screen's alert, with its buttons and the binder the car reports a close on. */
    static Alert alert(int id, String title, String subtitle, long duration, Object stub) {
        Alert.Builder builder = new Alert.Builder(id, CarText.create(title), duration).setIcon(icon).main(stub, 2);
        if (subtitle != null) builder.setSubtitle(CarText.create(subtitle));
        return builder.build();
    }

    static NavigationTemplate shownOnCluster(Template original) {
        Template result = ClusterAlerts.template(cluster, original);
        require(result instanceof NavigationTemplate, "Cluster template type changed");
        return (NavigationTemplate) result;
    }

    static void untouched(String label) {
        for (Template template : new Template[] {idle, turn, loading})
            require(ClusterAlerts.template(cluster, template) == template, "Cluster still shows an alert: " + label);
    }

    static MessageInfo message(Template original, String label) {
        NavigationTemplate result = shownOnCluster(original);
        require(result != original && result.getNavigationInfo() instanceof MessageInfo, "Alert is not in the turn card's place: " + label);
        require(result.getActionStrip() == strip, "Cluster template lost its action strip: " + label);
        return (MessageInfo) result.getNavigationInfo();
    }

    static CarIcon below(String label) {
        NavigationTemplate result = shownOnCluster(turn);
        require(result != turn && result.getNavigationInfo() instanceof RoutingInfo, "Turn card was replaced: " + label);
        RoutingInfo routing = (RoutingInfo) result.getNavigationInfo();
        require(routing.getCurrentStep() == step && routing.getCurrentDistance() == distance && routing.getNextStep() == next,
            "Turn card changed: " + label);
        require(result.getActionStrip() == strip && result.getBackgroundColor() == black && result.getDestinationTravelEstimate() == estimate,
            "Cluster template lost its other content: " + label);
        require(routing.getJunctionImage() != null && routing.getJunctionImage().getIcon().bitmap != null &&
            !routing.getJunctionImage().getIcon().bitmap.mutable, "Alert is not drawn below the turn card: " + label);
        return routing.getJunctionImage();
    }

    public static void main(String[] args) {
        Object stub = new Object(), otherStub = new Object();
        untouched("before any alert");
        ClusterAlerts.attach(cluster);
        untouched("attached without an alert");

        // Below the turn card while one is shown, otherwise in its place. Default placement.
        mainContext.manager.showAlert(alert(7, "Speed camera", "In 300 m", 8000, stub));
        require(mainContext.manager.shown.size() == 1 && mainContext.manager.shown.get(0).actions == 2, "Main alert changed");
        require(cluster.invalidations == 1 && mainScreen.invalidations == 0, "Cluster was not refreshed for a new alert");
        CarIcon card = below("default placement");
        require(Canvas.text.equals(java.util.List.of("Speed camera", "In 300 m")) , "Alert card text: " + Canvas.text);
        require(below("repeat request") == card, "Alert card was redrawn for an unchanged alert");
        MessageInfo info = message(idle, "no turn card");
        require(info.title.equals("Speed camera - In 300 m") && info.text == null && info.image == icon, "Alert content lost without a turn card");
        require(message(loading, "route still loading").title.equals("Speed camera - In 300 m"), "Alert lost while the route loads");
        require(ClusterAlerts.template(mainScreen, turn) == turn && ClusterAlerts.template(null, turn) == turn, "Another screen was changed");
        require(clusterContext.manager.shown.isEmpty(), "A car alert, which could carry buttons, was sent to the cluster");

        // Unchanged repeats do not refresh; new text for the same alert does.
        mainContext.manager.showAlert(alert(7, "Speed camera", "In 300 m", 8000, stub));
        require(cluster.invalidations == 1 && below("unchanged repeat") == card, "Unchanged alert refreshed the cluster");
        mainContext.manager.showAlert(alert(7, "Speed camera", "In 200 m", 8000, stub));
        require(cluster.invalidations == 2 && below("updated text") != card && Canvas.text.get(1).equals("In 200 m"), "Updated alert text not shown");

        // Dismissed by Waze: only the matching alert from the main screen clears the cluster.
        mainContext.manager.dismissAlert(8);
        clusterContext.manager.dismissAlert(7);
        below("unrelated dismissals");
        mainContext.manager.dismissAlert(7);
        require(cluster.invalidations == 3, "Cluster was not refreshed after the dismissal");
        untouched("dismissed by Waze");

        // Closed or answered on the main screen, or timed out there: the car reports it on the alert's binder.
        mainContext.manager.showAlert(alert(9, "Police ahead", null, 8000, stub));
        below("second alert");
        require(Canvas.text.equals(java.util.List.of("Police ahead")), "Alert card without detail: " + Canvas.text);
        ClusterAlerts.closed(otherStub);
        below("another alert's binder");
        ClusterAlerts.closed(stub);
        untouched("closed on the main screen");

        // A replacement alert is not cleared by the first alert's late close, and the timeout backstop removes it.
        mainContext.manager.showAlert(alert(10, "Hazard ahead", null, 8000, stub));
        mainContext.manager.showAlert(alert(11, "Speed camera", null, 5000, otherStub));
        ClusterAlerts.closed(stub);
        require(message(idle, "replacement alert").title.equals("Speed camera"), "Replacement alert lost");
        require(Handler.delayed.size() == 1 && Handler.delayed.get(0).delay == 6500, "Timeout backstop: " + Handler.delayed.size());
        Handler.delayed.get(0).task.run();
        untouched("timed out");
        mainContext.manager.showAlert(alert(12, "Hazard ahead", null, Integer.MAX_VALUE, stub));
        require(Handler.delayed.isEmpty(), "An alert without a timeout was given one");
        mainContext.manager.dismissAlert(12);

        // In place of the turn card.
        mode("replace");
        mainContext.manager.showAlert(alert(13, "Speed camera", "In 300 m", 8000, stub));
        require(message(turn, "replace placement").title.equals("Speed camera - In 300 m") && shownOnCluster(turn).getBackgroundColor() == black,
            "Turn card was not replaced");
        mainContext.manager.dismissAlert(13);
        untouched("replace placement dismissed");

        // Android Auto's own alert: no buttons, no callback, same lifetime.
        mode("native");
        mainContext.manager.showAlert(alert(14, "Speed camera", "In 300 m", 8000, stub));
        untouched("native placement keeps the template");
        require(clusterContext.manager.shown.size() == 1, "Cluster alert was not sent once");
        Alert copy = clusterContext.manager.shown.get(0);
        require(copy.getId() == 14 && copy.getTitle().toString().equals("Speed camera - In 300 m") && copy.getSubtitle() == null &&
            copy.getIcon() == icon && copy.getDurationMillis() == 8000 && copy.actions == 0 && copy.getCallbackDelegate() == null,
            "Cluster alert carries buttons or lost content");
        mainContext.manager.showAlert(alert(14, "Speed camera", "In 200 m", 8000, stub));
        require(clusterContext.manager.shown.size() == 2 && clusterContext.manager.dismissed.equals(java.util.List.of(7)),
            "Updated cluster alert was closed instead of replaced");
        ClusterAlerts.closed(stub);
        require(clusterContext.manager.dismissed.equals(java.util.List.of(7, 14)), "Cluster alert was not dismissed with the main alert");
        require(mainContext.manager.dismissed.equals(java.util.List.of(8, 7, 12, 13)), "A dismissal was sent to the main screen");

        // A cluster session that starts while an alert is open receives it.
        mainContext.manager.showAlert(alert(15, "Police ahead", null, 8000, stub));
        TestScreen second = new TestScreen(new CarContext(application));
        ClusterAlerts.attach(second);
        require(second.getCarContext().manager.shown.size() == 1 && second.getCarContext().manager.shown.get(0).getId() == 15,
            "New cluster session missed the open alert");
        mainContext.manager.dismissAlert(15);
        require(second.getCarContext().manager.dismissed.equals(java.util.List.of(15)), "New cluster session kept the alert");
        mode("below");
        mainContext.manager.showAlert(alert(16, "Police ahead", null, 8000, stub));
        require(ClusterAlerts.template(cluster, turn) == turn && ClusterAlerts.template(second, idle) != idle, "Alert followed the old cluster session");
        mainContext.manager.dismissAlert(16);

        // Without a route Waze sends the cluster an empty template. Every placement still shows the alert and clears it.
        for (String placement : new String[] {"below", "replace"}) {
            mode(placement);
            mainContext.manager.showAlert(alert(18, "Police ahead", "In 500 m", 8000, stub));
            Template shown = ClusterAlerts.template(second, idle);
            require(shown instanceof NavigationTemplate && ((NavigationTemplate) shown).getNavigationInfo() instanceof MessageInfo,
                "No alert without a route: " + placement);
            MessageInfo sentCard = (MessageInfo) ((NavigationTemplate) shown).getNavigationInfo();
            require(sentCard.title.equals("Police ahead - In 500 m") && sentCard.text == null && ((NavigationTemplate) shown).getActionStrip() == strip,
                "Alert content lost without a route: " + placement);
            ClusterAlerts.closed(stub);
            require(ClusterAlerts.template(second, idle) == idle, "Alert stayed on the cluster without a route: " + placement);
        }
        mode("native");
        int sent = second.getCarContext().manager.shown.size();
        mainContext.manager.showAlert(alert(19, "Police ahead", null, 8000, stub));
        require(ClusterAlerts.template(second, idle) == idle && second.getCarContext().manager.shown.size() == sent + 1 &&
            second.getCarContext().manager.shown.get(sent).actions == 0, "No Android Auto alert without a route");
        mainContext.manager.dismissAlert(19);
        require(second.getCarContext().manager.dismissed.equals(java.util.List.of(15, 19)), "Android Auto alert stayed without a route");

        // The car gives the cluster only to an app that reports navigation, so without a route an open alert reports it.
        NavigationManager navigation = new NavigationManager();
        navigation.setNavigationManagerCallback(new Object());
        mode("below");
        mainContext.manager.showAlert(alert(20, "Police ahead", null, 8000, stub));
        require(navigation.navigating && navigation.starts == 1, "Cluster was not requested without a route");
        mainContext.manager.showAlert(alert(21, "Hazard ahead", null, 8000, stub));
        require(navigation.navigating && navigation.starts == 1 && navigation.ends == 0, "Cluster was given up between two alerts");
        ClusterAlerts.closed(stub);
        require(!navigation.navigating && navigation.ends == 1, "Cluster was kept after the alert closed");
        // Waze's own route is left alone.
        navigation.navigationStarted();
        mainContext.manager.showAlert(alert(22, "Police ahead", null, 8000, stub));
        ClusterAlerts.closed(stub);
        require(navigation.navigating && navigation.starts == 2 && navigation.ends == 1, "Waze's route was ended with the alert");
        // A route that ends under an open alert: the alert takes the cluster back once Waze's call is through.
        mainContext.manager.showAlert(alert(23, "Police ahead", null, 8000, stub));
        navigation.navigationEnded();
        Handler.Delayed again = Handler.delayed.stream().filter(item -> item.delay == 0).findFirst().orElse(null);
        require(!navigation.navigating && navigation.ends == 2 && again != null, "No new request after the route ended under an alert");
        Handler.delayed.remove(again);
        again.task.run();
        require(navigation.navigating && navigation.starts == 3, "Cluster was not requested again after the route ended");
        ClusterAlerts.closed(stub);
        require(!navigation.navigating && navigation.ends == 3, "Cluster was kept after the route and the alert ended");
        // A route that starts under an open alert keeps the cluster when the alert closes.
        mainContext.manager.showAlert(alert(24, "Police ahead", null, 8000, stub));
        navigation.navigationStarted();
        ClusterAlerts.closed(stub);
        require(navigation.navigating && navigation.starts == 4 && navigation.ends == 3, "A route started under an alert was ended");
        navigation.navigationEnded();
        require(navigation.ends == 4 && Handler.delayed.stream().noneMatch(item -> item.delay == 0), "Cluster requested with no alert open");
        // Switched off, by its own choice or with the alerts.
        application.getSharedPreferences("morphe_cluster_alerts", 0).edit().putBoolean("without_route", false).apply();
        mainContext.manager.showAlert(alert(25, "Police ahead", null, 8000, stub));
        require(!navigation.navigating && navigation.starts == 4 && ClusterAlerts.template(second, idle) != idle, "Cluster requested while that is switched off");
        ClusterAlerts.closed(stub);
        application.getSharedPreferences("morphe_cluster_alerts", 0).edit().putBoolean("without_route", true).apply();
        mode("off");
        mainContext.manager.showAlert(alert(26, "Police ahead", null, 8000, stub));
        require(!navigation.navigating && navigation.starts == 4, "Cluster requested while alerts are off");
        ClusterAlerts.closed(stub);

        // Off.
        mode("off");
        int refreshes = second.invalidations;
        sent = second.getCarContext().manager.shown.size();
        mainContext.manager.showAlert(alert(17, "Speed camera", null, 8000, stub));
        require(ClusterAlerts.template(second, turn) == turn && second.invalidations == refreshes && second.getCarContext().manager.shown.size() == sent,
            "Alert shown while switched off");
        mainContext.manager.dismissAlert(17);
        System.out.println("PASS cluster alerts: below/in place of the turn card, no buttons, text updates, Waze dismissal, main-screen close, timeout, Android Auto alert, new session, no route, cluster request without a route, off");
    }
}
