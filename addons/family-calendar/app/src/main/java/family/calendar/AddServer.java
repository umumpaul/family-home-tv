package family.calendar;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The page a phone opens from Add calendar's QR code, served by the TV on the home network while that screen is open,
 * and only then. Every request needs the code shown on the TV, new each time the screen opens, so only someone who
 * can see the TV can add a calendar. A posted link is fetched before it is kept, so the phone hears at once whether
 * it is a calendar. One connection at a time; small requests only.
 */
final class AddServer {
    interface Listener {
        /** A calendar was added, by this name (called on the server's thread). */
        void added(String name);
    }

    private static final int PORT = 8765;
    private static final int MAX_REQUEST = 16 * 1024;
    private static final String CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private final Context context;
    private final Listener listener;
    final String code;
    private ServerSocket socket;
    private Thread thread;

    AddServer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        SecureRandom random = new SecureRandom();
        StringBuilder c = new StringBuilder();
        for (int i = 0; i < 6; i++) c.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        code = c.toString();
    }

    /** Starts listening; the page's address, or null when the TV has no network address. */
    String start() throws IOException {
        String ip = address();
        if (ip == null) return null;
        try {
            socket = new ServerSocket(PORT);
        } catch (IOException e) {
            socket = new ServerSocket(0);   // something else has the usual port
        }
        thread = new Thread(this::serve, "add-calendar");
        thread.start();
        return "http://" + ip + ":" + socket.getLocalPort() + "/?code=" + code;
    }

    void stop() {
        try {
            if (socket != null) socket.close();
        } catch (IOException e) {
            // closing anyway
        }
        socket = null;
        if (thread != null) thread.interrupt();
        thread = null;
    }

    private void serve() {
        ServerSocket server = socket;
        while (server != null && !server.isClosed()) {
            try (Socket client = server.accept()) {
                client.setSoTimeout(20_000);
                handle(client.getInputStream(), client.getOutputStream());
            } catch (SocketTimeoutException e) {
                // a phone that opened and never sent: next
            } catch (IOException e) {
                if (server.isClosed()) return;
            }
        }
    }

    private void handle(InputStream in, OutputStream out) throws IOException {
        String head = readHead(in);
        if (head == null) return;
        String[] first = head.split("\r\n", 2)[0].split(" ");
        if (first.length < 2) return;
        String method = first[0], target = first[1];
        String path = target.contains("?") ? target.substring(0, target.indexOf('?')) : target;
        Map<String, String> query = Forms.parse(target.contains("?") ? target.substring(target.indexOf('?') + 1) : "");
        if (method.equals("GET") && path.equals("/")) {
            if (!code.equals(query.get("code"))) send(out, 403, Pages.expired(context));
            else send(out, 200, Pages.form(context, code, "", "", 0, null));
        } else if (method.equals("POST") && path.equals("/add")) {
            Map<String, String> form = Forms.parse(new String(readBody(in, head, MAX_REQUEST), StandardCharsets.UTF_8));
            if (!code.equals(form.get("code"))) {
                send(out, 403, Pages.expired(context));
                return;
            }
            send(out, 200, add(form));
        } else {
            send(out, 404, Pages.expired(context));
        }
    }

    /** Checks and fetches the posted link, keeps the calendar, and gives the page to show the phone. */
    private String add(Map<String, String> form) {
        String pasted = form.getOrDefault("link", "");
        String name = Forms.name(form.get("name"), context.getString(R.string.default_name));
        int color = 0;
        try {
            color = Math.max(0, Math.min(Feeds.PALETTE.length - 1, Integer.parseInt(form.getOrDefault("color", "0"))));
        } catch (NumberFormatException e) {
            // the first colour
        }
        String link = Forms.link(pasted);
        if (link == null) return Pages.form(context, code, pasted, name, color, context.getString(R.string.web_bad_link));
        if (Feeds.demo(context)) return Pages.added(context, code, name);   // demo mode: shown as added, nothing kept
        try {
            Feeds.fetch(context, link);
        } catch (IOException e) {
            return Pages.form(context, code, pasted, name, color, context.getString(R.string.web_not_calendar));
        }
        Feeds.Calendar calendar = new Feeds.Calendar(name, Feeds.PALETTE[color], link, true, true);
        List<Feeds.Calendar> all = Feeds.saved(context);
        boolean replaced = false;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).url.equals(link)) {   // the same link again: a new name and colour for it
                all.set(i, calendar.inLegend(all.get(i).legend));   // and on again, if it was off
                replaced = true;
            }
        }
        if (!replaced) all.add(calendar);
        try {
            Feeds.save(context, all);
        } catch (IOException e) {
            return Pages.form(context, code, pasted, name, color, context.getString(R.string.web_not_saved));
        }
        listener.added(calendar.name);
        return Pages.added(context, code, name);
    }

    /** The request line and headers, up to the blank line. */
    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (head.size() < MAX_REQUEST) {
            int b = in.read();
            if (b < 0) return null;
            head.write(b);
            matched = (b == "\r\n\r\n".charAt(matched)) ? matched + 1 : (b == '\r' ? 1 : 0);
            if (matched == 4) return head.toString(StandardCharsets.ISO_8859_1.name());
        }
        return null;
    }

    private static byte[] readBody(InputStream in, String head, int max) throws IOException {
        int length = 0;
        for (String line : head.split("\r\n")) {
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                try {
                    length = Integer.parseInt(line.substring(15).trim());
                } catch (NumberFormatException e) {
                    length = 0;
                }
            }
        }
        if (length < 0 || length > max) throw new IOException("request too large");
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(body, read, length - read);
            if (n < 0) throw new IOException("cut short");
            read += n;
        }
        return body;
    }

    private static void send(OutputStream out, int status, String html) throws IOException {
        send(out, status, "text/html", html);
    }

    private static void send(OutputStream out, int status, String type, String text) throws IOException {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        String reason = status == 200 ? "OK" : status == 400 ? "Bad Request" : status == 403 ? "Forbidden" : "Not Found";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\nContent-Type: " + type + "; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\n"
                + "X-Frame-Options: DENY\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    /** The TV's address on the home network: Wi-Fi or Ethernet, IPv4, not loopback. */
    static String address() {
        try {
            String fallback = null;
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress a : Collections.list(nif.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
                    String name = nif.getName();
                    if (name.startsWith("wlan") || name.startsWith("eth")) return a.getHostAddress();
                    if (fallback == null) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
