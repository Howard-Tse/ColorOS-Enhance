package dev.howard.colorosenhance.navigation;

/** Resting handle visibility when the desktop hide option is enabled. */
final class NavigationHandleVisibility {
    private NavigationHandleVisibility() { }

    static boolean hideAtRest(boolean home, boolean returningHome, boolean overview, boolean iosOverview,
                              boolean carriedByApp, boolean alreadyHidden) {
        if (returningHome) return true;
        // Launcher can take focus and set the Overview flags while the app is still under the finger.
        if (carriedByApp) return home && iosOverview && alreadyHidden;
        if (overview) return home && iosOverview;
        return home;
    }
}
