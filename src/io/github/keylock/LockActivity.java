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
import android.provider.CallLog;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;

/**
 * Экран блокировки. Все кнопки поглощаются; долгое «*» снимает блокировку.
 * Красная (ENDCALL) сюда не приходит: её обрабатывает PhoneWindowManager (на блокировке — только сон).
 */
public class LockActivity extends Activity {
    private static final long USER_ACTIVITY_TIMEOUT_MS = 10_000;
    private static final long RAM_POLL_MS = 3_000;

    private LockView view;
    private final Handler ui = new Handler();
    private HandlerThread worker;
    private Handler bg;
    private boolean unlocking;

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
        MouseMode.removeSelf(this);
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
    }

    @Override
    protected void onPause() {
        unregisterReceiver(tick);
        unregisterReceiver(battery);
        getContentResolver().unregisterContentObserver(counts);
        ui.removeCallbacks(pollRam);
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
            default:
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) view.flashHint();
                return true;
        }
    }
}
