package io.github.keylock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Весь экран блокировки одним View: часы, дата, счётчики, подсказка «удерживайте *». */
final class LockView extends View {
    private static final long HINT_MS = 1500;

    private final float d;
    private final ThemeColors t;
    private final Paint clock = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path lockPath = new Path();
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("EEEE, d MMMM", new Locale("ru"));

    int missed = -1, sms = -1;
    long ramFree, ramTotal;
    int battery = -1;
    boolean charging;
    private long hintUntil;

    LockView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        t = ThemeColors.from(ThemeColors.SEEDS[ThemeColors.defaultSeed(c, 0)], true);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clock.setTextAlign(Paint.Align.CENTER);
        clock.setTextSize(64 * d);
        text.setTextSize(17 * d);
        setFocusable(false);
    }

    /** Нажата не та кнопка: подсветить подсказку. */
    void flashHint() {
        hintUntil = SystemClock.uptimeMillis() + HINT_MS;
        invalidate();
        postInvalidateDelayed(HINT_MS + 50);
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth(), h = getHeight();
        cv.drawColor(t.surface);
        float cx = w / 2f;

        // Часы и дата.
        Date now = new Date();
        String time = DateFormat.is24HourFormat(getContext())
                ? new SimpleDateFormat("HH:mm", Locale.US).format(now)
                : new SimpleDateFormat("h:mm", Locale.US).format(now);
        clock.setColor(t.onSurface);
        float y = h * 0.08f + 64 * d * 0.75f;
        cv.drawText(time, cx, y, clock);

        String date = dateFmt.format(now);
        if (!date.isEmpty()) date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(17 * d);
        text.setColor(t.primary);
        y += 26 * d;
        cv.drawText(date, cx, y, text);

        // Карточки со счётчиками.
        float pad = 12 * d, rowH = 34 * d, gap = 6 * d;
        y += 18 * d;
        if (missed >= 0) {
            row(cv, pad, y, w - pad, y + rowH, "Пропущенные", String.valueOf(missed), missed > 0);
            y += rowH + gap;
        }
        if (sms >= 0) {
            row(cv, pad, y, w - pad, y + rowH, "Новые SMS", String.valueOf(sms), sms > 0);
            y += rowH + gap;
        }
        if (ramTotal > 0) {
            row(cv, pad, y, w - pad, y + rowH, "Свободно ОЗУ",
                    (ramFree >> 20) + " / " + (ramTotal >> 20) + " МБ", false);
            y += rowH + gap;
        }
        if (battery >= 0) {
            row(cv, pad, y, w - pad, y + rowH, charging ? "Заряжается" : "Заряд",
                    battery + " %", charging);
        }

        // Подсказка внизу.
        boolean hl = SystemClock.uptimeMillis() < hintUntil;
        float hintY = h - 14 * d;
        text.setTextSize(15 * d);
        text.setTextAlign(Paint.Align.CENTER);
        String hint = "Удерживайте ✱ для разблокировки";
        if (hl) {
            float tw = text.measureText(hint);
            r.set(cx - tw / 2 - 10 * d, hintY - 18 * d, cx + tw / 2 + 10 * d, hintY + 7 * d);
            fill.setColor(t.primaryContainer);
            cv.drawRoundRect(r, r.height() / 2, r.height() / 2, fill);
        }
        text.setColor(hl ? t.onPrimaryContainer : t.onSurfaceVariant);
        cv.drawText(hint, cx, hintY, text);

        drawLock(cv, cx, hintY - 34 * d, hl ? t.primary : t.outline);
    }

    private void row(Canvas cv, float l, float top, float rgt, float bot, String label, String value, boolean accent) {
        r.set(l, top, rgt, bot);
        fill.setColor(accent ? t.primaryContainer : t.surfaceContainerHigh);
        cv.drawRoundRect(r, 12 * d, 12 * d, fill);
        text.setTextSize(17 * d);
        float base =(top + bot) / 2 - (text.descent() + text.ascent()) / 2;
        text.setColor(accent ? t.onPrimaryContainer : t.onSurfaceVariant);
        text.setTextAlign(Paint.Align.LEFT);
        cv.drawText(label, l + 12 * d, base, text);
        text.setColor(accent ? t.onPrimaryContainer : t.onSurface);
        text.setTextAlign(Paint.Align.RIGHT);
        cv.drawText(value, rgt - 12 * d, base, text);
    }

    /** Маленький замок: дужка-дуга и корпус. */
    private void drawLock(Canvas cv, float cx, float cy, int color) {
        float s = d;
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(3 * s);
        r.set(cx - 7 * s, cy - 13 * s, cx + 7 * s, cy + 1 * s);
        lockPath.reset();
        lockPath.moveTo(cx - 7 * s, cy + 2 * s);
        lockPath.lineTo(cx - 7 * s, cy - 6 * s);
        lockPath.arcTo(r, 180, 180);
        lockPath.lineTo(cx + 7 * s, cy + 2 * s);
        cv.drawPath(lockPath, fill);
        fill.setStyle(Paint.Style.FILL);
        r.set(cx - 11 * s, cy, cx + 11 * s, cy + 16 * s);
        cv.drawRoundRect(r, 3 * s, 3 * s, fill);
    }
}
