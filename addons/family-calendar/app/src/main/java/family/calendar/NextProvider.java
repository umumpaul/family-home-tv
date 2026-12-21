package family.calendar;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.text.format.DateFormat;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.List;

/**
 * The next event as one line for the launcher's calendar_line: "Next  ·  Family dinner 6:00 PM", or once today's
 * are over, "Tomorrow  ·  School drop-off 7:45 AM". Read-only, content://local.familycalendar.next, one row with the
 * column line, or none when nothing is coming. content://local.familycalendar.next/upcoming is Home's "Up next"
 * panel: up to three rows with when ("5:00 PM", "Tomorrow 9:00 AM", "Sat"), title and color (ARGB). Each answers
 * only while it is the one chosen in Settings ({@link #home}: off, the line or the panel, never both); otherwise
 * there are no rows and Home shows nothing for it. A query whose feeds are older than {@link Feeds#REFRESH_MS} fetches them first, so call it off
 * the main thread. There is no background service.
 */
public final class NextProvider extends ContentProvider {
    private static final Object LOCK = new Object();
    private static final String PREFS = "home";
    private static final int UPCOMING = 3, UPCOMING_DAYS = 7;

    /** What Home shows of the calendar (Settings): nothing, the next event under its clock, or the Up next panel. */
    static final int HOME_OFF = 0, HOME_LINE = 1, HOME_PANEL = 2;

    static int home(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (prefs.contains("mode")) return prefs.getInt("mode", HOME_OFF);
        // Before the one choice there were two switches: the panel wins, as both can no longer show.
        return prefs.getBoolean("panel", false) ? HOME_PANEL : prefs.getBoolean("line", false) ? HOME_LINE : HOME_OFF;
    }

    static void setHome(Context context, int mode) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("mode", mode).apply();
    }

    static boolean line(Context context) {
        return home(context) == HOME_LINE;
    }

    static boolean panel(Context context) {
        return home(context) == HOME_PANEL;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        Context context = getContext();
        if ("upcoming".equals(uri.getLastPathSegment())) return upcoming(context);
        MatrixCursor out = new MatrixCursor(new String[]{"line"});
        if (!line(context)) return out;
        synchronized (LOCK) {
            try {
                Feeds feeds = Feeds.load(context);
                if (feeds.example && !feeds.demo) return out;   // the first-run example is not news for Home; demo mode is
                feeds.refresh(context);
                ZoneId zone = ZoneId.systemDefault();
                ZonedDateTime now = ZonedDateTime.now(zone);
                LocalDate today = now.toLocalDate();
                List<List<Ics.Event>> days = Agenda.days(feeds.events(context, today, today.plusDays(1), zone), today, 2, zone);
                Ics.Event next = Agenda.next(days.get(0), now);
                if (next != null) {
                    out.addRow(new Object[]{context.getString(R.string.next_line, next.title, time(context, next)).trim()});
                } else if (!days.get(1).isEmpty()) {
                    Ics.Event first = days.get(1).get(0);
                    out.addRow(new Object[]{context.getString(R.string.tomorrow_line, first.title,
                            first.allDay ? "" : time(context, first)).trim()});
                }
            } catch (Exception e) {
                // no calendars or nothing readable: no line
            }
        }
        return out;
    }

    private static Cursor upcoming(Context context) {
        MatrixCursor out = new MatrixCursor(new String[]{"when", "title", "color"});
        if (!panel(context)) return out;
        synchronized (LOCK) {
            try {
                Feeds feeds = Feeds.load(context);
                if (feeds.example && !feeds.demo) return out;
                feeds.refresh(context);
                ZoneId zone = ZoneId.systemDefault();
                ZonedDateTime now = ZonedDateTime.now(zone);
                LocalDate today = now.toLocalDate();
                List<List<Ics.Event>> days = Agenda.days(feeds.events(context, today, today.plusDays(UPCOMING_DAYS - 1), zone),
                        today, UPCOMING_DAYS, zone);
                for (Ics.Event e : Agenda.upcoming(days, today, now, UPCOMING)) {
                    out.addRow(new Object[]{when(context, e, today), e.title, feeds.calendars.get(e.calendar).color});
                }
            } catch (Exception e) {
                // no calendars or nothing readable: no panel
            }
        }
        return out;
    }

    /** "5:00 PM" or "Today" for today, "Tomorrow 9:00 AM", then the day's short name ("Sat 10:00 AM"). */
    private static String when(Context context, Ics.Event e, LocalDate today) {
        LocalDate day = e.start.toLocalDate();
        String time = e.allDay ? "" : time(context, e);
        if (day.equals(today)) return e.allDay ? context.getString(R.string.today) : time;
        String name = day.equals(today.plusDays(1)) ? context.getString(R.string.tomorrow)
                : day.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault());
        return (name + " " + time).trim();
    }

    private static String time(Context context, Ics.Event e) {
        return DateFormat.getTimeFormat(context).format(new Date(e.start.toInstant().toEpochMilli()));
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException("read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException("read-only");
    }
}
