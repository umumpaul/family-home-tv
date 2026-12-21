package family.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** The iCal reader against the shapes Google Calendar's secret iCal address serves. */
public class IcsTest {
    private static final ZoneId CHICAGO = ZoneId.of("America/Chicago");

    private static List<Ics.Event> read(LocalDate from, LocalDate to, String... events) throws IOException {
        StringBuilder ics = new StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n");
        for (String e : events) ics.append("BEGIN:VEVENT\r\n").append(e.replace("\n", "\r\n")).append("\r\nEND:VEVENT\r\n");
        ics.append("END:VCALENDAR\r\n");
        return Ics.read(new BufferedReader(new StringReader(ics.toString())), 0, from, to, CHICAGO);
    }

    private static List<String> starts(List<Ics.Event> events) {
        List<String> out = new ArrayList<>();
        for (Ics.Event e : events) out.add(e.start.toLocalDateTime().toString());
        out.sort(null);
        return out;
    }

    @Test
    public void aSingleEventInUtcIsShownInTheTvsZone() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12),
                "UID:a\nSUMMARY:Dentist\nDTSTART:20261112T210000Z\nDTEND:20261112T220000Z");
        assertEquals(List.of("2026-11-12T15:00"), starts(e));
        assertEquals("Dentist", e.get(0).title);
        assertEquals(60, java.time.Duration.between(e.get(0).start, e.get(0).end).toMinutes());
    }

    @Test
    public void eventsOutsideTheWindowAreLeftOut() throws IOException {
        assertEquals(0, read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 18),
                "UID:a\nSUMMARY:Old\nDTSTART:20250101T100000Z\nDTEND:20250101T110000Z").size());
    }

    @Test
    public void weeklyOnWeekdaysWithATimeZone() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 18),
                "UID:s\nSUMMARY:School drop-off\nDTSTART;TZID=America/Chicago:20250901T074500\n"
                        + "DTEND;TZID=America/Chicago:20250901T080000\nRRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR");
        assertEquals(List.of("2026-11-12T07:45", "2026-11-13T07:45", "2026-11-16T07:45", "2026-11-17T07:45",
                "2026-11-18T07:45"), starts(e));
    }

    @Test
    public void anotherZoneIsConvertedAcrossTheDaylightChange() throws IOException {
        // A 9:00 New York call every Monday is 8:00 in Chicago, before and after the clocks change on Nov 1.
        List<Ics.Event> e = read(LocalDate.of(2026, 10, 26), LocalDate.of(2026, 11, 2),
                "UID:c\nSUMMARY:Call\nDTSTART;TZID=America/New_York:20260105T090000\nDURATION:PT30M\nRRULE:FREQ=WEEKLY");
        assertEquals(List.of("2026-10-26T08:00", "2026-11-02T08:00"), starts(e));
    }

    @Test
    public void everyOtherWeekCountsFromTheFirstWeek() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                "UID:t\nSUMMARY:Trash\nDTSTART;VALUE=DATE:20260105\nRRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO");
        // Jan 5 2026 is a Monday; every second Monday from it lands on Nov 9 and Nov 23.
        assertEquals(List.of("2026-11-09T00:00", "2026-11-23T00:00"), starts(e));
        assertTrue(e.get(0).allDay);
    }

    @Test
    public void monthlyOnTheSecondSundayAndTheLastFriday() throws IOException {
        assertEquals(List.of("2026-11-08T10:00"), starts(read(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                "UID:m\nSUMMARY:Potluck\nDTSTART:20260111T100000\nRRULE:FREQ=MONTHLY;BYDAY=2SU")));
        assertEquals(List.of("2026-11-27T18:00"), starts(read(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                "UID:f\nSUMMARY:Game night\nDTSTART:20260130T180000\nRRULE:FREQ=MONTHLY;BYDAY=-1FR")));
    }

    @Test
    public void yearlyBirthdayAllDay() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 18),
                "UID:b\nSUMMARY:Grandma's birthday\nDTSTART;VALUE=DATE:19500315\nDTEND;VALUE=DATE:19500316\nRRULE:FREQ=YEARLY",
                "UID:b2\nSUMMARY:Sam's birthday\nDTSTART;VALUE=DATE:20101114\nDTEND;VALUE=DATE:20101115\nRRULE:FREQ=YEARLY");
        assertEquals(1, e.size());
        assertEquals("Sam's birthday", e.get(0).title);
        assertEquals(LocalDate.of(2026, 11, 14), e.get(0).start.toLocalDate());
    }

    @Test
    public void countAndUntilEndTheRule() throws IOException {
        assertEquals(List.of("2026-11-10T17:00", "2026-11-12T17:00"), starts(read(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                "UID:p\nSUMMARY:Swim\nDTSTART:20261110T170000\nRRULE:FREQ=WEEKLY;BYDAY=TU,TH;COUNT=2")));
        assertEquals(List.of("2026-11-02T17:00", "2026-11-09T17:00"), starts(read(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30),
                "UID:q\nSUMMARY:Piano\nDTSTART;TZID=America/Chicago:20260907T170000\nRRULE:FREQ=WEEKLY;UNTIL=20261110T045959Z")));
    }

    @Test
    public void exdatesAndMovedInstances() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 20),
                "UID:x\nSUMMARY:Practice\nDTSTART;TZID=America/Chicago:20260901T170000\nDURATION:PT1H\n"
                        + "RRULE:FREQ=DAILY\nEXDATE;TZID=America/Chicago:20261117T170000,20261118T170000",
                // Google: the Thursday one moved to 6:30 and renamed, as its own VEVENT with RECURRENCE-ID.
                "UID:x\nRECURRENCE-ID;TZID=America/Chicago:20261119T170000\nSUMMARY:Practice (late)\n"
                        + "DTSTART;TZID=America/Chicago:20261119T183000\nDTEND;TZID=America/Chicago:20261119T193000");
        assertEquals(List.of("2026-11-16T17:00", "2026-11-19T18:30", "2026-11-20T17:00"), starts(e));
    }

    @Test
    public void cancelledEventsAreLeftOut() throws IOException {
        assertEquals(0, read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12),
                "UID:c\nSUMMARY:Off\nSTATUS:CANCELLED\nDTSTART:20261112T100000").size());
    }

    @Test
    public void aMultiDayTripIsOnEachOfItsDays() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 18),
                "UID:v\nSUMMARY:Lake trip\nDTSTART;VALUE=DATE:20261113\nDTEND;VALUE=DATE:20261116");
        assertEquals(1, e.size());
        assertTrue(e.get(0).on(LocalDate.of(2026, 11, 13), CHICAGO));
        assertTrue(e.get(0).on(LocalDate.of(2026, 11, 15), CHICAGO));
        assertTrue(!e.get(0).on(LocalDate.of(2026, 11, 16), CHICAGO));
    }

    @Test
    public void foldedLinesAndEscapes() throws IOException {
        List<Ics.Event> e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12),
                "UID:e\nSUMMARY:Pick up milk\\, eggs\n  and bread\nDTSTART:20261112T120000");
        assertEquals("Pick up milk, eggs and bread", e.get(0).title);
    }

    @Test
    public void locationAndNotesComeAlongAsPlainText() throws IOException {
        Ics.Event e = read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12),
                "UID:d\nSUMMARY:Dentist\nLOCATION:Bright Smiles\\, 210 Oak St\nDTSTART:20261112T153000\n"
                        + "DESCRIPTION:Cleaning.<br>Ask about <b>sealants</b> &amp; floss.\\nCall ahead.").get(0);
        assertEquals("Bright Smiles, 210 Oak St", e.location);
        assertEquals("Cleaning.\nAsk about sealants & floss.\nCall ahead.", e.notes);
        assertEquals("", read(LocalDate.of(2026, 11, 12), LocalDate.of(2026, 11, 12),
                "UID:x\nSUMMARY:Plain\nDTSTART:20261112T100000").get(0).notes);
        assertEquals("Maya's weekly dance, Tom's too", Ics.notes("Maya&#x27;s weekly dance\\, Tom&#39;s too"));
    }

    @Test
    public void durations() {
        assertEquals(90, Ics.duration("PT1H30M").toMinutes());
        assertEquals(7, Ics.duration("P1W").toDays());
        assertEquals(-15, Ics.duration("-PT15M").toMinutes());
    }
}
