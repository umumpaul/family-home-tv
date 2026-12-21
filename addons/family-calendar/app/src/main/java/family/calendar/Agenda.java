package family.calendar;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The week as the page shows it: today and the days after, each day's events in order. Plain Java, tested on the JVM. */
final class Agenda {
    private Agenda() { }

    /** All-day events first, then by start time, then by title. */
    static final Comparator<Ics.Event> ORDER = Comparator
            .comparing((Ics.Event e) -> !e.allDay)
            .thenComparing(e -> e.start)
            .thenComparing(e -> e.title);

    /** days lists, the first for today: the events on each day, in ORDER, the same event once per day. */
    static List<List<Ics.Event>> days(List<Ics.Event> events, LocalDate today, int days, ZoneId zone) {
        List<List<Ics.Event>> out = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate day = today.plusDays(i);
            List<Ics.Event> on = new ArrayList<>();
            for (Ics.Event e : events) {
                if (!e.on(day, zone)) continue;
                boolean twin = false;   // the same event on two family members' calendars shows once
                for (Ics.Event o : on) {
                    if (o.title.equalsIgnoreCase(e.title) && o.start.equals(e.start)) {
                        twin = true;
                        break;
                    }
                }
                if (!twin) on.add(e);
            }
            on.sort(ORDER);
            out.add(on);
        }
        return out;
    }

    /** The next timed event today that hasn't started, else null. */
    static Ics.Event next(List<Ics.Event> today, ZonedDateTime now) {
        for (Ics.Event e : today) if (!e.allDay && e.start.isAfter(now)) return e;
        return null;
    }

    /**
     * Whether an event is over, and so shown dimmed: it has ended (a moment-long one, once it has started). An all-day
     * event ends at midnight after its last day, so it stays bright for the whole of its day.
     */
    static boolean over(Ics.Event e, ZonedDateTime now) {
        return e.start.equals(e.end) ? e.start.isBefore(now) : !e.end.isAfter(now);
    }

    /**
     * Up to max events still to come, for Home's "Up next" panel, from days (today first): today's timed events that
     * haven't started and its all-day events that begin today, then each later day's events that begin on it (a trip
     * already under way is not "next").
     */
    static List<Ics.Event> upcoming(List<List<Ics.Event>> days, LocalDate today, ZonedDateTime now, int max) {
        List<Ics.Event> out = new ArrayList<>();
        for (int i = 0; i < days.size() && out.size() < max; i++) {
            LocalDate day = today.plusDays(i);
            for (Ics.Event e : days.get(i)) {
                if (out.size() >= max) break;
                if (!e.start.toLocalDate().equals(day)) continue;
                if (i == 0 && !e.allDay && !e.start.isAfter(now)) continue;
                out.add(e);
            }
        }
        return out;
    }

    /**
     * A start and end time: "5:00 – 6:00 PM" when both are in the same half of a 12-hour day, "11:30 AM – 1:00 PM"
     * when not, "17:00 – 18:00" on a 24-hour TV.
     */
    static String range(java.time.LocalTime start, java.time.LocalTime end, boolean twentyFour, java.util.Locale locale) {
        if (twentyFour) {
            java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("H:mm", locale);
            return start.format(f) + " – " + end.format(f);
        }
        java.time.format.DateTimeFormatter full = java.time.format.DateTimeFormatter.ofPattern("h:mm a", locale);
        boolean sameHalf = (start.getHour() < 12) == (end.getHour() < 12);
        String from = sameHalf ? start.format(java.time.format.DateTimeFormatter.ofPattern("h:mm", locale)) : start.format(full);
        return from + " – " + end.format(full);
    }

    /** Whether a day is a holiday: one of its events is on the holidays calendar (its place, or -1 for none). */
    static boolean holiday(List<Ics.Event> day, int holidays) {
        if (holidays < 0) return false;
        for (Ics.Event e : day) if (e.calendar == holidays) return true;
        return false;
    }

    /** The Sunday that starts a month's grid: the month's first day, or the Sunday before it. */
    static LocalDate gridStart(LocalDate inMonth) {
        LocalDate first = inMonth.withDayOfMonth(1);
        return first.minusDays(first.getDayOfWeek().getValue() % 7);
    }

    /** How many weeks a month's grid needs, Sunday to Saturday: 4 to 6. */
    static int gridWeeks(LocalDate inMonth) {
        LocalDate first = inMonth.withDayOfMonth(1);
        int cells = first.getDayOfWeek().getValue() % 7 + first.lengthOfMonth();
        return (cells + 6) / 7;
    }

    /** How many rows a list of n events gets when only max fit: all of them, or max - 1 and a "+N more" row. */
    static int shown(int n, int max) {
        return n <= max ? n : max - 1;
    }
}
