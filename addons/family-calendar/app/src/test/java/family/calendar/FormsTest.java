package family.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Map;

/** What the phone's Add calendar form may send, and what the TV keeps of it. */
public class FormsTest {
    private static final String GOOGLE = "https://calendar.google.com/calendar/ical/abc%40group.calendar.google.com/private-9f8e/basic.ics";

    @Test
    public void aGoogleSecretLinkIsKeptAsItIs() {
        assertEquals(GOOGLE, Forms.link("  " + GOOGLE + "\n"));
    }

    @Test
    public void webcalAndHttpBecomeHttps() {
        assertEquals("https://example.com/cal.ics", Forms.link("webcal://example.com/cal.ics"));
        assertEquals("https://example.com/cal.ics", Forms.link("HTTP://example.com/cal.ics"));
    }

    @Test
    public void spacesBreaksAndHiddenMarksArePastedAround() {
        String script = "https://script.google.com/macros/s/AKfycbx1234567890abcdef/exec?key=Ex4mpleKey9";
        assertEquals(script, Forms.link("https://script.google.com/macros/s/AKfycbx1234567890abcdef/exec\n?key=Ex4mpleKey9"));
        assertEquals(script, Forms.link("https://script.google.com/macros/s/AKfycbx1234567890abcdef/exec ?key=Ex4mpleKey9 "));
        assertEquals(script, Forms.link("\u200Bhttps://script.google.com/macros/s/AKfycbx1234567890abcdef/exec?key=Ex4mpleKey9\u00A0"));
        assertEquals(script, Forms.link("Web app URL: " + script));
    }

    @Test
    public void anythingElseIsNoLink() {
        assertNull(Forms.link(null));
        assertNull(Forms.link(""));
        assertNull(Forms.link("calendar.google.com/calendar/ical/x/basic.ics"));
        assertNull(Forms.link("ftp://example.com/cal.ics"));
        assertNull(Forms.link("https://example.com/<script>"));
        assertNull(Forms.link("https://" + "a".repeat(3000)));
    }

    @Test
    public void aPublicGoogleCalendarWithoutAnIcalAddress() {
        String feed = "https://calendar.google.com/calendar/ical/abc123%40group.calendar.google.com/public/basic.ics";
        assertEquals(feed, Forms.link("abc123@group.calendar.google.com"));
        assertEquals(feed, Forms.link("https://calendar.google.com/calendar/embed?src=abc123%40group.calendar.google.com&ctz=America%2FChicago"));
        assertEquals(feed, Forms.link("https://calendar.google.com/calendar/u/0?cid=YWJjMTIzQGdyb3VwLmNhbGVuZGFyLmdvb2dsZS5jb20"));
        // Google's holidays: the # in the ID is encoded too.
        assertEquals("https://calendar.google.com/calendar/ical/en.usa%23holiday%40group.v.calendar.google.com/public/basic.ics",
                Forms.link("https://calendar.google.com/calendar/embed?src=en.usa%23holiday%40group.v.calendar.google.com"));
        // A secret or public iCal address is left as it is.
        assertEquals(GOOGLE, Forms.link(GOOGLE));
    }

    @Test
    public void namesAreOneShortLine() {
        assertEquals("School", Forms.name("  School \n", "Calendar"));
        assertEquals("Calendar", Forms.name("   ", "Calendar"));
        assertEquals("Calendar", Forms.name(null, "Calendar"));
        assertEquals(Forms.MAX_NAME, Forms.name("x".repeat(100), "Calendar").length());
        assertEquals("Soccer", Forms.name("Soc‮cer", "Calendar"));
    }

    @Test
    public void theFormBodyIsDecoded() {
        Map<String, String> f = Forms.parse("code=7F3KQ2&link=" + "https%3A%2F%2Fcalendar.google.com%2Fx%2Fbasic.ics"
                + "&name=Mom%27s+work&color=3&code=other");
        assertEquals("7F3KQ2", f.get("code"));
        assertEquals("https://calendar.google.com/x/basic.ics", f.get("link"));
        assertEquals("Mom's work", f.get("name"));
        assertEquals("3", f.get("color"));
    }

    @Test
    public void textIsEscapedForThePage() {
        assertEquals("&lt;b&gt;Tom &amp; Jerry&#39;s &quot;club&quot;&lt;/b&gt;", Forms.html("<b>Tom & Jerry's \"club\"</b>"));
    }
}
