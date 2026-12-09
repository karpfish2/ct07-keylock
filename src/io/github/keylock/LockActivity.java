package io.github.keylock;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.CallLog;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;

/**
 * Экран блокировки. Все кнопки поглощаются; долгое «*» снимает блокировку.
 * Если что-то играет: 5 — пауза, 4/6 — трек назад/вперёд, удержание 4/6 — перемотка.
 * Красная (ENDCALL) сюда не приходит: её обрабатывает PhoneWindowManager (на блокировке — только сон).
 */
public class LockActivity extends Activity {
    private static final long USER_ACTIVITY_TIMEOUT_MS = 10_000;
    private static final long RAM_POLL_MS = 3_000;
    private static final long NP_TICK_MS = 1_000;
    /** Перемотка при удержании: скорость ×10 первые 2 с, дальше ×30; seekTo не чаще раза в 400 мс. */
    private static final long SCRUB_FAST_AFTER_MS = 2_000;
    private static final int SCRUB_RATE = 10, SCRUB_RATE_FAST = 30;
    private static final long SCRUB_SEEK_MS = 400;
    /** После отпускания держать на полосе выбранную позицию, пока плеер не пришлёт новую. */
    private static final long SCRUB_HOLD_MS = 1_500;

    private LockView view;
    private final Handler ui = new Handler();
    private HandlerThread worker;
    private Handler bg;
    private boolean unlocking;
    private NowPlaying np;
    private PowerManager pm;
    private int scrubDir;
    private long scrubPos, scrubStart, scrubLast, scrubSeekAt;
    private long holdPos, holdAt;

    private final BroadcastReceiver tick = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            view.invalidate();
        }
    };

    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            view.battery = level < 0 || scale <= 0 ? -1 : level * 100 / scale;
            view.charging = status == BatteryManager.BATTERY_STATUS_CHARGING;
            view.invalidate();
        }
    };

    private final Runnable loadCounts = new Runnable() {
        @Override
        public void run() {
            final int missed = LockData.missedCalls(LockActivity.this);
            final int sms = LockData.unreadSms(LockActivity.this);
            ui.post(new Runnable() {
                @Override
                public void run() {
                    view.missed = missed;
                    view.sms = sms;
                    view.invalidate();
                }
            });
        }
    };

    private final Runnable pollRam = new Runnable() {
        @Override
        public void run() {
            long[] m = LockData.ram(LockActivity.this);
            view.ramFree = m[0];
            view.ramTotal = m[1];
            view.invalidate();
            ui.postDelayed(this, RAM_POLL_MS);
        }
    };

    private final Runnable npTick = new Runnable() {
        @Override
        public void run() {
            updateNowPlaying();
        }
    };

    private ContentObserver counts;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        setUserActivityTimeout(w, USER_ACTIVITY_TIMEOUT_MS);
        view = new LockView(this);
        setContentView(view);
        worker = new HandlerThread("keylock");
        worker.start();
        bg = new Handler(worker.getLooper());
        counts = new ContentObserver(bg) {
            @Override
            public void onChange(boolean self) {
                bg.removeCallbacks(loadCounts);
                bg.postDelayed(loadCounts, 300);
            }
        };
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        np = new NowPlaying(this, ui, new NowPlaying.Listener() {
            @Override
            public void onNowPlayingChanged() {
                // Плеер прислал новое состояние: выбранная перемоткой позиция больше не нужна.
                if (scrubDir == 0) holdAt = 0;
                updateNowPlaying();
            }
        });
        MouseMode.removeSelf(this);
    }

    /** Перенести «Сейчас играет» в LockView и, пока играет, обновлять полосу раз в секунду. */
    private void updateNowPlaying() {
        ui.removeCallbacks(npTick);
        if (!np.active()) {
            scrubDir = 0;
            holdAt = 0;
            if (view.npTitle != null) {
                view.npTitle = null;
                view.invalidate();
            }
            return;
        }
        long now = SystemClock.uptimeMillis();
        boolean playing = np.playing();
        long pos;
        if (scrubDir != 0) {
            pos = scrubPos;
        } else if (holdAt > 0 && now - holdAt < SCRUB_HOLD_MS) {
            pos = holdPos + (playing ? now - holdAt : 0);
        } else {
            holdAt = 0;
            pos = np.position();
        }
        view.npTitle = np.title();
        view.npArtist = np.artist();
        view.npDuration = np.duration();
        view.npPosition = pos;
        view.npPlaying = playing;
        view.npScrubbing = scrubDir != 0;
        if (pm == null || pm.isInteractive()) view.invalidate();
        if (playing) ui.postDelayed(npTick, NP_TICK_MS);
    }

    private void startScrub(int dir, long t) {
        scrubDir = dir;
        scrubPos = holdAt > 0 ? holdPos : np.position();
        scrubStart = scrubLast = t;
        scrubSeekAt = 0;
        advanceScrub(t);
    }

    private void advanceScrub(long t) {
        long dt = t - scrubLast;
        scrubLast = t;
        int rate = t - scrubStart < SCRUB_FAST_AFTER_MS ? SCRUB_RATE : SCRUB_RATE_FAST;
        scrubPos += scrubDir * dt * rate;
        long dur = np.duration();
        // До самого конца не мотаем: иначе плеер сразу перейдёт к следующему треку.
        if (dur > 0 && scrubPos > dur - 1_000) scrubPos = Math.max(0, dur - 1_000);
        if (scrubPos < 0) scrubPos = 0;
        if (t - scrubSeekAt >= SCRUB_SEEK_MS) {
            scrubSeekAt = t;
            if (np.canSeek()) np.seekTo(scrubPos);
            else np.step(scrubDir);
        }
        updateNowPlaying();
    }

    private void finishScrub(long t) {
        advanceScrub(t);
        if (np.canSeek()) np.seekTo(scrubPos);
        holdPos = scrubPos;
        holdAt = SystemClock.uptimeMillis();
        scrubDir = 0;
        updateNowPlaying();
    }

    /** 4/5/6 при активном плеере. */
    private boolean mediaKey(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == KeyEvent.KEYCODE_5) {
            if (!down && !e.isCanceled()) np.playPause();
            return true;
        }
        int dir = k == KeyEvent.KEYCODE_6 ? 1 : -1;
        if (down) {
            if (e.getRepeatCount() == 0) return true;
            // Первый повтор (~0,5 с) приходит с FLAG_LONG_PRESS: началась перемотка.
            if (scrubDir == 0) startScrub(dir, e.getEventTime());
            else if (scrubDir == dir) advanceScrub(e.getEventTime());
            return true;
        }
        if (scrubDir == dir) {
            finishScrub(e.getEventTime());
        } else if (scrubDir == 0 && !e.isCanceled()) {
            if (dir > 0) np.next();
            else np.prev();
        }
        return true;
    }

    /** Таймаут экрана на блокировке, как у системного keyguard (скрытое поле LayoutParams). */
    private static void setUserActivityTimeout(Window w, long ms) {
        try {
            WindowManager.LayoutParams lp = w.getAttributes();
            WindowManager.LayoutParams.class.getField("userActivityTimeout").setLong(lp, ms);
            w.setAttributes(lp);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        bg.post(loadCounts);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter f = new IntentFilter(Intent.ACTION_TIME_TICK);
        f.addAction(Intent.ACTION_TIME_CHANGED);
        f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(tick, f);
        registerReceiver(battery, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        getContentResolver().registerContentObserver(CallLog.Calls.CONTENT_URI, true, counts);
        getContentResolver().registerContentObserver(LockData.SMS, true, counts);
        bg.post(loadCounts);
        ui.removeCallbacks(pollRam);
        pollRam.run();
        np.start();
    }

    @Override
    protected void onPause() {
        unregisterReceiver(tick);
        unregisterReceiver(battery);
        getContentResolver().unregisterContentObserver(counts);
        ui.removeCallbacks(pollRam);
        np.stop();
        scrubDir = 0;
        holdAt = 0;
        ui.removeCallbacks(npTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        // Закрыли не через разблокировку (такого быть не должно) — всё равно вернуть красной кнопке Home.
        if (!unlocking) Lock.releaseEndButton(this);
        worker.quit();
        super.onDestroy();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        switch (k) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(e);
            case KeyEvent.KEYCODE_STAR:
                // Первый повтор при удержании приходит с FLAG_LONG_PRESS (~0,5 с).
                if (e.getAction() == KeyEvent.ACTION_DOWN
                        && (e.getFlags() & KeyEvent.FLAG_LONG_PRESS) != 0 && !unlocking) {
                    unlocking = true;
                    Lock.unlock(this);
                } else if (e.getAction() == KeyEvent.ACTION_UP && !unlocking && !e.isCanceled()) {
                    view.flashHint();
                }
                return true;
            case KeyEvent.KEYCODE_4:
            case KeyEvent.KEYCODE_5:
            case KeyEvent.KEYCODE_6:
                if (np.active()) return mediaKey(e);
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) view.flashHint();
                return true;
            default:
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) view.flashHint();
                return true;
        }
    }
}
