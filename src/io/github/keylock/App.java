package io.github.keylock;

import android.app.Application;
import android.content.Intent;

/** Persistent-процесс стартует при загрузке системы; отсюда поднимаем сервис блокировки. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        startService(new Intent(this, LockService.class));
    }
}
