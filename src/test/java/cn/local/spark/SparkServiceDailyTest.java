package cn.local.spark;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SparkServiceDailyTest {
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("spark", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
        Roster.save(prefs, Arrays.asList(
                new Roster.Entry(false, "阿明", "早"),
                new Roster.Entry(true, "周末群", "大家好")
        ), null);
        prefs.edit().putBoolean("enabled", true).putInt("hour", 8).putInt("minute", 0).commit();
    }

    @Test
    public void queueDailySnapshotsCurrentRosterAndConsumesAlarm() throws Exception {
        long due = System.currentTimeMillis() - 1000;
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, due).commit();

        SparkService.queueDaily(prefs);

        assertFalse(prefs.contains(SparkSchedule.NEXT_DAILY));
        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        assertEquals(due, batch.getLong("id"));
        assertEquals(LocalDate.now().toString(), batch.getString("day"));
        assertEquals(8 * 60, batch.getInt("minute"));
        JSONArray rows = batch.getJSONArray("rows");
        assertEquals(2, rows.length());
        assertEquals("阿明", rows.getJSONArray(0).getString(1));
        assertEquals("周末群", rows.getJSONArray(1).getString(1));
        assertEquals("待处理", rows.getJSONArray(0).getString(3));
        assertTrue(SparkService.dailyReport(prefs).contains("已处理 0/2"));
    }

    @Test
    public void queueDailyIgnoresDuplicateAlarmId() throws Exception {
        long due = 123456789L;
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, due).commit();
        SparkService.queueDaily(prefs);
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, due).commit();

        SparkService.queueDaily(prefs);

        assertFalse(prefs.contains(SparkSchedule.NEXT_DAILY));
        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        assertEquals(due, batch.getLong("id"));
        assertEquals(2, batch.getJSONArray("rows").length());
    }

    @Test
    public void discardInvalidDailyCancelsOpenRowsWhenDisabled() throws Exception {
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, 42L).commit();
        SparkService.queueDaily(prefs);
        prefs.edit().putBoolean("enabled", false).commit();

        SparkService.discardInvalidDaily(prefs);

        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        JSONArray first = batch.getJSONArray("rows").getJSONArray(0);
        assertEquals("已取消", first.getString(3));
        assertEquals("每日任务已关闭", first.getString(4));
    }

    @Test
    public void discardInvalidDailyCancelsRemovedTargets() throws Exception {
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, 99L).commit();
        SparkService.queueDaily(prefs);
        Roster.save(prefs, Arrays.asList(new Roster.Entry(false, "阿明", "早")), null);

        SparkService.discardInvalidDaily(prefs);

        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        JSONArray friend = batch.getJSONArray("rows").getJSONArray(0);
        JSONArray group = batch.getJSONArray("rows").getJSONArray(1);
        assertEquals("待处理", friend.getString(3));
        assertEquals("已取消", group.getString(3));
        assertEquals("日期、时间或该目标设置已变更", group.getString(4));
    }

    @Test
    public void discardInvalidDailyKeepsAttemptedInFlightRowForReview() throws Exception {
        prefs.edit().putLong(SparkSchedule.NEXT_DAILY, 7L).commit();
        SparkService.queueDaily(prefs);

        JSONObject batch = new JSONObject(prefs.getString("dailyBatchV2", ""));
        JSONArray rows = batch.getJSONArray("rows");
        JSONArray first = rows.getJSONArray(0);
        first.put(3, "处理中");
        first.put(4, "");
        prefs.edit()
                .putString("dailyBatchV2", batch.toString())
                .putBoolean("attemptedV2/" + LocalDate.now() + "/friend/阿明", true)
                .putBoolean("enabled", false)
                .commit();

        SparkService.discardInvalidDaily(prefs);

        JSONObject updated = new JSONObject(prefs.getString("dailyBatchV2", ""));
        JSONArray row = updated.getJSONArray("rows").getJSONArray(0);
        assertEquals("待核对", row.getString(3));
        assertEquals("已记录发送尝试，请在抖音核对", row.getString(4));
    }
}
