package cn.local.spark;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;

public final class SparkSchedule {
    static final String DAILY = "cn.local.spark.DAILY";
    static final String TEST = "cn.local.spark.TEST";
    static final String DUE_AT = "dueAt";
    static final String PREVIEW_TARGET = "previewTarget";
    static final String NEXT_DAILY = "nextDailyAt";

    private SparkSchedule() {}

    public static void sync(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("spark", Context.MODE_PRIVATE);
        SparkService.discardInvalidDaily(prefs);
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (!prefs.getBoolean("enabled", false)) {
            PendingIntent old = pending(context, DAILY, 0, PendingIntent.FLAG_NO_CREATE);
            if (old != null) {
                alarms.cancel(old);
                old.cancel();
            }
            prefs.edit().remove(NEXT_DAILY).apply();
            return;
        }

        ZonedDateTime now = ZonedDateTime.now();
        LocalTime time = LocalTime.of(prefs.getInt("hour", 8), prefs.getInt("minute", 0));
        long due = nextDaily(now, time, prefs.getLong(NEXT_DAILY, 0));
        PendingIntent operation = pending(context, DAILY, due, PendingIntent.FLAG_UPDATE_CURRENT);
        arm(alarms, AlarmManager.RTC_WAKEUP, due, operation);
        prefs.edit().putLong(NEXT_DAILY, due).apply();
    }

    static long nextDaily(ZonedDateTime now, LocalTime time, long previouslyArmed) {
        LocalDate today = now.toLocalDate();
        long due = today.atTime(time).atZone(now.getZone()).toInstant().toEpochMilli();
        // 手机停机数日后也只补今天。首次启用并且今天已经过点时，从明天开始。
        boolean missedDay = previouslyArmed > 0 && Instant.ofEpochMilli(previouslyArmed)
                .atZone(now.getZone()).toLocalDate().isBefore(today);
        if (due > now.toInstant().toEpochMilli() || due == previouslyArmed || missedDay) {
            return due;
        }
        return today.plusDays(1).atTime(time).atZone(now.getZone()).toInstant().toEpochMilli();
    }

    public static void test(Context context, int seconds) {
        if (seconds < 1) {
            throw new IllegalArgumentException("预演延时至少为 1 秒");
        }
        long triggerTime = SystemClock.elapsedRealtime() + seconds * 1000L;
        String target = SparkService.previewTarget(context.getSharedPreferences("spark", Context.MODE_PRIVATE));
        Intent test = new Intent(context, AlarmReceiver.class).setAction(TEST).putExtra(PREVIEW_TARGET, target);
        test.setPackage(context.getPackageName());
        PendingIntent operation = PendingIntent.getBroadcast(context, 0, test,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        arm(context.getSystemService(AlarmManager.class), AlarmManager.ELAPSED_REALTIME_WAKEUP,
                triggerTime, operation);
    }

    private static PendingIntent pending(Context context, String action, long due, int flags) {
        // 显式组件 Intent + FLAG_IMMUTABLE，满足 Android 12+ 对 PendingIntent 可变性的要求。
        Intent intent = new Intent(context, AlarmReceiver.class).setAction(action);
        intent.setPackage(context.getPackageName());
        intent.putExtra(DUE_AT, due);
        return PendingIntent.getBroadcast(context, 0, intent, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void arm(AlarmManager alarms, int type, long when, PendingIntent operation) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(type, when, operation);
        } else {
            alarms.setExactAndAllowWhileIdle(type, when, operation);
        }
    }
}
