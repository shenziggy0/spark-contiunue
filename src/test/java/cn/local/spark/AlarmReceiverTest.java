package cn.local.spark;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AlarmReceiverTest {
    private Context context;
    private SharedPreferences prefs;
    private final AlarmReceiver receiver = new AlarmReceiver();

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("spark", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        Roster.save(prefs, Collections.singletonList(new Roster.Entry(false, "阿明", "早")), null);
        prefs.edit().putBoolean("enabled", true).putInt("hour", 8).putInt("minute", 0).commit();
    }

    @Test
    public void dailyAlarmQueuesBatchWhenDueMatches() throws Exception {
        long due = System.currentTimeMillis() - 5_000;
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, due).commit();

        receiver.onReceive(context, new Intent(SparkSchedule.DAILY).putExtra(SparkSchedule.DUE_AT, due));

        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        assertEquals(due, batch.getLong("id"));
        assertEquals("阿明", batch.getJSONArray("rows").getJSONArray(0).getString(1));
        assertTrue(prefs.getString("status", "").contains("每日任务已到点"));
    }

    @Test
    public void dailyAlarmIgnoresMismatchedDue() {
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, 200L).commit();

        receiver.onReceive(context, new Intent(SparkSchedule.DAILY).putExtra(SparkSchedule.DUE_AT, 100L));

        assertFalse(prefs.contains("dailyBatchV2"));
        assertEquals(200L, prefs.getLong(SparkSchedule.NEXT_DAILY, 0));
    }

    @Test
    public void dailyAlarmIgnoresWhenDisabled() {
        long due = System.currentTimeMillis() - 5_000;
        prefs.edit().putBoolean("enabled", false).putLong(SparkSchedule.NEXT_DAILY, due).commit();

        receiver.onReceive(context, new Intent(SparkSchedule.DAILY).putExtra(SparkSchedule.DUE_AT, due));

        assertFalse(prefs.contains("dailyBatchV2"));
    }

    @Test
    public void dailyAlarmReschedulesWhenFiredEarly() {
        long due = System.currentTimeMillis() + 60_000;
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, due).commit();

        receiver.onReceive(context, new Intent(SparkSchedule.DAILY).putExtra(SparkSchedule.DUE_AT, due));

        assertFalse(prefs.contains("dailyBatchV2"));
        assertTrue(prefs.contains(SparkSchedule.NEXT_DAILY));
    }

    @Test
    public void bootCompletedResyncsEnabledSchedule() {
        receiver.onReceive(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertTrue(prefs.getLong(SparkSchedule.NEXT_DAILY, 0) > 0);
    }
}
