package family.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/** How the week is laid out from the events. */
public class AgendaTest {
    private static final ZoneId ZONE = ZoneId.of("America/Chicago");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 12);

    private static Ics.Event at(String title, int hour, int calendar) {
        ZonedDateTime start = DAY.atTime(hour, 0).atZone(ZONE);
        return new Ics.Event(title, calendar, false, start, start.plusHours(1));
    }

    @Test
    public void allDayFirstThenByTime() {
        Ics.Event allDay = new Ics.Event("Field trip", 0, true, DAY.atStartOfDay(ZONE), DAY.plusDays(1).atStartOfDay(ZONE));
        List<List<Ics.Event>> days = Agenda.days(List.of(at("Dinner", 18, 0), at("Drop-off", 7, 1), allDay), DAY, 2, ZONE);
        assertEquals("Field trip", days.get(0).get(0).title);
        assertEquals("Drop-off", days.get(0).get(1).title);
        assertEquals("Dinner", days.get(0).get(2).title);
        assertEquals(0, days.get(1).size());
    }

    @Test
    public void theSameEventOnTwoCalendarsShowsOnce() {
        assertEquals(1, Agenda.days(List.of(at("Recital", 18, 0), at("recital", 18, 2)), DAY, 1, ZONE).get(0).size());
    }

    @Test
    public void nextIsTheFirstTimedEventStillToCome() {
        List<Ics.Event> today = List.of(at("Drop-off", 7, 1), at("Dinner", 18, 0));
        assertEquals("Dinner", Agenda.next(today, DAY.atTime(9, 0).atZone(ZONE)).title);
        assertNull(Agenda.next(today, DAY.atTime(19, 0).atZone(ZONE)));
    }

    @Test
    public void anEventIsOverOnceItHasEndedAndAnAllDayOneOnlyAfterItsDay() {
        Ics.Event dinner = at("Dinner", 18, 0);
        assertEquals(false, Agenda.over(dinner, DAY.atTime(18, 30).atZone(ZONE)));
        assertEquals(true, Agenda.over(dinner, DAY.atTime(19, 0).atZone(ZONE)));
        Ics.Event allDay = new Ics.Event("Conferences", 0, true, DAY.atStartOfDay(ZONE), DAY.plusDays(1).atStartOfDay(ZONE));
        assertEquals(false, Agenda.over(allDay, DAY.atTime(23, 59).atZone(ZONE)));
        assertEquals(true, Agenda.over(allDay, DAY.plusDays(1).atTime(0, 1).atZone(ZONE)));
    }

    @Test
    public void upNextIsWhatHasNotStartedYet() {
        Ics.Event dropOff = at("Drop-off", 7, 1), dinner = at("Dinner", 18, 0);
        Ics.Event fieldTrip = new Ics.Event("Field trip", 0, true, DAY.atStartOfDay(ZONE), DAY.plusDays(1).atStartOfDay(ZONE));
        Ics.Event trip = new Ics.Event("Lake trip", 0, true, DAY.minusDays(1).atStartOfDay(ZONE), DAY.plusDays(2).atStartOfDay(ZONE));
        ZonedDateTime soccerAt = DAY.plusDays(1).atTime(9, 0).atZone(ZONE);
        Ics.Event soccer = new Ics.Event("Soccer", 2, false, soccerAt, soccerAt.plusHours(1));
        List<List<Ics.Event>> days = Agenda.days(List.of(dropOff, dinner, fieldTrip, trip, soccer), DAY, 3, ZONE);
        List<Ics.Event> next = Agenda.upcoming(days, DAY, DAY.atTime(9, 0).atZone(ZONE), 3);
        // Drop-off has started, the lake trip began yesterday: neither is "next".
        assertEquals(List.of("Field trip", "Dinner", "Soccer"), next.stream().map(e -> e.title).collect(java.util.stream.Collectors.toList()));
        assertEquals(2, Agenda.upcoming(days, DAY, DAY.atTime(9, 0).atZone(ZONE), 2).size());
    }

    @Test
    public void startAndEndTimesShareTheirHalfOfTheDay() {
        java.util.Locale us = java.util.Locale.US;
        assertEquals("5:00 – 6:00 PM", Agenda.range(java.time.LocalTime.of(17, 0), java.time.LocalTime.of(18, 0), false, us));
        assertEquals("11:30 AM – 1:00 PM", Agenda.range(java.time.LocalTime.of(11, 30), java.time.LocalTime.of(13, 0), false, us));
        assertEquals("17:00 – 18:30", Agenda.range(java.time.LocalTime.of(17, 0), java.time.LocalTime.of(18, 30), true, us));
    }

    @Test
    public void aHolidayIsADayWithAnEventOnTheHolidaysCalendar() {
        Ics.Event thanksgiving = new Ics.Event("Thanksgiving", 3, true, DAY.atStartOfDay(ZONE), DAY.plusDays(1).atStartOfDay(ZONE));
        assertEquals(true, Agenda.holiday(List.of(at("Dinner", 18, 0), thanksgiving), 3));
        assertEquals(false, Agenda.holiday(List.of(at("Dinner", 18, 0)), 3));
        assertEquals(false, Agenda.holiday(List.of(thanksgiving), -1));   // no holidays calendar chosen
    }

    @Test
    public void aMonthGridStartsOnTheSundayBeforeItsFirstDay() {
        assertEquals(LocalDate.of(2026, 11, 1), Agenda.gridStart(LocalDate.of(2026, 11, 13)));   // Nov 1 2026 is a Sunday
        assertEquals(5, Agenda.gridWeeks(LocalDate.of(2026, 11, 13)));
        assertEquals(LocalDate.of(2026, 7, 26), Agenda.gridStart(LocalDate.of(2026, 8, 20)));    // Aug 1 2026 is a Saturday
        assertEquals(6, Agenda.gridWeeks(LocalDate.of(2026, 8, 20)));
        assertEquals(4, Agenda.gridWeeks(LocalDate.of(2026, 2, 3)));                              // Feb 2026: Sunday the 1st, 28 days
    }

    @Test
    public void aFullListKeepsARowForMore() {
        assertEquals(3, Agenda.shown(3, 3));
        assertEquals(2, Agenda.shown(4, 3));
    }
}
