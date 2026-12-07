package io.github.keylock;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** После загрузки — сразу заблокировать; после обновления — убрать себя из «режима мыши». */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        Intent s = new Intent(c, LockService.class);
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            s.setAction(LockService.ACTION_LOCK);
        } else {
            MouseMode.removeSelf(c);
        }
        c.startService(s);
    }
}
