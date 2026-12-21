package family.calendar;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.IOException;

import io.nayuki.qrcodegen.QrCode;

/**
 * Add calendar: a QR code for a phone, which opens the TV's own page ({@link AddServer}) to paste a calendar's link,
 * name it and pick its colour. The page exists while this screen is open; Back closes it.
 */
public final class AddActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private AddServer server;
    private int added;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_add);
    }

    @Override
    protected void onResume() {
        super.onResume();
        TextView address = findViewById(R.id.address), status = findViewById(R.id.status);
        server = new AddServer(this, name -> main.post(() -> {
            if (isDestroyed()) return;
            added++;
            status.setText(getString(R.string.add_done, name));
        }));
        String url;
        try {
            url = server.start();
        } catch (IOException e) {
            url = null;
        }
        if (url == null) {
            address.setText(R.string.add_no_network);
            ((ImageView) findViewById(R.id.qr)).setImageDrawable(null);
            return;
        }
        // Also written out, for typing into a computer's browser.
        // Demo mode (screenshots): an example address in place of the TV's own, in the text and the QR code.
        if (Feeds.demo(this)) url = url.replaceFirst("//[^:/]+", "//192.168.1.50");
        address.setText(getString(R.string.add_address, url));
        ((ImageView) findViewById(R.id.qr)).setImageBitmap(qr(url));
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (server != null) server.stop();   // the page is gone once this screen is
        server = null;
    }

    @Override
    public void finish() {
        setResult(added > 0 ? RESULT_OK : RESULT_CANCELED);
        super.finish();
    }

    /** The QR code, black on white with the standard quiet zone, drawn large so scaling it down stays sharp. */
    private static Bitmap qr(String text) {
        QrCode code = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        int border = 4, modules = code.size + border * 2, scale = 16;
        int[] pixels = new int[modules * scale * modules * scale];
        for (int y = 0; y < modules * scale; y++) {
            for (int x = 0; x < modules * scale; x++) {
                boolean dark = code.getModule(x / scale - border, y / scale - border);
                pixels[y * modules * scale + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        return Bitmap.createBitmap(pixels, modules * scale, modules * scale, Bitmap.Config.ARGB_8888);
    }
}
