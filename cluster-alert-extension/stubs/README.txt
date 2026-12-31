Compile-only declarations of the Android for Cars App Library calls used by ClusterAlerts.
They are never packaged: the extension links against the library Waze already ships, and the
patch checks every one of these references against the target APK before it is applied.
