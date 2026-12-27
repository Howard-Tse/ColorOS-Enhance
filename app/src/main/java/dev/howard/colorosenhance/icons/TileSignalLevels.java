package dev.howard.colorosenhance.icons;

import android.content.Context;
import android.os.Handler;

/** Panel-scoped consumer of the existing network callbacks. No icons or identifiers cross this boundary. */
public final class TileSignalLevels {
    private final Handler main;
    private final Runnable refresh;
    private StatusSignals source;
    private Context app;
    private int wifi = -1, cell = -1;

    public TileSignalLevels(Handler main, Runnable refresh) {
        this.main = main;
        this.refresh = refresh;
    }

    public void start(Context host) {
        if (source != null) return;
        app = host.getApplicationContext();
        if (app == null) return;
        source = new StatusSignals(main,this::publish);
        source.update(app,IconStyles.STOCK,true);
        publish();
    }

    public void stop() {
        StatusSignals previous = source;
        source = null;
        wifi = cell = -1;
        if (previous != null) previous.update(app, IconStyles.STOCK,false);
        app = null;
    }

    private void publish() {
        if (source == null) return;
        int w = source.route == StatusRoutes.Path.WIFI ? source.wifiLevel : -1;
        int id = source.data;
        int c = id < 0 || source.airplane || source.noSim || source.service(id).nativeOnly()
                ? -1 : source.service(id).bars(source.bars(id));
        if (wifi == w && cell == c) return;
        wifi = w;
        cell = c;
        refresh.run();
    }

    public int level(String spec) {
        return switch (spec) {
            case "wifi" -> wifi;
            case "cell" -> cell;
            default -> -1;
        };
    }
}
