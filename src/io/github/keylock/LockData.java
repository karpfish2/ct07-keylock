package io.github.keylock;

import android.app.ActivityManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CallLog;

/** Счётчики для экрана блокировки. -1 = нет прав или ошибка (строка тогда не показывается). */
final class LockData {
    static final Uri SMS = Uri.parse("content://sms");
    private static final Uri SMS_INBOX = Uri.parse("content://sms/inbox");

    private LockData() {}

    static int count(Context c, Uri uri, String where) {
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{"_id"}, where, null, null)) {
            return cur == null ? -1 : cur.getCount();
        } catch (Exception e) {
            return -1;
        }
    }

    static int missedCalls(Context c) {
        return count(c, CallLog.Calls.CONTENT_URI,
                CallLog.Calls.TYPE + "=" + CallLog.Calls.MISSED_TYPE + " AND " + CallLog.Calls.NEW + "=1");
    }

    static int unreadSms(Context c) {
        return count(c, SMS_INBOX, "read=0");
    }

    /** {свободно, всего} в байтах. */
    static long[] ram(Context c) {
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return new long[]{mi.availMem, mi.totalMem};
    }
}
