package cn.local.spark;

import android.app.AlarmManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public final class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case SparkSchedule.DAILY:
                deliverDaily(context, intent);
                break;
            case SparkSchedule.TEST:
                SparkService.scheduledPreview(context, intent.getStringExtra(SparkSchedule.PREVIEW_TARGET));
                break;
            case Intent.ACTION_BOOT_COMPLETED:
            case Intent.ACTION_TIME_CHANGED:
            case Intent.ACTION_TIMEZONE_CHANGED:
            case Intent.ACTION_MY_PACKAGE_REPLACED:
            case AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED:
                SparkSchedule.sync(context);
                break;
        }
    }

    private static void deliverDaily(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences("spark", Context.MODE_PRIVATE);
        long due = intent.getLongExtra(SparkSchedule.DUE_AT, 0);
        if (!prefs.getBoolean("enabled", false) || due == 0
                || due != prefs.getLong(SparkSchedule.NEXT_DAILY, 0)) {
            return;
        }
        if (System.currentTimeMillis() < due) {
            SparkSchedule.sync(context);
            return;
        }
        LocalDate dueDay = Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).toLocalDate();
        if (dueDay.equals(LocalDate.now())) {
            SparkService.queueDaily(prefs);
        }
        SparkSchedule.sync(context);
        SparkService.drain();
    }
}
