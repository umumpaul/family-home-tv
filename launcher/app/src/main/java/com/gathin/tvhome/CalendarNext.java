package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * calendar_panel (config.xml or a theme): the calendar app's Up next rows on Home, from an add-on such as Family
 * Calendar. The launcher only reads what the add-on publishes and stays offline; the add-on fetches the calendars.
 * Contract: docs/modules.md.
 */
final class CalendarNext {
    static final String META = "com.gathin.tvhome.calendar";
    static final long REFRESH_MS = 5 * 60_000L;   // Home asks again every five minutes, as the add-on's page says
    private static final String[] COLUMNS = {"when", "title", "color"};

    private final Context ctx;
    private final Uri uri;
    private final Handler main;
    private final Runnable onChange;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ContentObserver observer;
    private boolean watching;
    private List<Row> rows = Collections.emptyList();

    private CalendarNext(Context ctx, Uri uri, Handler main, Runnable onChange) {
        this.ctx = ctx;
        this.uri = uri;
        this.main = main;
        this.onChange = onChange;
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                read();
            }
        };
    }

    /**
     * Null when the key is empty, the package is not installed, or it names no provider of its own in a
     * {@value #META} meta-data. Naming the package is the owner's opt-in.
     */
    static CalendarNext create(Context ctx, String pkg, Handler main, Runnable onChange) {
        if (pkg == null || pkg.trim().isEmpty()) return null;
        try {
            PackageManager pm = ctx.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg.trim(), PackageManager.GET_META_DATA);
            String authority = info.metaData == null ? null : info.metaData.getString(META);
            if (authority == null || authority.trim().isEmpty()) return null;
            // The provider must be the named package's own, not another app's that claims the authority.
            ProviderInfo provider = pm.resolveContentProvider(authority.trim(), 0);
            if (provider == null || !pkg.trim().equals(provider.packageName)) return null;
            Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(authority.trim())
                    .appendPath("upcoming").build();
            return new CalendarNext(ctx, uri, main, onChange);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Home is on screen: read now, watch for changes, and ask again every five minutes. */
    void start() {
        if (!watching) {
            try {
                ctx.getContentResolver().registerContentObserver(uri, false, observer);
                watching = true;
            } catch (SecurityException e) {
                // The add-on's provider went away; the panel keeps what it had.
            }
        }
        read();
        main.removeCallbacks(tick);
        main.postDelayed(tick, REFRESH_MS);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            read();
            if (watching) main.postDelayed(this, REFRESH_MS);
        }
    };

    /** Home is off screen: nothing runs until it is back. */
    void stop() {
        if (watching) ctx.getContentResolver().unregisterContentObserver(observer);
        watching = false;
        main.removeCallbacks(tick);
    }

    void shutdown() {
        stop();
        io.shutdownNow();
    }

    /** One query off the main thread (the provider lives in the add-on's process), then onChange on the main thread. */
    void read() {
        try {
            io.execute(() -> {
                List<Object[]> raw = new ArrayList<>();
                try (Cursor c = ctx.getContentResolver().query(uri, COLUMNS, null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        raw.add(new Object[] {c.getString(0), c.getString(1), c.getInt(2)});
                    }
                } catch (RuntimeException gone) {
                    // Uninstalled or crashed mid-query: keep what is on screen.
                    return;
                }
                List<Row> parsed = fromRows(raw);
                main.post(() -> {
                    rows = parsed;
                    onChange.run();
                });
            });
        } catch (RejectedExecutionException shutDown) {
            // Home is being destroyed.
        }
    }

    List<Row> rows() {
        return rows;
    }

    /** Up to three rows with a time and a title; a row missing either is skipped, and the list is capped at three. */
    static List<Row> fromRows(List<Object[]> raw) {
        List<Row> out = new ArrayList<>();
        for (Object[] r : raw) {
            if (out.size() == 3) break;
            if (!(r[0] instanceof String) || ((String) r[0]).trim().isEmpty()) continue;
            if (!(r[1] instanceof String) || ((String) r[1]).trim().isEmpty()) continue;
            int color = r[2] instanceof Number ? ((Number) r[2]).intValue() : 0xFFFFFFFF;
            out.add(new Row(((String) r[0]).trim(), ((String) r[1]).trim(), color));
        }
        return out;
    }

    /** One Up next row: "5:00 PM" / "Tomorrow 9:00 AM" / "Sat", the title, and the calendar's colour (ARGB). */
    static final class Row {
        final String when, title;
        final int color;

        Row(String when, String title, int color) {
            this.when = when;
            this.title = title;
            this.color = color;
        }
    }
}
