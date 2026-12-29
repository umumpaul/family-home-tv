package family.calendar;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * The family's calendars: the list, adding one from a phone (Add calendar's QR code), turning one off, recolouring
 * or removing it, and the Up next on Home switch. The week/month/day screens, weather, maps and seasonal
 * backgrounds of the app this is trimmed from are deliberately not here: Home's Up next panel is the display.
 */
public final class CalendarsActivity extends Activity {
    private static final int ADD = 41;
    private LinearLayout list;
    private TextView heading, note;
    private List<Feeds.Calendar> calendars;
    private int options = -1;          // index of the calendar whose choices are open, or -1 for the list
    private boolean confirmRemove;
    private boolean syncing;
    private String focused = "";       // the row text to keep focus on across re-renders

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Demo mode for screenshots and testing, as the reference app: --ez demo true shows the example family's
        // calendars from assets/demo instead of the saved ones, and nothing done in it is saved. --ez demo false
        // leaves it (restart with -S so the change is read at once).
        if (getIntent().hasExtra("demo")) Feeds.setDemo(this, getIntent().getBooleanExtra("demo", false));
        float d = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF101418);
        int pad = Math.round(40 * d);
        root.setPadding(pad, Math.round(28 * d), pad, pad);
        heading = new TextView(this);
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(30);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(heading);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(scroll, new LinearLayout.LayoutParams(Math.round(560 * d), ViewGroup.LayoutParams.MATCH_PARENT));
        note = new TextView(this);
        note.setTextColor(0xCCFFFFFF);
        note.setTextSize(17);
        note.setLineSpacing(0, 1.15f);
        LinearLayout.LayoutParams noteLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        noteLp.leftMargin = Math.round(48 * d);
        noteLp.topMargin = Math.round(8 * d);
        body.addView(note, noteLp);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        calendars = Feeds.saved(this);
        list.removeAllViews();
        if (options >= 0 && options < calendars.size()) {
            renderOptions(calendars.get(options));
        } else {
            options = -1;
            renderList();
        }
        // Keep the same row focused after a change, as the launcher's Parent area does.
        for (int i = 0; i < list.getChildCount(); i++) {
            if (((Button) list.getChildAt(i)).getText().toString().equals(focused)) {
                list.getChildAt(i).requestFocus();
                break;
            }
        }
    }

    private void renderList() {
        heading.setText(getString(R.string.calendars_title, NextProvider.home(this) == NextProvider.HOME_PANEL
                ? getString(R.string.home_panel_on) : getString(R.string.home_panel_off)));
        for (int i = 0; i < calendars.size(); i++) {
            int index = i;
            Feeds.Calendar c = calendars.get(i);
            row(label(c), () -> {
                options = index;
                confirmRemove = false;
                focused = "";
                render();
            });
        }
        row(getString(R.string.add_calendar_row), () -> {
            focused = "";
            startActivityForResult(new Intent(this, AddActivity.class), ADD);
        });
        boolean panel = NextProvider.home(this) == NextProvider.HOME_PANEL;
        row(getString(panel ? R.string.home_panel_turn_off : R.string.home_panel_turn_on), () -> {
            NextProvider.setHome(this, panel ? NextProvider.HOME_OFF : NextProvider.HOME_PANEL);
            notifyHome();
            render();
        });
        row(getString(R.string.sync_now), this::syncNow);
        note.setText(R.string.calendars_note);
    }

    /** Fetches every enabled calendar ignoring the 15-minute throttle, then tells Home to re-read Up next. */
    private void syncNow() {
        if (syncing) return;
        syncing = true;
        note.setText(R.string.syncing_note);
        android.app.Application app = getApplication();
        new Thread(() -> {
            boolean result;
            try {
                result = Feeds.load(app).refresh(app, true);
            } catch (Exception e) {
                result = false;
            }
            final boolean ok = result;
            runOnUiThread(() -> {
                syncing = false;
                notifyHome();
                if (!isFinishing() && options < 0) {
                    note.setText(ok ? R.string.sync_done_note : R.string.sync_failed_note);
                }
            });
        }, "calendar-sync").start();
    }

    private void renderOptions(Feeds.Calendar c) {
        heading.setText(c.name);
        row(getString(c.enabled ? R.string.calendar_turn_off : R.string.calendar_turn_on), () -> {
            save(options, c.turned(!c.enabled));
        });
        int colorIndex = 0;
        for (int i = 0; i < Feeds.PALETTE.length; i++) if (Feeds.PALETTE[i] == c.color) colorIndex = i;
        row(getString(R.string.calendar_color, getString(Feeds.PALETTE_NAMES[colorIndex])), () -> {
            int next = 0;
            for (int i = 0; i < Feeds.PALETTE.length; i++) if (Feeds.PALETTE[i] == c.color) next = (i + 1) % Feeds.PALETTE.length;
            save(options, c.colored(Feeds.PALETTE[next]));
        });
        row(getString(confirmRemove ? R.string.calendar_remove_confirm : R.string.calendar_remove, c.name), () -> {
            if (!confirmRemove) {
                confirmRemove = true;
                focused = "";
                render();
                return;
            }
            calendars.remove(options);
            write(calendars);
            options = -1;
            confirmRemove = false;
            focused = "";
            render();
        });
        row(getString(R.string.back_to_calendars), () -> {
            options = -1;
            confirmRemove = false;
            focused = "";
            render();
        });
        note.setText(R.string.calendar_options_note);
    }

    /** Replaces one calendar and saves; the Home provider hears about it at once. */
    private void save(int index, Feeds.Calendar replacement) {
        calendars.set(index, replacement);
        write(calendars);
        focused = "";
        render();
    }

    private void write(List<Feeds.Calendar> all) {
        try {
            Feeds.save(this, all);
            notifyHome();
        } catch (java.io.IOException e) {
            note.setText(R.string.calendar_save_failed);
        }
    }

    private void notifyHome() {
        getContentResolver().notifyChange(Uri.parse("content://family.calendar.next"), null);
    }

    /** "● Name", with the dot in the calendar's colour. */
    private CharSequence label(Feeds.Calendar c) {
        String text = "\u25CF " + c.name + (c.enabled ? "" : getString(R.string.calendar_off_suffix));
        android.text.SpannableString out = new android.text.SpannableString(text);
        out.setSpan(new android.text.style.ForegroundColorSpan(c.color), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return out;
    }

    private void row(CharSequence text, Runnable action) {
        float d = getResources().getDisplayMetrics().density;
        Button b = new Button(this);
        // A leading "●" takes the calendar's colour when there is one; the text itself is the focus key.
        b.setText(text);
        b.setTextSize(19);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x26FFFFFF);
        bg.setCornerRadius(12 * d);
        b.setBackground(bg);
        b.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) focused = b.getText().toString();
            bg.setColor(hasFocus ? 0x66FFFFFF : 0x26FFFFFF);
        });
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(8 * d);
        list.addView(b, lp);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == ADD && result == RESULT_OK) {
            options = -1;
            focused = "";
            notifyHome();
        }
    }

    @Override
    public void onBackPressed() {
        if (options >= 0) {
            options = -1;
            confirmRemove = false;
            focused = "";
            render();
        } else {
            super.onBackPressed();
        }
    }
}
