package io.github.keylock;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.telephony.TelephonyManager;

import java.util.List;

/**
 * Состояние блокировки (живёт в persistent-процессе).
 *
 * Пока экран заблокирован, красная кнопка (ENDCALL) должна только гасить экран: при
 * end_button_behavior=3 она сделала бы Home, и лаунчер встал бы поверх блокировки. Поэтому на время
 * блокировки ставим 2 (только сон), а прежнее значение храним в prefs и возвращаем при разблокировке
 * и при каждом старте процесса (если процесс упал, пока было заблокировано).
 */
final class Lock {
    private static final String END = "end_button_behavior";
    private static final int END_SLEEP = 2;
    /** Persisted-признак активной блокировки: переживает смерть процесса и обновление APK. */
    private static final String LOCKED = "locked";

    /**
     * Экраны, которые сами показываются поверх блокировки (звонок, будильник, напоминание, flash-SMS).
     * Если такой экран наверху, когда гаснет экран, блокировку поверх него не кладём.
     */
    private static final String[] OVER_LOCK = {
            "io.github.keyphone.InCallActivity",
            "io.github.keyclock.RingActivity",
            "io.github.keycal.AlertActivity",
            "io.github.keysms.FlashActivity",
            "com.android.incallui.InCallActivity",
            "com.android.phone.EmergencyDialer",
    };

    private Lock() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("lock", Context.MODE_PRIVATE);
    }

    /** Экран погас: заблокировать, если сейчас не звонок и наверху не экран «поверх блокировки». */
    static void onScreenOff(Context c) {
        TelephonyManager tm = (TelephonyManager) c.getSystemService(Context.TELEPHONY_SERVICE);
        if (tm != null && tm.getCallState() != TelephonyManager.CALL_STATE_IDLE) return;
        ComponentName top = topActivity(c);
        if (top != null) {
            String cls = top.getClassName();
            if (cls.equals(LockActivity.class.getName())) return;
            for (String s : OVER_LOCK) if (cls.equals(s)) return;
        }
        lock(c);
    }

    static void lock(Context c) {
        prefs(c).edit().putBoolean(LOCKED, true).commit();
        holdEndButton(c);
        Intent i = new Intent(c, LockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                        | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        c.startActivity(i);
    }

    static boolean isLocked(Context c) {
        return prefs(c).getBoolean(LOCKED, false);
    }

    static void unlock(Activity a) {
        releaseEndButton(a);
        prefs(a).edit().putBoolean(LOCKED, false).commit();
        a.finish();
        a.overridePendingTransition(0, 0);
    }

    private static ComponentName topActivity(Context c) {
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            @SuppressWarnings("deprecation")
            List<ActivityManager.RunningTaskInfo> t = am.getRunningTasks(1);
            return t == null || t.isEmpty() ? null : t.get(0).topActivity;
        } catch (Exception e) {
            return null;
        }
    }

    static void holdEndButton(Context c) {
        try {
            int cur = Settings.System.getInt(c.getContentResolver(), END, END_SLEEP);
            if (cur == END_SLEEP) return;
            prefs(c).edit().putInt("saved_end", cur).commit();
            Settings.System.putInt(c.getContentResolver(), END, END_SLEEP);
        } catch (Exception ignored) {
            // нет WRITE_SETTINGS: красная по-прежнему будет Home, но блокировка работает
        }
    }

    static void releaseEndButton(Context c) {
        SharedPreferences p = prefs(c);
        int saved = p.getInt("saved_end", -1);
        if (saved < 0) return;
        try {
            if (Settings.System.getInt(c.getContentResolver(), END, END_SLEEP) == END_SLEEP) {
                Settings.System.putInt(c.getContentResolver(), END, saved);
            }
            p.edit().remove("saved_end").commit();
        } catch (Exception ignored) {
        }
    }
}
