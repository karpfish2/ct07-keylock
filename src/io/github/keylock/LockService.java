package io.github.keylock;

import android.app.KeyguardManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.IBinder;

/**
 * Выключает системный keyguard и показывает LockActivity, когда гаснет экран.
 * KeyguardLock держится процессом: если KeyLock умрёт или его удалят, система сама вернёт свой keyguard.
 */
public class LockService extends Service {
    static final String ACTION_LOCK = "io.github.keylock.LOCK";

    private KeyguardManager.KeyguardLock keyguard;

    private final BroadcastReceiver screenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            Lock.onScreenOff(c);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        MouseMode.removeSelf(this);
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        @SuppressWarnings("deprecation")
        KeyguardManager.KeyguardLock k = km.newKeyguardLock("keylock");
        keyguard = k;
        keyguard.disableKeyguard();
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        registerReceiver(screenOff, f);
        // Процесс перезапустился, пока экран был заблокирован: замок нужно показать снова.
        if (Lock.isLocked(this)) Lock.lock(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_LOCK.equals(intent.getAction())) {
            Lock.lock(this);
        } else if (Lock.isLocked(this)) {
            // START_STICKY после смерти процесса приходит с null intent; при обновлении — без action.
            Lock.lock(this);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        unregisterReceiver(screenOff);
        keyguard.reenableKeyguard();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
