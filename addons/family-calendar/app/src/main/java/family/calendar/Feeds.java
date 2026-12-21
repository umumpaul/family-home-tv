package family.calendar;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The family's calendars, as set up on the TV (Settings, and Add calendar from a phone), kept in the app's own
 * storage as calendars.json. Before any is added the page shows the example week in assets/demo. Each feed is
 * fetched at most every {@link #REFRESH_MS} and its last copy kept, so the page opens at once and still works when
 * the internet is down.
 */
final class Feeds {
    static final long REFRESH_MS = 15 * 60_000L;
    private static final int TIMEOUT_MS = 15_000;
    /** A Google feed with years of history is a few MB; anything far past that is not a calendar. */
    private static final int MAX_BYTES = 20 * 1024 * 1024;
    private static final String SAVED = "calendars.json";

    /** The colours a calendar can have, in the concept's soft tones, and their names. */
    static final int[] PALETTE = {0xFFF2B872, 0xFF7CC8EE, 0xFF9BD8A0, 0xFFC2A3E8, 0xFFF08A8A, 0xFFF2DC72,
            0xFF6FD6C6, 0xFFF2A3CF, 0xFFC9D1DA};
    static final int[] PALETTE_NAMES = {R.string.color_peach, R.string.color_sky, R.string.color_mint,
            R.string.color_lavender, R.string.color_coral, R.string.color_sun, R.string.color_teal,
            R.string.color_pink, R.string.color_silver};

    /**
     * One calendar: its name in the legend, its colour, where its iCal feed is, whether the legend shows it, and
     * whether it is on at all. A calendar turned off keeps its place and settings but shows nothing, is left out of
     * the legend and is not fetched.
     */
    static final class Calendar {
        final String name;
        final int color;
        final String url;
        final boolean legend;
        final boolean enabled;

        Calendar(String name, int color, String url, boolean legend, boolean enabled) {
            this.name = name;
            this.color = color;
            this.url = url;
            this.legend = legend;
            this.enabled = enabled;
        }

        Calendar named(String n) {
            return new Calendar(n, color, url, legend, enabled);
        }

        Calendar colored(int c) {
            return new Calendar(name, c, url, legend, enabled);
        }

        Calendar inLegend(boolean l) {
            return new Calendar(name, color, url, l, enabled);
        }

        Calendar turned(boolean on) {
            return new Calendar(name, color, url, legend, on);
        }
    }

    final String title;
    /** The example week is shown: no calendar was ever added, or demo mode is on. */
    final boolean example;
    /** Demo mode: the example week stands in for the saved calendars, which are kept as they are. */
    final boolean demo;
    final List<Calendar> calendars;
    /** The calendar whose days are holidays (Settings, Highlight holidays), as its place in calendars; -1 for none. */
    final int holidays;

    private Feeds(String title, boolean example, boolean demo, List<Calendar> calendars, int holidays) {
        this.title = title;
        this.example = example;
        this.demo = demo;
        this.calendars = calendars;
        this.holidays = holidays;
    }

    /** Settings, Highlight holidays: the chosen calendar's link, or "" for none. */
    static String holidayLink(Context context) {
        return context.getSharedPreferences("app", Context.MODE_PRIVATE).getString("holidays", "");
    }

    static void setHolidayLink(Context context, String url) {
        context.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putString("holidays", url).apply();
    }

    /**
     * Demo mode, for screenshots: the example family's week everywhere (the page, the Calendars list, Home's line and
     * panel) instead of the saved calendars, which nothing then changes. There is no switch on the TV; it is set from
     * a computer with am start -n local.familycalendar/.CalendarActivity --ez demo true (false to leave it).
     */
    static boolean demo(Context context) {
        return context.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("demo", false);
    }

    static void setDemo(Context context, boolean on) {
        context.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("demo", on).apply();
    }

    /** The saved calendars, or the example week when none was ever added or in demo mode. */
    static Feeds load(Context context) throws IOException, JSONException {
        File saved = new File(context.getFilesDir(), SAVED);
        boolean demo = demo(context);
        boolean example = demo || !saved.exists();
        String json = example ? asset(context, "demo/feeds.json") : read(saved);
        JSONObject root = new JSONObject(json);
        JSONArray list = root.getJSONArray("calendars");
        List<Calendar> calendars = new ArrayList<>();
        int holidays = -1;
        String holidayLink = holidayLink(context);
        for (int i = 0; i < list.length(); i++) {
            JSONObject c = list.getJSONObject(i);
            calendars.add(new Calendar(c.optString("name", ""), color(c.optString("color", "")), c.getString("url"),
                    c.optBoolean("legend", true), c.optBoolean("enabled", true)));
            // The example marks its own holidays calendar; otherwise it is the one chosen in Settings, by its link.
            boolean isHolidays = example ? c.optBoolean("holidays", false) : c.getString("url").equals(holidayLink);
            if (isHolidays && holidays < 0) holidays = i;
        }
        return new Feeds(root.optString("title", context.getString(R.string.default_title)), example, demo, calendars,
                holidays);
    }

    /**
     * The saved calendars only: empty before the first is added (the example is not editable); in demo mode the
     * example's, so the Calendars list can be shown, but nothing done to them is kept.
     */
    static List<Calendar> saved(Context context) {
        try {
            Feeds f = load(context);
            return f.example && !f.demo ? new ArrayList<>() : new ArrayList<>(f.calendars);
        } catch (IOException | JSONException e) {
            return new ArrayList<>();
        }
    }

    /** Replaces the saved calendars, written whole or not at all, and drops the copies of removed ones. */
    static synchronized void save(Context context, List<Calendar> calendars) throws IOException {
        if (demo(context)) return;   // demo mode never touches the saved calendars or their copies
        JSONArray list = new JSONArray();
        Set<String> keep = new HashSet<>();
        try {
            for (Calendar c : calendars) {
                list.put(new JSONObject().put("name", c.name).put("color", String.format(java.util.Locale.ROOT, "#%06X", c.color & 0xFFFFFF))
                        .put("url", c.url).put("legend", c.legend).put("enabled", c.enabled));
                keep.add(copyName(c.url));
            }
            byte[] data = new JSONObject().put("calendars", list).toString(2).getBytes(StandardCharsets.UTF_8);
            File part = new File(context.getFilesDir(), SAVED + ".part");
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(data);
            }
            if (!part.renameTo(new File(context.getFilesDir(), SAVED))) throw new IOException("could not save");
        } catch (JSONException e) {
            throw new IOException(e);
        }
        File[] files = context.getFilesDir().listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.getName().startsWith("feed-") && !keep.contains(f.getName())) f.delete();
        }
    }

    /** A #RRGGBB colour, or the first of the palette for anything else. */
    static int color(String hex) {
        if (hex.matches("#[0-9A-Fa-f]{6}")) return 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
        return PALETTE[0];
    }

    /** Fetches every feed whose copy is older than REFRESH_MS. Blocking. False when any of them failed. */
    boolean refresh(Context context) {
        return refresh(context, false);
    }

    /** Fetches every feed, or with now only those older than REFRESH_MS. Blocking. False when any of them failed. */
    boolean refresh(Context context, boolean now) {
        boolean ok = true;
        for (Calendar c : calendars) {
            if (!c.enabled || c.url.startsWith("asset:")) continue;
            File copy = copy(context, c.url);
            if (!now && System.currentTimeMillis() - copy.lastModified() < REFRESH_MS) continue;
            try {
                download(c.url, copy);
            } catch (IOException e) {
                ok = false;
            }
        }
        return ok;
    }

    /** Fetches one link now, keeping the copy: how Add calendar checks that a pasted link is a calendar. Blocking. */
    static void fetch(Context context, String url) throws IOException {
        download(url, copy(context, url));
    }

    /** When the oldest feed copy was fetched, in milliseconds; 0 when one was never fetched; now for the example. */
    long updated(Context context) {
        long oldest = Long.MAX_VALUE;
        for (Calendar c : calendars) {
            if (!c.enabled || c.url.startsWith("asset:")) continue;
            File copy = copy(context, c.url);
            oldest = Math.min(oldest, copy.exists() ? copy.lastModified() : 0);
        }
        return oldest == Long.MAX_VALUE ? System.currentTimeMillis() : oldest;
    }

    /**
     * Every occurrence on the days from..to, from each calendar that is on, read from its feed's last copy. A feed
     * that can't be read is skipped.
     */
    List<Ics.Event> events(Context context, LocalDate from, LocalDate to, ZoneId zone) {
        List<Ics.Event> out = new ArrayList<>();
        for (int i = 0; i < calendars.size(); i++) {
            Calendar c = calendars.get(i);
            if (!c.enabled) continue;
            try (BufferedReader in = new BufferedReader(reader(context, c))) {
                out.addAll(Ics.read(in, i, from, to, zone));
            } catch (IOException | RuntimeException e) {
                // not fetched yet, or not a calendar: the others still show
            }
        }
        return out;
    }

    private static Reader reader(Context context, Calendar c) throws IOException {
        InputStream in = c.url.startsWith("asset:")
                ? context.getAssets().open(c.url.substring("asset:".length()))
                : new FileInputStream(copy(context, c.url));
        return new InputStreamReader(in, StandardCharsets.UTF_8);
    }

    /** The feed's copy, named by its link, so a calendar keeps its copy when it is moved or renamed. */
    private static File copy(Context context, String url) {
        return new File(context.getFilesDir(), copyName(url));
    }

    private static String copyName(String url) {
        return "feed-" + Integer.toHexString(url.hashCode()) + ".ics";
    }

    private static void download(String url, File copy) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("only https links");
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(TIMEOUT_MS);
        connection.setReadTimeout(TIMEOUT_MS);
        File part = new File(copy.getPath() + ".part");
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[16 * 1024];
            long total = 0;
            for (int n; (n = in.read(buffer)) != -1; ) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("feed too large");
                out.write(buffer, 0, n);
            }
        } finally {
            connection.disconnect();
        }
        if (!isCalendar(part) || !part.renameTo(copy)) {
            part.delete();
            throw new IOException("not an iCal feed");
        }
    }

    /** A login page or an error in place of the feed must not replace the last good copy. */
    private static boolean isCalendar(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            byte[] head = new byte[64];
            int n = in.read(head);
            return n > 0 && new String(head, 0, n, StandardCharsets.UTF_8).replace("\uFEFF", "").trim().startsWith("BEGIN:VCALENDAR");
        }
    }

    private static String read(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return new String(bytes(in), StandardCharsets.UTF_8);
        }
    }

    private static String asset(Context context, String name) throws IOException {
        try (InputStream in = context.getAssets().open(name)) {
            return new String(bytes(in), StandardCharsets.UTF_8);
        }
    }

    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        return out.toByteArray();
    }
}
