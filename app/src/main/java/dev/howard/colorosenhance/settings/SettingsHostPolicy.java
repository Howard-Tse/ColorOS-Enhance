package dev.howard.colorosenhance.settings;
import android.content.Intent;
import android.os.Bundle;
import java.util.Objects;
final class SettingsHostPolicy {
    static String route(String className,Intent intent,Bundle arguments) {
        if(!SettingsRoutes.accepts(className,intent)) return null;
        String route=SettingsRoutes.route(arguments);
        Bundle requested = intent.getBundleExtra(":settings:show_fragment_args");
        return route != null && route.equals(SettingsRoutes.route(requested))
                && Objects.equals(SettingsRoutes.appPackage(arguments), SettingsRoutes.appPackage(requested)) ? route : null;
    }
}
