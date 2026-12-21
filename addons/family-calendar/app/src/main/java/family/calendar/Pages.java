package family.calendar;

import android.content.Context;

/**
 * The pages the phone sees: the form, the result, and "this page has expired". Self-contained HTML; only the photo page
 * has a script, which makes the photo screen-sized on the phone before it is sent.
 */
final class Pages {
    private Pages() { }

    private static final String STYLE = "<style>"
            + ":root{color-scheme:dark}"
            + "body{margin:0;background:#16222f;color:#eef2f6;font:17px/1.45 -apple-system,system-ui,Roboto,sans-serif}"
            + "main{max-width:520px;margin:0 auto;padding:24px 16px 40px}"
            + "h1{font-size:24px;margin:0 0 6px}p{margin:8px 0;color:#c4ced8}"
            + "label{display:block;margin:20px 0 6px;font-weight:600}"
            + "textarea,input[type=text]{box-sizing:border-box;width:100%;padding:12px;border-radius:10px;"
            + "border:1px solid #3a4b5d;background:#0f1923;color:#eef2f6;font:inherit}"
            + "textarea{height:96px;word-break:break-all}"
            + ".swatches{display:flex;flex-wrap:wrap;gap:10px}"
            + ".swatches label{margin:0;font-weight:400}.swatches input{position:absolute;opacity:0}"
            + ".swatches span{display:block;width:40px;height:40px;border-radius:50%;border:3px solid transparent}"
            + ".swatches input:checked+span{border-color:#fff}"
            + "button,.button{display:block;width:100%;margin-top:26px;padding:14px;border:0;border-radius:10px;"
            + "background:#7cc8ee;color:#0d1722;font:600 18px system-ui,sans-serif;text-align:center;text-decoration:none}"
            + ".error{margin-top:16px;padding:12px;border-radius:10px;background:#5a2a2a;color:#ffdede}"
            + ".ok{margin-top:16px;padding:12px;border-radius:10px;background:#234a2c;color:#d8f5dc}"
            + "input[type=file]{box-sizing:border-box;width:100%;padding:12px;border-radius:10px;"
            + "border:1px dashed #3a4b5d;background:#0f1923;color:#c4ced8;font:inherit}"
            + "input[type=file]::file-selector-button{margin-right:12px;padding:8px 14px;border:0;border-radius:8px;"
            + "background:#2c3d4f;color:#eef2f6;font:600 15px system-ui,sans-serif}"
            + ".hint{font-size:15px}code{font-size:14px;color:#eef2f6}"
            + "</style>";

    private static String page(String title, String body) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + Forms.html(title) + "</title>" + STYLE + "</head><body><main>" + body + "</main></body></html>";
    }

    /** The form, filled in again with what was sent when error says what was wrong. */
    static String form(Context context, String code, String link, String name, int color, String error) {
        StringBuilder swatches = new StringBuilder("<div class=\"swatches\">");
        for (int i = 0; i < Feeds.PALETTE.length; i++) {
            String hex = String.format(java.util.Locale.ROOT, "#%06X", Feeds.PALETTE[i] & 0xFFFFFF);
            swatches.append("<label title=\"").append(Forms.html(context.getString(Feeds.PALETTE_NAMES[i])))
                    .append("\"><input type=\"radio\" name=\"color\" value=\"").append(i).append('"')
                    .append(i == color ? " checked" : "").append("><span style=\"background:").append(hex)
                    .append("\"></span></label>");
        }
        swatches.append("</div>");
        String body = "<h1>Add a calendar</h1>"
                + "<p>Paste a calendar's <b>secret address in iCal format</b>. In Google Calendar on the web: point at the "
                + "calendar, <b>⋮ → Settings and sharing → Integrate calendar</b>. On a phone, open calendar.google.com in "
                + "the browser and switch to the desktop site.</p>"
                + "<p class=\"hint\">A public calendar with no iCal address: paste its <b>public URL</b> or its "
                + "<b>Calendar ID</b> (same page) instead.</p>"
                + (error == null ? "" : "<div class=\"error\">" + Forms.html(error) + "</div>")
                + "<form method=\"post\" action=\"/add\">"
                + "<input type=\"hidden\" name=\"code\" value=\"" + Forms.html(code) + "\">"
                + "<label for=\"link\">Calendar link</label>"
                + "<textarea id=\"link\" name=\"link\" required autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\" "
                + "placeholder=\"https://calendar.google.com/calendar/ical/…/basic.ics\">" + Forms.html(link) + "</textarea>"
                + "<label for=\"name\">Name in the legend</label>"
                + "<input type=\"text\" id=\"name\" name=\"name\" maxlength=\"" + Forms.MAX_NAME + "\" placeholder=\"School\" value=\""
                + Forms.html(name) + "\">"
                + "<label>Color</label>" + swatches
                + "<button type=\"submit\">Add to the TV</button></form>"
                + "<p class=\"hint\">The link goes straight to your TV over your home network and stays there.</p>";
        return page("Add a calendar", body);
    }

    static String added(Context context, String code, String name) {
        String body = "<h1>Added “" + Forms.html(name) + "”</h1>"
                + "<p>It's on your TV now. Color, name and order can be changed there too: Calendar, then OK.</p>"
                + "<a class=\"button\" href=\"/?code=" + Forms.html(code) + "\">Add another calendar</a>";
        return page("Added", body);
    }

    static String expired(Context context) {
        return page("Expired", "<h1>This page has expired</h1>"
                + "<p>On the TV, open Calendar, press OK, choose <b>Add calendar</b> and scan the new code.</p>");
    }
}
