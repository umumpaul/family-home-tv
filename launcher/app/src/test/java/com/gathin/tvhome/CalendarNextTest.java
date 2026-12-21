package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** calendar_panel: the add-on's Up next rows as the launcher reads them. */
public class CalendarNextTest {
    private static Object[] row(String when, String title, int color) {
        return new Object[]{when, title, color};
    }

    @Test
    public void rowsComeThroughWithTheirTimesTitlesAndColours() {
        List<CalendarNext.Row> rows = CalendarNext.fromRows(Arrays.asList(
                row("5:00 PM", "Afternoon pickup", 0xFFF2B872),
                row("Tomorrow 9:00 AM", "School", 0xFF7CC8EE)));
        assertEquals(2, rows.size());
        assertEquals("5:00 PM", rows.get(0).when);
        assertEquals("Afternoon pickup", rows.get(0).title);
        assertEquals(0xFFF2B872, rows.get(0).color);
        assertEquals("Tomorrow 9:00 AM", rows.get(1).when);
    }

    @Test
    public void aRowMissingItsTimeOrTitleIsSkipped() {
        List<CalendarNext.Row> rows = CalendarNext.fromRows(Arrays.asList(
                row("", "No time", 0), row("5:00 PM", "", 0), row(null, "No title", 0),
                row("  ", "Blank time", 0),
                row("Tomorrow", "School", 0xFF7CC8EE)));
        assertEquals(1, rows.size());
        assertEquals("School", rows.get(0).title);
    }

    @Test
    public void thePanelIsCappedAtThree() {
        List<Object[]> many = new ArrayList<>();
        for (int i = 0; i < 6; i++) many.add(row("Sat", "Event " + i, 0xFF9BD8A0));
        assertEquals(3, CalendarNext.fromRows(many).size());
    }

    @Test
    public void anEmptyFeedMeansNoPanel() {
        assertEquals(0, CalendarNext.fromRows(new ArrayList<>()).size());
    }
}
