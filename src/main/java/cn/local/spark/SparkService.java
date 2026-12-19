package cn.local.spark;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class SparkService extends AccessibilityService {
    private static final String DOUYIN = "com.ss.android.ugc.aweme";
    static final String WAKE_ID = "cn.local.spark.WAKE_ID";
    private static SparkService connected;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final BroadcastReceiver unlock = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { resumeWaiting(); }
    };
    private enum Step { IDLE, FIND, FILL, SEND, CHECK }
    private Step step = Step.IDLE;
    private SharedPreferences prefs;
    private String target, message, date;
    private boolean preview, suspended, group;
    private long activeBatch;
    private int activeRow = -1;
    private static final String DAILY_BATCH = "dailyBatchV2";
    private static final String MANUAL_BATCH = "manualBatchV1";
    private static final String CLAIMED = "已记录发送尝试";
    // 手动批次的执行权只属于创建它的服务实例，存储中的副本只用于显示结果。
    private Batch manual;
    private int manualRow = -1;
    private static final String LEGACY_PENDING = "pendingDaily";
    private long deadline;
    private int pages, backs;
    private boolean scanFromTop;
    private final Runnable tick = this::advance;
    private long wakeId, runId;
    private String lastWakeWork;

    private static void status(SharedPreferences prefs, String text) {
        String time = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        prefs.edit().putString("status", time + "  " + text).apply();
    }

    static boolean isConnected() { return connected != null; }

    public static void request(Context context, boolean preview) {
        SharedPreferences prefs = context.getSharedPreferences("spark", MODE_PRIVATE);
        Roster.Entry chosen = Roster.selected(prefs);
        if (chosen == null) {
            status(prefs, "请先选中一位好友或一个群。");
        } else if (connected == null) {
            status(prefs, "请先在系统无障碍设置中开启「续火花」，再运行任务。");
        } else if (connected.manual != null) {
            status(prefs, "手动批次正在运行，请稍后再试。");
        } else {
            connected.begin(chosen, preview, 0, -1);
        }
    }

    public static String runManual(Context context, List<Roster.Entry> entries, boolean preview) {
        SharedPreferences prefs = context.getSharedPreferences("spark", MODE_PRIVATE);
        SparkService service = connected;
        String feedback;
        if (service == null) feedback = "请先开启「续火花」无障碍服务。";
        else if (service.manual != null || service.step != Step.IDLE || service.wakeId != 0)
            feedback = "已有任务正在运行，请在结束后重新确认。";
        else if (service.locked()) feedback = "请先解锁手机再运行手动任务。";
        else if (service.getPackageManager().getLaunchIntentForPackage(DOUYIN) == null)
            feedback = "没有找到抖音，请安装并登录后运行。";
        else if (entries == null || entries.isEmpty()) feedback = "请选择至少一个会话。";
        else feedback = service.startManual(entries, preview);
        status(prefs, feedback);
        return feedback;
    }

    private String startManual(List<Roster.Entry> entries, boolean dry) {
        discardInvalidDaily(prefs);
        Batch daily = Batch.read(prefs);
        if (daily != null && daily.unfinished()) return "每日批次尚未结束，请在结束后重新确认。";
        Batch batch = new Batch(SystemClock.elapsedRealtimeNanos(), LocalDate.now().toString(), 0);
        batch.preview = dry;
        List<Roster.Entry> saved = Roster.entries(prefs);
        for (Roster.Entry entry : entries) {
            if (entry == null || !listed(saved, entry)) return "名单已变更，请重新确认。";
            boolean duplicate = false;
            for (Row row : batch.rows) if (row.entry.sameTarget(entry)) { duplicate = true; break; }
            if (!duplicate) batch.rows.add(new Row(entry));
        }
        manual = batch;
        if (!batch.storeManual(prefs, null)) {
            manual = null;
            return "无法保存手动运行记录，请检查手机存储。";
        }
        handler.post(this::resumeWaiting);
        return (dry ? "已开始手动预演" : "已开始手动发送") + "，共 " + batch.rows.size() + " 个会话。";
    }

    public static String manualReport(SharedPreferences prefs) {
        Batch report = Batch.read(prefs, MANUAL_BATCH);
        if (report == null) return "";
        if (connected == null || connected.manual == null || connected.manual.id != report.id) {
            if (report.interruptOpen("上一次运行已中断")) report.storeManual(prefs, null);
        }
        return formatReport(report, report.preview ? "手动预演" : "手动发送");
    }

    static String previewTarget(SharedPreferences prefs) {
        Roster.Entry selected = Roster.selected(prefs);
        return selected == null ? "" : entryJson(selected).toString();
    }

    static void scheduledPreview(Context context, String snapshot) {
        SharedPreferences prefs = context.getSharedPreferences("spark", MODE_PRIVATE);
        if (snapshot == null || snapshot.isEmpty() || !snapshot.equals(previewTarget(prefs))) {
            status(prefs, "预演目标或内容已变更，已取消。");
            return;
        }
        request(context, true);
    }

    private static JSONArray entryJson(Roster.Entry entry) {
        return new JSONArray().put(entry.group).put(entry.name).put(entry.message);
    }

    private static boolean matches(Roster.Entry first, Roster.Entry second) {
        return first != null && first.sameTarget(second) && first.message.equals(second.message);
    }

    private static boolean listed(List<Roster.Entry> entries, Roster.Entry target) {
        for (Roster.Entry entry : entries) if (matches(entry, target)) return true;
        return false;
    }

    private static int scheduledMinute(SharedPreferences prefs) {
        return prefs.getInt("hour", 8) * 60 + prefs.getInt("minute", 0);
    }

    static void discardInvalidDaily(SharedPreferences prefs) {
        migratePending(prefs);
        Batch batch = Batch.read(prefs);
        if (batch == null) return;
        boolean enabled = prefs.getBoolean("enabled", false);
        boolean current = batch.day.equals(LocalDate.now().toString()) && batch.minute == scheduledMinute(prefs);
        List<Roster.Entry> roster = Roster.entries(prefs);
        boolean changed = false;
        for (Row row : batch.rows) {
            if (row.open() && (!enabled || !current || !listed(roster, row.entry))) {
                if (row.state.equals("处理中") && attempted(prefs, batch.day, row.entry.group, row.entry.name)) {
                    row.set("待核对", "已记录发送尝试，请在抖音核对");
                } else {
                    row.set("已取消", !enabled ? "每日任务已关闭" : "日期、时间或该目标设置已变更");
                }
                changed = true;
            }
        }
        if (changed) batch.store(prefs, false);
    }

    // 旧版若有当日未投递的单聊，只恢复当时指定过的那一位。
    private static void migratePending(SharedPreferences prefs) {
        if (!prefs.contains(LEGACY_PENDING)) return;
        try {
            JSONArray old = new JSONArray(prefs.getString(LEGACY_PENDING, ""));
            Roster.Entry target = new Roster.Entry(false, old.getString(3), old.getString(4));
            if (!prefs.contains(DAILY_BATCH) && prefs.getBoolean("enabled", false)
                    && old.getString(0).equals(LocalDate.now().toString())
                    && old.getInt(1) * 60 + old.getInt(2) == scheduledMinute(prefs)
                    && listed(Roster.entries(prefs), target)) {
                Batch batch = new Batch(0, old.getString(0), scheduledMinute(prefs));
                batch.rows.add(new Row(target));
                batch.store(prefs, false);
            }
        } catch (JSONException ignored) {
            // 无法核验旧任务的目标时，由下一次每日触发重新建立队列。
        }
        prefs.edit().remove(LEGACY_PENDING).apply();
    }

    static void queueDaily(SharedPreferences prefs) {
        long due = prefs.getLong(SparkSchedule.NEXT_DAILY, 0);
        Batch previous = Batch.read(prefs);
        if (previous != null && previous.id == due) {
            prefs.edit().remove(SparkSchedule.NEXT_DAILY).apply();
            return;
        }
        Batch batch = new Batch(due, LocalDate.now().toString(), scheduledMinute(prefs));
        for (Roster.Entry entry : Roster.entries(prefs)) batch.rows.add(new Row(entry));
        // 在续约之前保存全部目标。切换选中项不会影响批次，重启后继续未完成的项。
        if (batch.store(prefs, true)) {
            status(prefs, "每日任务已到点，共 " + batch.rows.size() + " 个会话。");
        } else status(prefs, "无法保存当天的待运行任务，请检查手机存储。");
    }

    public static String dailyReport(SharedPreferences prefs) {
        Batch batch = Batch.read(prefs);
        if (batch == null) return "暂无每日任务记录";
        return formatReport(batch, "");
    }

    private static String formatReport(Batch batch, String type) {
        int completed = 0;
        StringBuilder lines = new StringBuilder();
        for (Row row : batch.rows) {
            if (!row.open()) completed++;
            lines.append("\n").append(row.entry.group ? "群聊「" : "好友「").append(row.entry.name)
                    .append("」 ").append(row.state);
            if (!row.detail.isEmpty()) lines.append("　").append(row.detail);
        }
        return batch.day + (type.isEmpty() ? "" : "  " + type) + "  已处理 " + completed + "/" + batch.rows.size() + lines;
    }

    private static final class Row {
        final Roster.Entry entry;
        String state = "待处理", detail = "";
        Row(Roster.Entry entry) { this.entry = entry; }
        boolean open() { return state.equals("待处理") || state.equals("处理中") || state.equals(CLAIMED); }
        void set(String state, String detail) { this.state = state; this.detail = detail; }
    }

    private static final class Batch {
        final long id;
        final String day;
        final int minute;
        final List<Row> rows = new ArrayList<>();
        boolean preview;
        Batch(long id, String day, int minute) { this.id = id; this.day = day; this.minute = minute; }

        boolean unfinished() {
            for (Row row : rows) if (row.open()) return true;
            return false;
        }

        boolean interruptOpen(String reason) {
            boolean changed = false;
            for (Row row : rows) {
                if (!row.open()) continue;
                if (CLAIMED.equals(row.state)) row.set("待核对", "已记录发送尝试，请到抖音核对。");
                else row.set("已中断", reason);
                changed = true;
            }
            return changed;
        }

        static Batch read(SharedPreferences prefs) { return read(prefs, DAILY_BATCH); }

        static Batch read(SharedPreferences prefs, String key) {
            String data = prefs.getString(key, "");
            if (data.isEmpty()) return null;
            try {
                JSONObject object = new JSONObject(data);
                Batch batch = new Batch(object.getLong("id"), object.getString("day"), object.getInt("minute"));
                batch.preview = object.optBoolean("preview", false);
                JSONArray rows = object.getJSONArray("rows");
                for (int i = 0; i < rows.length(); i++) {
                    JSONArray fields = rows.getJSONArray(i);
                    Row row = new Row(new Roster.Entry(fields.getBoolean(0), fields.getString(1), fields.getString(2)));
                    row.set(fields.getString(3), fields.getString(4));
                    batch.rows.add(row);
                }
                return batch;
            } catch (JSONException e) { return null; }
        }

        boolean store(SharedPreferences prefs, boolean consumeAlarm) {
            SharedPreferences.Editor edit = prefs.edit();
            if (consumeAlarm) edit.remove(SparkSchedule.NEXT_DAILY);
            return save(prefs, edit, DAILY_BATCH, "dailyReportVersion");
        }

        boolean storeManual(SharedPreferences prefs, String attemptKey) {
            SharedPreferences.Editor edit = prefs.edit();
            if (attemptKey != null) edit.putBoolean(attemptKey, true);
            return save(prefs, edit, MANUAL_BATCH, "manualReportVersion");
        }

        private boolean save(SharedPreferences prefs, SharedPreferences.Editor edit, String key, String version) {
            try {
                JSONArray saved = new JSONArray();
                for (Row row : rows) saved.put(entryJson(row.entry).put(row.state).put(row.detail));
                JSONObject object = new JSONObject().put("id", id).put("day", day)
                        .put("minute", minute).put("preview", preview).put("rows", saved);
                return edit.putString(key, object.toString())
                        .putLong(version, prefs.getLong(version, 0) + 1).commit();
            } catch (JSONException e) { return false; }
        }
    }

    static void drain() {
        if (connected != null) connected.resumeWaiting();
    }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = getSharedPreferences("spark", MODE_PRIVATE);
        if (connected != this) registerUnlockReceiver();
        connected = this;
        SparkSchedule.sync(this);
        resumeWaiting();
    }

    private void registerUnlockReceiver() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_PRESENT);
        // Android 13+ 动态注册接收器必须声明导出标志；解锁广播只接收系统事件。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlock, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlock, filter);
        }
    }

    private boolean locked() {
        return getSystemService(KeyguardManager.class).isKeyguardLocked()
                || !getSystemService(PowerManager.class).isInteractive();
    }

    private boolean secureLockConfigured() {
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        return keyguard.isDeviceSecure() || keyguard.isKeyguardSecure();
    }

    // 每个到期批次或预演只主动亮屏一次。回调只负责重新检查队列，不能单独启动发送。
    private String pendingWakeWork() {
        if (manual != null) return null;
        String today = LocalDate.now().toString();
        if (step != Step.IDLE) {
            if (!suspended || !today.equals(date) || !currentSettings()) return null;
            if (activeRow >= 0) return "daily/" + activeBatch;
            return preview ? "preview/" + runId : null;
        }
        Batch batch = Batch.read(prefs);
        if (batch != null && prefs.getBoolean("enabled", false) && batch.day.equals(today)
                && batch.minute == scheduledMinute(prefs)) {
            List<Roster.Entry> entries = Roster.entries(prefs);
            for (Row row : batch.rows) {
                if (row.open() && listed(entries, row.entry)
                        && !attempted(prefs, today, row.entry.group, row.entry.name)) return "daily/" + batch.id;
            }
        }
        String saved = prefs.getString("waitingEntry", "");
        if (today.equals(prefs.getString("waitingDay", "")) && !saved.isEmpty() && saved.equals(previewTarget(prefs))) {
            return "preview/" + prefs.getLong("waitingWakeId", 0);
        }
        return null;
    }

    private void wakeForPendingWork() {
        if (wakeId != 0 || !locked() || secureLockConfigured()) return;
        String work = pendingWakeWork();
        if (work == null || work.equals(lastWakeWork)) return;
        lastWakeWork = work;
        long id = SystemClock.elapsedRealtimeNanos();
        wakeId = id;
        try {
            Intent wake = new Intent(this, WakeActivity.class).putExtra(WAKE_ID, id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            android.util.Log.i("SparkRun", "定时任务请求唤醒屏幕");
            startActivity(wake);
            // 某些系统会静默拦截后台启动，不能因此卡住下一次真正解锁。
            handler.postDelayed(() -> wakeFinished(id, false), 10000);
        } catch (RuntimeException e) {
            wakeFinished(id, false);
        }
    }

    static boolean wakePending(long id) {
        SparkService service = connected;
        return service != null && id != 0 && service.wakeId == id && !service.secureLockConfigured()
                && service.lastWakeWork.equals(service.pendingWakeWork());
    }

    static void wakeFinished(long id, boolean success) {
        SparkService service = connected;
        if (service == null || id == 0 || service.wakeId != id) return;
        service.wakeId = 0;
        android.util.Log.i("SparkRun", success ? "屏幕已亮，锁屏已收起" : "系统未完成屏幕唤醒");
        if (!success && service.locked() && service.pendingWakeWork() != null) {
            status(service.prefs, "系统未能自动点亮并打开手机，等待本人解锁。");
        }
        service.handler.post(service::resumeWaiting);
    }

    private void resumeWaiting() {
        discardInvalidDaily(prefs);
        if (wakeId != 0) return;
        if (manual != null) {
            if (locked() || !manual.day.equals(LocalDate.now().toString())) {
                interruptManual("手机已锁定或日期已变更");
            } else if (step == Step.IDLE) {
                nextManualRow();
            }
            return;
        }
        if (locked()) {
            wakeForPendingWork();
            return;
        }
        if (suspended) {
            suspended = false;
            deadline = SystemClock.elapsedRealtime() + 45000;
            later(0);
            return;
        }
        if (step != Step.IDLE) return;
        Batch batch = Batch.read(prefs);
        if (batch != null) {
            for (int i = 0; i < batch.rows.size(); i++) {
                Row row = batch.rows.get(i);
                if (row.open()) {
                    row.set("处理中", "");
                    if (!batch.store(prefs, false)) { status(prefs, "无法记录任务进度，请检查存储。"); return; }
                    begin(row.entry, false, batch.id, i);
                    return;
                }
            }
        }
        if (!prefs.contains("waitingDay")) return;
        boolean due = LocalDate.now().toString().equals(prefs.getString("waitingDay", ""));
        boolean same = previewTarget(prefs).equals(prefs.getString("waitingEntry", ""));
        long previewId = prefs.getLong("waitingWakeId", 0);
        prefs.edit().remove("waitingDay").remove("waitingEntry").remove("waitingWakeId").remove("waitingTarget")
                .remove("waitingMessage").remove("waitingPreview").apply();
        if (due && same && Roster.selected(prefs) != null) begin(Roster.selected(prefs), true, 0, -1, previewId);
        else status(prefs, "上次预演的日期或目标已变更。");
    }

    private void nextManualRow() {
        List<Roster.Entry> saved = Roster.entries(prefs);
        for (int i = 0; i < manual.rows.size(); i++) {
            Row row = manual.rows.get(i);
            if (!row.open()) continue;
            if (!"待处理".equals(row.state)) {
                row.set(CLAIMED.equals(row.state) ? "待核对" : "已中断", "该项已经启动，请核对结果。");
                continue;
            }
            if (!listed(saved, row.entry)) {
                row.set("已取消", "名单中已删除该会话或修改了发送内容。");
                continue;
            }
            manualRow = i;
            row.set("处理中", "");
            if (!manual.storeManual(prefs, null)) { interruptManual("无法写入运行记录"); return; }
            begin(row.entry, manual.preview, 0, -1);
            return;
        }
        if (!manual.storeManual(prefs, null)) { interruptManual("无法保存最终记录"); return; }
        String outcome = manual.preview ? "预演通过" : "已点击发送";
        int matched = 0;
        for (Row row : manual.rows) if (outcome.equals(row.state)) matched++;
        String summary = (manual.preview ? "本次预演结束" : "本次发送结束") + "，" + matched + "/" + manual.rows.size() + " 项" + outcome + "。";
        if (matched < manual.rows.size()) summary += "可查看逐项结果。";
        status(prefs, summary);
        manual = null;
        manualRow = -1;
        handler.post(this::resumeWaiting);
    }

    private void interruptManual(String reason) {
        if (manual == null) return;
        manual.interruptOpen(reason);
        manual.storeManual(prefs, null);
        manual = null;
        manualRow = -1;
        step = Step.IDLE;
        suspended = false;
        handler.removeCallbacks(tick);
        status(prefs, "手动任务已停止，" + reason + "。");
        handler.post(this::resumeWaiting);
    }

    private void begin(Roster.Entry entry, boolean dry, long batchId, int rowIndex) {
        begin(entry, dry, batchId, rowIndex, SystemClock.elapsedRealtimeNanos());
    }

    private void begin(Roster.Entry entry, boolean dry, long batchId, int rowIndex, long requestId) {
        if (step != Step.IDLE || wakeId != 0) {
            status(prefs, "已有任务正在运行。");
            return;
        }
        activeBatch = batchId;
        activeRow = rowIndex;
        runId = requestId;
        target = entry.name;
        message = entry.message;
        group = entry.group;
        date = LocalDate.now().toString();
        preview = dry;
        if (target.isEmpty() || message.trim().isEmpty()) { finish("请先保存会话名称和发送内容。"); return; }
        if (!dry && manualRow < 0 && attempted(prefs, date, group, target)) {
            finish("当天已尝试", "今天已对该会话执行过发送，请在抖音核对。"); return;
        }
        if (locked()) {
            if (manualRow >= 0) { interruptManual("手机已锁定"); return; }
            if (rowIndex >= 0) {
                // 队列会在解锁后领取，仍在存储中的每日任务不能被清除。
                activeRow = -1;
                status(prefs, "手机已锁定，等待今天解锁后继续。");
                wakeForPendingWork();
            } else if (dry) {
                prefs.edit().putString("waitingDay", date).putString("waitingEntry", entryJson(entry).toString())
                        .putLong("waitingWakeId", runId).apply();
                finish("手机已锁定，等待今天解锁后继续。");
            } else finish("请解锁手机后再运行一次。");
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(DOUYIN);
        if (launch == null) {
            finish("没有找到抖音，请安装并登录后运行。"); return;
        }
        step = Step.FIND;
        pages = 0; backs = 0; scanFromTop = false;
        deadline = SystemClock.elapsedRealtime() + 45000;
        status(prefs, (dry ? "正在预演，查找「" : "正在查找「") + target + "」。");
        try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            later(900);
        } catch (RuntimeException e) { finish("系统没有打开抖音，请检查应用和系统权限。"); }
    }

    private static String attemptDayKey(String date, boolean group, String target) {
        return "attemptedV2/" + date + "/" + (group ? "group/" : "friend/") + target;
    }

    private static boolean attempted(SharedPreferences prefs, String date, boolean group, String target) {
        if (prefs.getBoolean(attemptDayKey(date, group, target), false)) return true;
        // 老版本写入的键只对应好友。同名群使用独立的发送记录。
        return !group && (date.equals(prefs.getString("attempt/" + target, ""))
                || prefs.getBoolean("attemptedOn/" + date + "/" + target, false));
    }

    private boolean currentSettings() {
        Roster.Entry current = new Roster.Entry(group, target, message);
        if (manualRow >= 0) return manual != null && manualRow < manual.rows.size()
                && matches(manual.rows.get(manualRow).entry, current) && listed(Roster.entries(prefs), current);
        if (activeRow < 0) return matches(Roster.selected(prefs), current);
        Batch batch = Batch.read(prefs);
        return prefs.getBoolean("enabled", false) && batch != null && batch.id == activeBatch
                && batch.minute == scheduledMinute(prefs) && activeRow < batch.rows.size()
                && batch.rows.get(activeRow).open() && matches(batch.rows.get(activeRow).entry, current)
                && listed(Roster.entries(prefs), current);
    }

    private void later(long ms) { handler.removeCallbacks(tick); handler.postDelayed(tick, ms); }
    private void finish(String text) {
        finish(step == Step.CHECK ? "已点击发送" : "未发送", text);
    }
    private void finish(String result, String text) {
        if (manual != null && manualRow >= 0) {
            Row row = manual.rows.get(manualRow);
            if (CLAIMED.equals(row.state) && step != Step.CHECK) result = "待核对";
            row.set(result, text);
            manualRow = -1;
            if (!manual.storeManual(prefs, null)) { interruptManual("无法保存运行结果"); return; }
        } else if (activeRow >= 0) {
            Batch batch = Batch.read(prefs);
            if (batch != null && batch.id == activeBatch && activeRow < batch.rows.size()) {
                Row row = batch.rows.get(activeRow);
                if (row.open() || (step == Step.CHECK && row.state.equals("待核对"))) {
                    row.set(result, text);
                    batch.store(prefs, false);
                }
            }
        }
        android.util.Log.i("SparkRun", "结束 " + step + "，预演=" + preview);
        activeRow = -1;
        suspended = false;
        step = Step.IDLE;
        handler.removeCallbacks(tick);
        status(prefs, text);
        handler.post(this::resumeWaiting);
    }

    private void advance() {
        if (step == Step.IDLE) return;
        if (manual != null && (!manual.day.equals(LocalDate.now().toString()) || locked())) {
            interruptManual("手机已锁定或日期已变更"); return;
        }
        if (!date.equals(LocalDate.now().toString()) || !currentSettings()) {
            finish(step == Step.CHECK ? "已点击发送" : "已取消", "日期或任务设置已变更，本次运行已停止。"); return;
        }
        if (locked()) {
            if (step == Step.CHECK) { finish("已点击发送，请在聊天中核对送达及火花。"); return; }
            suspended = true;
            status(prefs, "手机已锁定，等待今天解锁后继续。");
            wakeForPendingWork();
            return;
        }
        if (SystemClock.elapsedRealtime() > deadline) {
            finish(step == Step.CHECK ? "已点击发送，请在聊天中核对送达及火花。"
                    : "未能在抖音界面确认好友或发送框，任务已停止。"); return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !DOUYIN.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) {
            later(550); return;
        }
        try {
            if (step == Step.FIND) find(root);
            else if (!DouyinUi.chat(root, target, group)) finish("聊天对象发生变化，任务已停止。");
            else if (step == Step.FILL) fill(root);
            else if (step == Step.SEND) send(root);
            else check(root);
        } catch (RuntimeException e) {
            android.util.Log.w("SparkRun", "界面读取失败：" + e.getClass().getSimpleName());
            finish("抖音界面已变化，请核对该会话。");
        } finally { root.recycle(); }
    }

    private void find(AccessibilityNodeInfo root) {
        if (DouyinUi.chat(root, target, group)) {
            if (preview) { finish("预演通过", "预演通过，已核对「" + target + "」和聊天输入框。"); return; }
            step = Step.FILL; later(180); return;
        }
        if (DouyinUi.inbox(root)) {
            int found = DouyinUi.openContact(root, target, group);
            if (found < 0) { finish("发现同名或无法核对的会话，请确认备注或群名唯一。"); return; }
            android.util.Log.d("SparkRun", "消息列表，匹配结果=" + found + "，翻页=" + pages);
            if (found == 0) {
                if (++pages > 60) { finish("查找超时，请将会话置顶后再试。"); return; }
                if (!scanFromTop && DouyinUi.scrollUp(root)) { later(650); return; }
                scanFromTop = true;
                if (!DouyinUi.scrollInbox(root)) {
                    finish("消息列表未找到「" + target + "」，请确认名称和会话类型。"); return;
                }
            }
            later(800); return;
        }
        if (DouyinUi.home(root) && DouyinUi.openInbox(root)) { later(850); return; }
        // 不在可识别的页内盲点。只有已确认的聊天输入框才允许退回消息页。
        if (DouyinUi.editor(root) != null && backs++ < 2) performGlobalAction(GLOBAL_ACTION_BACK);
        later(720);
    }

    private static String value(AccessibilityNodeInfo editor) {
        CharSequence text = editor.getText();
        if (editor.isShowingHintText() || text == null || text.equals(editor.getHintText())) return "";
        return text.toString();
    }

    private void fill(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo editor = DouyinUi.editor(root);
        if (editor == null) { finish("未找到聊天输入框。"); return; }
        if (!value(editor).isEmpty()) { finish("聊天中有草稿，已保留原文。"); return; }
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, message);
        editor.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        if (!editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            finish("抖音未接受输入，请检查当前输入框。"); return;
        }
        step = Step.SEND; later(500);
    }

    private void send(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo editor = DouyinUi.editor(root);
        if (editor == null || !message.equals(value(editor))) { finish("输入内容已变化，已停止发送。"); return; }
        AccessibilityNodeInfo button = DouyinUi.sendButton(root);
        if (button == null) { later(350); return; }
        // 点击后若应用被关闭，仍要避免当天再次给同一人发消息。
        String dayKey = attemptDayKey(date, group, target);
        if (manualRow >= 0) {
            Row row = manual.rows.get(manualRow);
            if (!"处理中".equals(row.state)) { finish("待核对", "本次已尝试发送。"); return; }
            row.set(CLAIMED, "请在抖音核对结果");
            // 手动重复发送须有新的确认批次。该批次的占位和每日去重同一次落盘。
            if (!manual.storeManual(prefs, dayKey)) { interruptManual("无法保存发送记录"); return; }
        } else {
            if (attempted(prefs, date, group, target)) { finish("当天已尝试", "请在抖音核对先前的发送。"); return; }
            if (!prefs.edit().putBoolean(dayKey, true).commit()) { finish("无法保存防重复记录，已停止。"); return; }
        }
        if (!DouyinUi.click(button)) { finish("待核对", "抖音没有确认发送操作，请在聊天中核对。"); return; }
        step = Step.CHECK;
        deadline = SystemClock.elapsedRealtime() + 7500;
        later(500);
    }
    private void check(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo editor = DouyinUi.editor(root);
        if (editor != null && value(editor).isEmpty()) {
            finish("已在「" + target + "」的聊天中点击发送，请在抖音核对送达及火花。");
        } else later(500);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent ignored) {}
    @Override public void onInterrupt() {
        if (manual != null) { interruptManual("无障碍服务已中断"); return; }
        if (step == Step.IDLE) return;
        if (activeRow >= 0 && step != Step.CHECK) {
            handler.removeCallbacks(tick);
            activeRow = -1;
            suspended = false;
            step = Step.IDLE;
            status(prefs, "无障碍服务已中断，保留今日任务，等待重新连接或解锁。");
        } else finish("无障碍服务已中断，请检查本次运行。");
    }
    @Override public void onTaskRemoved(Intent rootIntent) {
        if (manual != null && rootIntent != null && rootIntent.getComponent() != null
                && MainActivity.class.getName().equals(rootIntent.getComponent().getClassName())) {
            interruptManual("已关闭手动运行界面");
        }
        super.onTaskRemoved(rootIntent);
    }
    @Override public void onDestroy() {
        if (manual != null) interruptManual("无障碍服务已关闭");
        handler.removeCallbacksAndMessages(null);
        if (connected == this) { connected = null; unregisterReceiver(unlock); }
        super.onDestroy();
    }
}
