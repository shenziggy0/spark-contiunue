package cn.local.spark;

import org.junit.Test;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SparkScheduleTest {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final LocalTime EIGHT = LocalTime.of(8, 0);

    @Test
    public void firstEnableBeforeDueUsesToday() {
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 19, 7, 30, 0, 0, ZONE);
        long due = SparkSchedule.nextDaily(now, EIGHT, 0);
        assertEquals(ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, ZONE).toInstant().toEpochMilli(), due);
    }

    @Test
    public void firstEnableAfterDueUsesTomorrow() {
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 19, 8, 0, 1, 0, ZONE);
        long due = SparkSchedule.nextDaily(now, EIGHT, 0);
        assertEquals(ZonedDateTime.of(2026, 12, 20, 8, 0, 0, 0, ZONE).toInstant().toEpochMilli(), due);
    }

    @Test
    public void alreadyArmedTodayKeepsSameInstantEvenAfterDue() {
        ZonedDateTime dueTime = ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, ZONE);
        ZonedDateTime now = dueTime.plusMinutes(5);
        long armed = dueTime.toInstant().toEpochMilli();
        assertEquals(armed, SparkSchedule.nextDaily(now, EIGHT, armed));
    }

    @Test
    public void missedPreviousDayCatchesUpTodayOnly() {
        ZonedDateTime yesterday = ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, ZONE);
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 19, 9, 15, 0, 0, ZONE);
        long due = SparkSchedule.nextDaily(now, EIGHT, yesterday.toInstant().toEpochMilli());
        assertEquals(ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, ZONE).toInstant().toEpochMilli(), due);
        assertTrue(due < now.toInstant().toEpochMilli());
    }

    @Test
    public void stillBeforeDueKeepsTodayEvenIfPreviouslyArmedYesterday() {
        ZonedDateTime yesterday = ZonedDateTime.of(2026, 12, 18, 8, 0, 0, 0, ZONE);
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 19, 7, 0, 0, 0, ZONE);
        long due = SparkSchedule.nextDaily(now, EIGHT, yesterday.toInstant().toEpochMilli());
        assertEquals(ZonedDateTime.of(2026, 12, 19, 8, 0, 0, 0, ZONE).toInstant().toEpochMilli(), due);
    }

    @Test
    public void customMinuteIsHonored() {
        LocalTime time = LocalTime.of(21, 45);
        ZonedDateTime now = ZonedDateTime.of(2026, 12, 19, 21, 44, 0, 0, ZONE);
        long due = SparkSchedule.nextDaily(now, time, 0);
        assertEquals(ZonedDateTime.of(2026, 12, 19, 21, 45, 0, 0, ZONE).toInstant().toEpochMilli(), due);
    }
}
