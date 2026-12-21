package family.calendar;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads an iCal feed (RFC 5545, as Google Calendar's secret iCal address serves it) and gives the events that
 * touch a range of days, recurring ones expanded: RRULE with DAILY, WEEKLY, MONTHLY and YEARLY, INTERVAL, COUNT,
 * UNTIL, BYDAY (with "2SU" or "-1FR" ordinals), BYMONTHDAY and BYMONTH; EXDATE; and RECURRENCE-ID, the single
 * instances moved or renamed in Google. Cancelled events are left out. Plain Java, no Android, so it is tested on
 * the JVM.
 */
final class Ics {
    private Ics() { }

    /** One occurrence, in the TV's time zone. All-day: start is the first day at midnight, end the day after the last. */
    static final class Event {
        final String title;
        final int calendar;
        final boolean allDay;
        final ZonedDateTime start;
        final ZonedDateTime end;
        /** Where, and the notes (Google's description), as plain text; "" when the event has none. */
        final String location;
        final String notes;

        Event(String title, int calendar, boolean allDay, ZonedDateTime start, ZonedDateTime end) {
            this(title, calendar, allDay, start, end, "", "");
        }

        Event(String title, int calendar, boolean allDay, ZonedDateTime start, ZonedDateTime end, String location,
              String notes) {
            this.title = title;
            this.calendar = calendar;
            this.allDay = allDay;
            this.start = start;
            this.end = end;
            this.location = location;
            this.notes = notes;
        }

        /** Whether this occurrence is on that day, for any part of it. */
        boolean on(LocalDate day, ZoneId zone) {
            ZonedDateTime from = day.atStartOfDay(zone), to = day.plusDays(1).atStartOfDay(zone);
            if (start.equals(end)) return !start.isBefore(from) && start.isBefore(to);
            return start.isBefore(to) && end.isAfter(from);
        }
    }

    /** A VEVENT as read: its times as written (zone, or date only), its rule and its exceptions. */
    private static final class Raw {
        String uid = "", title = "", rrule, status = "", location = "", notes = "";
        Stamp start, end, recurrenceId;
        Duration duration;
        final List<Stamp> exdates = new ArrayList<>();
    }

    /** A DTSTART-like value: a date (all-day), or a date and time in a zone. */
    static final class Stamp {
        final LocalDate date;
        final LocalDateTime local;   // null for a date
        final ZoneId zone;

        Stamp(LocalDate date, LocalDateTime local, ZoneId zone) {
            this.date = date;
            this.local = local;
            this.zone = zone;
        }

        boolean allDay() {
            return local == null;
        }

        ZonedDateTime at(ZoneId tv) {
            return local == null ? date.atStartOfDay(tv) : local.atZone(zone).withZoneSameInstant(tv);
        }

        /** Comparable key across the master's occurrences and EXDATE / RECURRENCE-ID values. */
        String key() {
            return local == null ? date.toString() : local.atZone(zone).toInstant().toString();
        }
    }

    /** Occurrences starting this long before the window are kept, for the multi-day ones that reach into it. */
    private static final long KEEP_BEFORE_DAYS = 60;
    /** Stop expanding a rule after this many periods, so a broken rule can't hang the app. */
    private static final int MAX_PERIODS = 50_000;
    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss", Locale.ROOT);
    private static final Pattern BYDAY = Pattern.compile("([+-]?\\d{1,2})?(MO|TU|WE|TH|FR|SA|SU)");

    /** The occurrences of one feed on the days from..to (both included), in the TV's zone tv. */
    static List<Event> read(BufferedReader in, int calendar, LocalDate from, LocalDate to, ZoneId tv) throws IOException {
        List<Raw> events = new ArrayList<>();
        Set<String> moved = new HashSet<>();   // uid + instance key of every RECURRENCE-ID: the master skips those
        Raw current = null;
        String line, pending = null;
        while (true) {
            line = in.readLine();
            // Unfold: a line starting with a space or tab continues the one before.
            if (line != null && !line.isEmpty() && (line.charAt(0) == ' ' || line.charAt(0) == '\t')) {
                if (pending != null) pending += line.substring(1);
                continue;
            }
            if (pending != null) current = take(pending, current, events, moved);
            if (line == null) break;
            pending = line;
        }
        List<Event> out = new ArrayList<>();
        ZonedDateTime windowStart = from.atStartOfDay(tv), windowEnd = to.plusDays(1).atStartOfDay(tv);
        for (Raw r : events) {
            if (r.start == null || "CANCELLED".equalsIgnoreCase(r.status)) continue;
            Duration length = length(r);
            List<Stamp> starts = r.rrule == null || r.recurrenceId != null
                    ? List.of(r.start) : expand(r.start, r.rrule, windowStart.minusDays(KEEP_BEFORE_DAYS), windowEnd);
            Set<String> skip = new HashSet<>();
            for (Stamp x : r.exdates) skip.add(x.key());
            for (Stamp s : starts) {
                if (skip.contains(s.key())) continue;
                if (r.recurrenceId == null && r.rrule != null && moved.contains(r.uid + "|" + s.key())) continue;
                ZonedDateTime begin = s.at(tv);
                ZonedDateTime finish = s.allDay() ? s.date.plusDays(Math.max(1, length.toDays())).atStartOfDay(tv)
                        : begin.plus(length);
                if (begin.isBefore(windowEnd) && (finish.isAfter(windowStart) || (begin.equals(finish) && !begin.isBefore(windowStart)))) {
                    out.add(new Event(r.title, calendar, s.allDay(), begin, finish, r.location, r.notes));
                }
            }
        }
        return out;
    }

    /** One unfolded content line: starts, fills or ends the VEVENT being read. */
    private static Raw take(String line, Raw current, List<Raw> events, Set<String> moved) {
        int colon = colon(line);
        if (colon < 0) return current;
        String head = line.substring(0, colon), value = line.substring(colon + 1);
        String[] parts = head.split(";");
        String name = parts[0].toUpperCase(Locale.ROOT);
        if (name.equals("BEGIN") && value.equalsIgnoreCase("VEVENT")) return new Raw();
        if (current == null) return null;
        if (name.equals("END") && value.equalsIgnoreCase("VEVENT")) {
            events.add(current);
            if (current.recurrenceId != null) moved.add(current.uid + "|" + current.recurrenceId.key());
            return null;
        }
        Map<String, String> params = new HashMap<>();
        for (int i = 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq > 0) params.put(parts[i].substring(0, eq).toUpperCase(Locale.ROOT), unquote(parts[i].substring(eq + 1)));
        }
        try {
            switch (name) {
                case "UID": current.uid = value; break;
                case "SUMMARY": current.title = text(value); break;
                case "LOCATION": current.location = text(value); break;
                case "DESCRIPTION": current.notes = notes(value); break;
                case "STATUS": current.status = value.trim(); break;
                case "RRULE": current.rrule = value.trim(); break;
                case "DTSTART": current.start = stamp(value, params); break;
                case "DTEND": current.end = stamp(value, params); break;
                case "DURATION": current.duration = duration(value.trim()); break;
                case "RECURRENCE-ID": current.recurrenceId = stamp(value, params); break;
                case "EXDATE":
                    for (String v : value.split(",")) if (!v.isBlank()) current.exdates.add(stamp(v, params));
                    break;
                default: break;
            }
        } catch (DateTimeException | IllegalArgumentException e) {
            // A value this reader doesn't understand leaves that one property unset, not the whole feed unread.
        }
        return current;
    }

    /** The colon that ends the name and parameters, skipping colons inside quoted parameter values. */
    private static int colon(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (c == ':' && !quoted) return i;
        }
        return -1;
    }

    private static String unquote(String s) {
        return s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s;
    }

    /** A TEXT value: \n, \, \; and \\ undone; a title is shown on one line. */
    static String text(String v) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                out.append(n == 'n' || n == 'N' ? ' ' : n);
            } else {
                out.append(c);
            }
        }
        return out.toString().trim();
    }

    /**
     * A DESCRIPTION as plain text, its line breaks kept: Google writes the notes as a TEXT value, sometimes holding
     * HTML from its editor (<br>, <p>, <a href>, &amp;), which becomes lines and characters here.
     */
    static String notes(String v) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '\\' && i + 1 < v.length()) {
                char n = v.charAt(++i);
                out.append(n == 'n' || n == 'N' ? '\n' : n);
            } else {
                out.append(c);
            }
        }
        String s = out.toString()
                .replaceAll("(?i)<br\\s*/?>|</p>|</div>|</li>", "\n")
                .replaceAll("(?i)<li[^>]*>", "• ")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'");
        s = numbered(s).replace("&amp;", "&");
        return s.replaceAll("[ \t]+\n", "\n").replaceAll("\n{3,}", "\n\n").trim();
    }

    private static final Pattern NUMBERED = Pattern.compile("&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});");

    /** Characters written as numbers, as Google's editor writes some: "&#39;" and "&#x27;" both become "'". */
    static String numbered(String s) {
        Matcher m = NUMBERED.matcher(s);
        StringBuffer out = new StringBuffer();   // appendReplacement takes a StringBuilder only from Android 14
        while (m.find()) {
            String n = m.group(1);
            int code;
            try {
                code = n.startsWith("x") ? Integer.parseInt(n.substring(1), 16) : Integer.parseInt(n);
            } catch (NumberFormatException e) {
                code = -1;
            }
            m.appendReplacement(out, Character.isValidCodePoint(code) && code > 0
                    ? Matcher.quoteReplacement(new String(Character.toChars(code))) : Matcher.quoteReplacement(m.group()));
        }
        m.appendTail(out);
        return out.toString();
    }

    static Stamp stamp(String value, Map<String, String> params) {
        String v = value.trim();
        if ("DATE".equalsIgnoreCase(params.get("VALUE")) || v.length() == 8) {
            return new Stamp(LocalDate.parse(v.substring(0, 8), DATE), null, null);
        }
        ZoneId zone;
        if (v.endsWith("Z")) {
            zone = ZoneOffset.UTC;
            v = v.substring(0, v.length() - 1);
        } else {
            zone = zone(params.get("TZID"));
        }
        LocalDateTime local = LocalDateTime.parse(v, DATE_TIME);
        return new Stamp(local.toLocalDate(), local, zone);
    }

    /** A TZID as Google writes it ("America/Chicago"); anything unknown, or none (floating time), is the TV's zone. */
    private static ZoneId zone(String tzid) {
        if (tzid == null) return ZoneId.systemDefault();
        try {
            return ZoneId.of(tzid);
        } catch (DateTimeException e) {
            return ZoneId.systemDefault();
        }
    }

    /** P1D, PT1H30M, P1W, -PT15M: the only DURATION forms calendars write. */
    static Duration duration(String v) {
        boolean negative = v.startsWith("-");
        String s = v.replaceFirst("^[+-]", "");
        Matcher m = Pattern.compile("P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matcher(s);
        if (!m.matches()) throw new IllegalArgumentException(v);
        Duration d = Duration.ofDays(7L * num(m.group(1)) + num(m.group(2)))
                .plusHours(num(m.group(3))).plusMinutes(num(m.group(4))).plusSeconds(num(m.group(5)));
        return negative ? d.negated() : d;
    }

    private static long num(String s) {
        return s == null ? 0 : Long.parseLong(s);
    }

    /** How long each occurrence lasts: DTEND minus DTSTART, else DURATION, else a day (all-day) or nothing. */
    private static Duration length(Raw r) {
        if (r.end != null) {
            if (r.start.allDay() || r.end.allDay()) return Duration.ofDays(Math.max(1, ChronoUnit.DAYS.between(r.start.date, r.end.date)));
            Duration d = Duration.between(r.start.local.atZone(r.start.zone), r.end.local.atZone(r.end.zone));
            return d.isNegative() ? Duration.ZERO : d;
        }
        if (r.duration != null && !r.duration.isNegative()) return r.duration;
        return r.start.allDay() ? Duration.ofDays(1) : Duration.ZERO;
    }

    /** The parts of an RRULE this reader uses. */
    static final class Rule {
        String freq = "";
        int interval = 1, count = -1;
        Stamp until;
        final List<int[]> byDay = new ArrayList<>();   // {ordinal or 0, ISO day of week}
        final List<Integer> byMonthDay = new ArrayList<>();
        final List<Integer> byMonth = new ArrayList<>();

        static Rule parse(String rrule) {
            Rule r = new Rule();
            for (String part : rrule.split(";")) {
                int eq = part.indexOf('=');
                if (eq < 0) continue;
                String k = part.substring(0, eq).toUpperCase(Locale.ROOT), v = part.substring(eq + 1);
                switch (k) {
                    case "FREQ": r.freq = v.toUpperCase(Locale.ROOT); break;
                    case "INTERVAL": r.interval = Math.max(1, Integer.parseInt(v)); break;
                    case "COUNT": r.count = Integer.parseInt(v); break;
                    case "UNTIL": r.until = stamp(v, Map.of()); break;
                    case "BYDAY":
                        for (String d : v.split(",")) {
                            Matcher m = BYDAY.matcher(d.trim().toUpperCase(Locale.ROOT));
                            if (m.matches()) {
                                r.byDay.add(new int[]{m.group(1) == null ? 0 : Integer.parseInt(m.group(1).replace("+", "")),
                                        day(m.group(2)).getValue()});
                            }
                        }
                        break;
                    case "BYMONTHDAY": for (String d : v.split(",")) r.byMonthDay.add(Integer.parseInt(d.trim())); break;
                    case "BYMONTH": for (String d : v.split(",")) r.byMonth.add(Integer.parseInt(d.trim())); break;
                    default: break;
                }
            }
            return r;
        }

        private static DayOfWeek day(String two) {
            switch (two) {
                case "MO": return DayOfWeek.MONDAY;
                case "TU": return DayOfWeek.TUESDAY;
                case "WE": return DayOfWeek.WEDNESDAY;
                case "TH": return DayOfWeek.THURSDAY;
                case "FR": return DayOfWeek.FRIDAY;
                case "SA": return DayOfWeek.SATURDAY;
                default: return DayOfWeek.SUNDAY;
            }
        }
    }

    /**
     * The starts of a recurring event from keepFrom until windowEnd, in order. COUNT is counted from DTSTART, so
     * the rule is walked from there; only the starts from keepFrom on are kept.
     */
    static List<Stamp> expand(Stamp start, String rrule, ZonedDateTime keepFrom, ZonedDateTime windowEnd) {
        Rule rule;
        try {
            rule = Rule.parse(rrule);
        } catch (RuntimeException e) {
            return List.of(start);
        }
        List<Stamp> out = new ArrayList<>();
        LocalDate first = start.date;
        LocalTime time = start.allDay() ? null : start.local.toLocalTime();
        int seen = 0;
        for (int period = 0; period < MAX_PERIODS; period++) {
            List<LocalDate> days = days(rule, first, period);
            if (days == null) break;   // a FREQ this reader doesn't know
            for (LocalDate d : days) {
                if (d.isBefore(first)) continue;
                Stamp s = new Stamp(d, time == null ? null : d.atTime(time), start.zone);
                if (rule.until != null && after(s, rule.until)) return out;
                if (rule.count >= 0 && seen >= rule.count) return out;
                seen++;
                ZonedDateTime at = s.at(windowEnd.getZone());
                if (!at.isBefore(windowEnd)) return out;
                if (!at.isBefore(keepFrom)) out.add(s);
            }
        }
        return out;
    }

    private static boolean after(Stamp s, Stamp until) {
        if (until.allDay() || s.allDay()) return s.date.isAfter(until.date);
        return s.local.atZone(s.zone).toInstant().isAfter(until.local.atZone(until.zone).toInstant());
    }

    /** The candidate days of one period (a day, week, month or year after DTSTART's), sorted. */
    private static List<LocalDate> days(Rule r, LocalDate first, int period) {
        List<LocalDate> out = new ArrayList<>();
        switch (r.freq) {
            case "DAILY": {
                LocalDate d = first.plusDays((long) period * r.interval);
                if (dayMatches(r, d) && monthMatches(r, d)) out.add(d);
                return out;
            }
            case "WEEKLY": {
                LocalDate monday = first.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks((long) period * r.interval);
                for (int i = 0; i < 7; i++) {
                    LocalDate d = monday.plusDays(i);
                    boolean on = r.byDay.isEmpty() ? d.getDayOfWeek() == first.getDayOfWeek() : dayMatches(r, d);
                    if (on && monthMatches(r, d)) out.add(d);
                }
                return out;
            }
            case "MONTHLY": {
                YearMonth month = YearMonth.from(first).plusMonths((long) period * r.interval);
                if (!r.byMonth.isEmpty() && !r.byMonth.contains(month.getMonthValue())) return out;
                inMonth(r, month, first.getDayOfMonth(), out);
                return out;
            }
            case "YEARLY": {
                int year = first.getYear() + period * r.interval;
                List<Integer> months = r.byMonth.isEmpty() ? List.of(first.getMonthValue()) : r.byMonth;
                for (int m : months) inMonth(r, YearMonth.of(year, m), first.getDayOfMonth(), out);
                out.sort(null);
                return out;
            }
            default:
                return null;
        }
    }

    /** The days of a month a MONTHLY or YEARLY rule picks: BYMONTHDAY, BYDAY with or without ordinals, or DTSTART's day. */
    private static void inMonth(Rule r, YearMonth month, int dtstartDay, List<LocalDate> out) {
        Set<LocalDate> picked = new HashSet<>();
        if (!r.byMonthDay.isEmpty()) {
            for (int n : r.byMonthDay) {
                int day = n > 0 ? n : month.lengthOfMonth() + n + 1;
                if (day >= 1 && day <= month.lengthOfMonth()) {
                    LocalDate d = month.atDay(day);
                    if (r.byDay.isEmpty() || dayMatches(r, d)) picked.add(d);
                }
            }
        } else if (!r.byDay.isEmpty()) {
            for (int[] bd : r.byDay) {
                DayOfWeek dow = DayOfWeek.of(bd[1]);
                List<LocalDate> all = new ArrayList<>();
                for (LocalDate d = month.atDay(1).with(TemporalAdjusters.nextOrSame(dow)); !d.isAfter(month.atEndOfMonth()); d = d.plusWeeks(1)) {
                    all.add(d);
                }
                if (bd[0] == 0) picked.addAll(all);
                else {
                    int i = bd[0] > 0 ? bd[0] - 1 : all.size() + bd[0];
                    if (i >= 0 && i < all.size()) picked.add(all.get(i));
                }
            }
        } else if (dtstartDay <= month.lengthOfMonth()) {
            picked.add(month.atDay(dtstartDay));   // the 31st skips the months without one, as Google does
        }
        List<LocalDate> sorted = new ArrayList<>(picked);
        sorted.sort(null);
        out.addAll(sorted);
    }

    private static boolean dayMatches(Rule r, LocalDate d) {
        if (r.byDay.isEmpty()) return true;
        for (int[] bd : r.byDay) if (bd[1] == d.getDayOfWeek().getValue()) return true;
        return false;
    }

    private static boolean monthMatches(Rule r, LocalDate d) {
        return r.byMonth.isEmpty() || r.byMonth.contains(d.getMonthValue());
    }
}
