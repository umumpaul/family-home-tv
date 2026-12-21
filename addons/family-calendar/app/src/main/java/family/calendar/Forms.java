package family.calendar;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** What the phone's form sends, checked and cleaned. Plain Java, tested on the JVM. */
final class Forms {
    static final int MAX_NAME = 24;
    private static final int MAX_LINK = 2048;

    private Forms() { }

    /** An application/x-www-form-urlencoded body as a map; a field given twice keeps the first. */
    static Map<String, String> parse(String body) {
        Map<String, String> out = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            try {
                String k = URLDecoder.decode(pair.substring(0, eq), "UTF-8");
                String v = URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                out.putIfAbsent(k, v);
            } catch (UnsupportedEncodingException | IllegalArgumentException e) {
                // a broken pair is left out
            }
        }
        return out;
    }

    /**
     * A pasted calendar link as the app will fetch it, or null when it can't be one: webcal:// (what "Add to
     * calendar" buttons hand out) becomes https://, and only https is fetched, so the secret link is never sent in
     * the clear. A public Google calendar can also be given by what its settings show when there is no iCal
     * address: its Calendar ID, its public URL (calendar/embed?src=...) or a share link (?cid=...).
     */
    static String link(String pasted) {
        if (pasted == null) return null;
        String s = clean(pasted);
        String google = googlePublic(s);
        if (google != null) return google;
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("webcal://")) s = "https://" + s.substring("webcal://".length());
        else if (lower.startsWith("http://")) s = "https://" + s.substring("http://".length());
        if (!s.toLowerCase(Locale.ROOT).startsWith("https://") || s.length() > MAX_LINK || s.length() < 12) return null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c <= ' ' || c == '"' || c == '<' || c == '>' || c > '~') return null;
        }
        return s;
    }

    /**
     * What was pasted, as a link would be: no spaces, line breaks or invisible characters anywhere (a link never has
     * them; a URL and its ?key= pasted separately, or a phone's hidden marks, do), and from its https:// or
     * webcal:// on when words came before it.
     */
    static String clean(String pasted) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < pasted.length(); i++) {
            char c = pasted.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.getType(c) == Character.FORMAT
                    || Character.isISOControl(c)) continue;
            out.append(c);
        }
        String s = out.toString();
        String lower = s.toLowerCase(Locale.ROOT);
        for (String scheme : new String[]{"https://", "webcal://", "http://"}) {
            int at = lower.indexOf(scheme);
            if (at > 0) return s.substring(at);
        }
        return s;
    }

    /** Google's public iCal feed for a Calendar ID, an embed link's src or a share link's cid; else null. */
    static String googlePublic(String s) {
        String id = null;
        if (s.matches("[^\\s/:?#@]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")) {
            id = s;   // a bare Calendar ID, e.g. abc123@group.calendar.google.com
        } else if (s.toLowerCase(Locale.ROOT).matches("(https?://)?calendar\\.google\\.com/calendar/.*[?&](src|cid)=.*")) {
            Map<String, String> query = parse(s.substring(s.indexOf('?') + 1));
            id = query.get("src");
            if (id == null && query.get("cid") != null) {
                String cid = query.get("cid");
                if (cid.contains("@")) {
                    id = cid;
                } else {
                    try {   // share links carry the ID in base64, often without its padding
                        id = new String(Base64.getUrlDecoder().decode(cid.replace('+', '-').replace('/', '_').replace("=", "")),
                                StandardCharsets.UTF_8);
                    } catch (IllegalArgumentException e) {
                        id = null;
                    }
                }
            }
            if (id != null && !id.contains("@")) id = null;
        }
        if (id == null) return null;
        try {
            return "https://calendar.google.com/calendar/ical/" + URLEncoder.encode(id.trim(), "UTF-8") + "/public/basic.ics";
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    /** A calendar name for the legend: one line, at most MAX_NAME characters, or fallback when empty. */
    static String name(String typed, String fallback) {
        StringBuilder out = new StringBuilder();
        if (typed != null) {
            for (int i = 0; i < typed.length() && out.length() < MAX_NAME; i++) {
                char c = typed.charAt(i);
                if (!Character.isISOControl(c) && Character.getType(c) != Character.FORMAT) out.append(c);
            }
        }
        String s = out.toString().trim();
        return s.isEmpty() ? fallback : s;
    }

    /** Text for an HTML page. */
    static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
