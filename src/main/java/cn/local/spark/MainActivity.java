package cn.local.spark;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowInsets;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private SharedPreferences prefs;
    private ScrollView scroll;
    private LinearLayout page;
    private LinearLayout list;
    private TextView status, listCount, scheduleTime, scopeDescription, recentTitle;
    private Button scopeAll, scopeOne, run, rehearse;
    private Switch daily;
    private SparkDial dial;
    private LinearLayout recent;
    private AlertDialog reportDialog;
    private boolean showingDailyReport;
    private boolean allTargets = true;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final int NAVY = 0xff192c50;
    private List<Roster.Entry> entries;
    private Roster.Entry selected;

    private AlertDialog editorDialog;
    private Roster.Entry editing;
    private EditText nameInput;
    private EditText bodyInput;
    private RadioButton groupInput;

    private final SharedPreferences.OnSharedPreferenceChangeListener changes = (p, key) -> {
        if ("status".equals(key) || "enabled".equals(key) || "dailyReportVersion".equals(key)
                || "manualReportVersion".equals(key)) {
            runOnUiThread(this::refreshStatus);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setTitle("续火花");
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        prefs = getSharedPreferences("spark", MODE_PRIVATE);
        entries = new ArrayList<>(Roster.entries(prefs));
        selected = find(prefs.getBoolean("group", false), prefs.getString("target", ""));
        if (selected == null && !entries.isEmpty()) {
            selected = entries.get(0);
            Roster.save(prefs, entries, selected);
        }

        allTargets = state == null || state.getBoolean("allTargets", true);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackgroundColor(color(R.color.spark_bg));
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        page = column();
        pad(page, 18, 10, 18, 26);
        scroll.addView(page);
        setContentView(scroll);
        buildHeader();
        buildSchedule();
        buildRoster();
        buildManual();
        buildHistory();
        refreshList();
        refreshStatus();
        if (state != null && state.getBoolean("editorOpen")) {
            Roster.Entry original = find(state.getBoolean("oldGroup"), state.getString("oldName", ""));
            openEditor(original, state);
        }
    }

    private Roster.Entry find(boolean group, String name) {
        for (Roster.Entry entry : entries) {
            if (entry.group == group && entry.name.equals(name)) return entry;
        }
        return null;
    }

    private String display(Roster.Entry entry) {
        return (entry.group ? "群聊" : "好友") + " · " + entry.name;
    }

    private void buildHeader() {
        LinearLayout row = row();
        row.setMinimumHeight(dp(52));
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.spark_mark);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(mark, size(34, 34));
        TextView title = text("续火花", 27, R.color.spark_ink, true);
        pad(title, 10, 0, 0, 0);
        row.addView(title, flex());
        Button logs = action("记录", R.color.spark_muted, v -> scrollToRecent());
        row.addView(logs);
        row.addView(moreButton("更多选项", R.color.spark_ink, this::showTools), size(48, 48));
        page.addView(row);
    }

    private void buildSchedule() {
        LinearLayout card = row();
        card.setBackground(shape(NAVY, 22));
        card.setMinimumHeight(dp(136));
        pad(card, 18, 9, 14, 9);
        LinearLayout info = column();
        TextView label = text("每日发送", 14, R.color.spark_on_primary, true);
        label.setTextColor(0xffdce5f5);
        info.addView(label);

        LinearLayout change = row();
        change.setMinimumHeight(dp(48));
        change.setFocusable(true);
        change.setBackground(ripple(Color.TRANSPARENT, 9));
        change.setOnClickListener(v -> chooseTime());
        scheduleTime = text("", 38, R.color.spark_on_primary, true);
        scheduleTime.setTextColor(Color.WHITE);
        scheduleTime.setFontFeatureSettings("tnum");
        scheduleTime.setLetterSpacing(-.045f);
        change.addView(scheduleTime);
        TextView changeLabel = text("更改时间", 14, R.color.spark_on_primary, false);
        changeLabel.setTextColor(0xffcfdaec);
        pad(changeLabel, 8, 5, 6, 0);
        change.addView(changeLabel);
        info.addView(change);

        daily = new Switch(this);
        daily.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        daily.setTextSize(14);
        daily.setTextColor(0xffe1e8f5);
        daily.setMinHeight(dp(42));
        daily.setSwitchPadding(dp(10));
        daily.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xffffb768, 0xffd5deea}));
        daily.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0xff986330, 0xff5a6b85}));
        daily.setOnClickListener(v -> changeDaily(daily.isChecked()));
        info.addView(daily, new LinearLayout.LayoutParams(WRAP, WRAP));
        card.addView(info, flex());
        dial = new SparkDial(this);
        dial.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(dial, size(88, 88));
        page.addView(card, spaced(8));
    }

    private void buildRoster() {
        LinearLayout head = heading("发送名单");
        listCount = text("", 14, R.color.spark_muted, false);
        pad(listCount, 6, 0, 0, 0);
        head.addView(listCount);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        Button add = action("＋ 添加", R.color.spark_primary, v -> openEditor(null, null));
        add.setContentDescription("添加");
        head.addView(add);
        list = panel();
        page.addView(list);
    }

    private void buildManual() {
        heading("手动运行");
        LinearLayout panel = panel();
        pad(panel, 14, 14, 14, 13);
        LinearLayout scope = row();
        scope.setBackground(shape(color(R.color.spark_inset), 11));
        pad(scope, 3, 3, 3, 3);
        scopeAll = action("整份名单", R.color.spark_ink, v -> selectScope(true));
        scopeOne = action("选中会话", R.color.spark_ink, v -> selectScope(false));
        scopeAll.setMinimumHeight(dp(40));
        scopeOne.setMinimumHeight(dp(40));
        scope.addView(scopeAll, flex());
        scope.addView(scopeOne, flex());
        panel.addView(scope);
        scopeDescription = text("", 14, R.color.spark_muted, false);
        pad(scopeDescription, 1, 10, 1, 8);
        panel.addView(scopeDescription);
        LinearLayout actions = row();
        run = action("", R.color.spark_on_primary, v -> manual(allTargets, false));
        run.setTextSize(16);
        run.setBackground(ripple(color(R.color.spark_primary), 12));
        rehearse = action("预演", R.color.spark_primary, v -> manual(allTargets, true));
        rehearse.setBackground(ripple(color(R.color.spark_inset), 12));
        actions.addView(run, new LinearLayout.LayoutParams(0, WRAP, 1.7f));
        LinearLayout.LayoutParams previewParams = flex();
        previewParams.setMarginStart(dp(9));
        actions.addView(rehearse, previewParams);
        panel.addView(actions);
        page.addView(panel);
    }

    private void buildHistory() {
        recent = column();
        page.addView(recent);
        recentTitle = text("最近运行", 19, R.color.spark_ink, true);
        recent.addView(recentTitle, spaced(18));
        LinearLayout card = panel();
        pad(card, 14, 11, 14, 4);
        status = text("", 14, R.color.spark_ink, false);
        status.setTextIsSelectable(true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        card.addView(status);
        LinearLayout links = row();
        links.addView(action("手动逐项结果", R.color.spark_primary, v -> showReport(false)), flex());
        links.addView(action("每日发送记录", R.color.spark_primary, v -> showReport(true)), flex());
        card.addView(links);
        recent.addView(card, spaced(8));
    }

    private void scrollToRecent() {
        scroll.post(() -> scroll.smoothScrollTo(0, recent.getTop()));
    }

    private void showTools(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("打开无障碍设置").setOnMenuItemClickListener(item -> {
            openAccessibilitySettings();
            return true;
        });
        menu.getMenu().add("20 秒后预演选中项").setEnabled(selected != null).setOnMenuItemClickListener(item -> {
            SparkSchedule.test(this, 20);
            toast("已安排单项预演，可以返回桌面或锁屏测试");
            return true;
        });
        if (!canScheduleExactAlarms()) {
            menu.getMenu().add("允许精确闹钟").setOnMenuItemClickListener(item -> {
                requestExactAlarmPermission();
                return true;
            });
        }
        menu.show();
    }

    private void refreshList() {
        list.removeAllViews();
        listCount.setText(String.valueOf(entries.size()));
        if (entries.isEmpty()) {
            TextView empty = text("点“添加”加入好友或群聊。", 14, R.color.spark_muted, false);
            pad(empty, 16, 16, 16, 16);
            list.addView(empty);
        }
        for (Roster.Entry entry : entries) {
            if (list.getChildCount() > 0) {
                View divider = new View(this);
                divider.setBackgroundColor(color(R.color.spark_line));
                LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(MATCH, 1);
                rule.setMarginStart(dp(64));
                list.addView(divider, rule);
            }
            addEntryRow(entry);
        }
        daily.setEnabled(!entries.isEmpty() || prefs.getBoolean("enabled", false));
        selectScope(allTargets);
    }

    private void addEntryRow(Roster.Entry entry) {
        boolean chosen = entry == selected;
        LinearLayout line = row();
        pad(line, 3, 0, 4, 0);
        LinearLayout select = row();
        pad(select, 10, 7, 3, 7);
        select.setMinimumHeight(dp(56));
        select.setBackground(ripple(Color.TRANSPARENT, 10));
        select.setContentDescription(display(entry) + (chosen ? "，已选中" : "") + "，" + entry.message);
        select.setSelected(chosen);
        select.setFocusable(true);
        select.setOnClickListener(v -> {
            selected = entry;
            allTargets = false;
            Roster.save(prefs, entries, selected);
            refreshList();
        });

        Avatar avatar = new Avatar(entry.group, chosen);
        select.addView(avatar, size(36, 36));
        LinearLayout lines = column();
        pad(lines, 11, 0, 4, 0);
        TextView name = text(entry.name, 16, R.color.spark_ink, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        lines.addView(name);
        TextView message = text(entry.message, 14, R.color.spark_muted, false);
        message.setSingleLine(true);
        message.setEllipsize(TextUtils.TruncateAt.END);
        lines.addView(message);
        select.addView(lines, flex());
        if (chosen) {
            TextView tick = text("✓", 16, R.color.spark_primary, true);
            tick.setGravity(Gravity.CENTER);
            tick.setBackground(shape(color(R.color.spark_selected), 12));
            select.addView(tick, size(24, 24));
        }
        line.addView(select, flex());
        line.addView(moreButton("管理" + display(entry), R.color.spark_muted,
                v -> showEntryMenu(v, entry)), size(48, 48));
        list.addView(line);
    }

    private void showEntryMenu(View anchor, Roster.Entry entry) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add("编辑").setOnMenuItemClickListener(item -> {
            openEditor(entry, null);
            return true;
        });
        menu.getMenu().add("移除").setOnMenuItemClickListener(item -> {
            removeEntry(entry);
            return true;
        });
        menu.show();
    }

    private void selectScope(boolean all) {
        allTargets = all;
        segment(scopeAll, all);
        segment(scopeOne, !all);
        boolean available = all ? !entries.isEmpty() : selected != null;
        run.setText(all ? "立即运行全部" : "立即运行一次");
        run.setEnabled(available);
        run.setAlpha(available ? 1f : .45f);
        rehearse.setEnabled(available);
        rehearse.setAlpha(available ? 1f : .45f);
        rehearse.setContentDescription(all ? "预演全部" : "预演选中项");
        scopeDescription.setText(all ? "按名单顺序运行，共 " + entries.size() + " 个会话"
                : selected == null ? "请先添加一个会话" : display(selected));
    }

    private void segment(Button button, boolean active) {
        button.setSelected(active);
        button.setTextColor(color(active ? R.color.spark_ink : R.color.spark_muted));
        button.setBackground(ripple(active ? color(R.color.spark_panel) : Color.TRANSPARENT, 8));
    }

    private void openEditor(Roster.Entry original, Bundle draft) {
        editing = original;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(10), dp(24), 0);
        RadioGroup types = new RadioGroup(this);
        types.setOrientation(LinearLayout.HORIZONTAL);
        RadioButton friendInput = new RadioButton(this);
        friendInput.setId(View.generateViewId());
        friendInput.setText("好友");
        friendInput.setTextSize(16);
        groupInput = new RadioButton(this);
        groupInput.setId(View.generateViewId());
        groupInput.setText("群聊");
        groupInput.setTextSize(16);
        types.addView(friendInput);
        types.addView(groupInput);
        form.addView(types);
        boolean group = draft == null ? original != null && original.group : draft.getBoolean("group");
        types.check(group ? groupInput.getId() : friendInput.getId());

        TextView nameLabel = label(form, "");
        nameInput = new EditText(this);
        nameInput.setSingleLine(true);
        nameInput.setTextSize(16);
        nameInput.setId(View.generateViewId());
        nameLabel.setLabelFor(nameInput.getId());
        nameInput.setText(draft != null ? draft.getString("name") : original == null ? "" : original.name);
        form.addView(nameInput);
        setNameHint(nameLabel);
        types.setOnCheckedChangeListener((g, id) -> setNameHint(nameLabel));
        TextView bodyLabel = label(form, "发送内容");
        bodyInput = new EditText(this);
        bodyInput.setId(View.generateViewId());
        bodyInput.setTextSize(16);
        bodyLabel.setLabelFor(bodyInput.getId());
        bodyInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        bodyInput.setHint("填写发给这个对象的话");
        bodyInput.setMaxLines(5);
        bodyInput.setText(draft != null ? draft.getString("body") : original == null ? "" : original.message);
        form.addView(bodyInput);
        boolean enabled = prefs.getBoolean("enabled", false);
        if (enabled) label(form, "保存后，每日任务将使用这项设置。");
        ScrollView wrap = new ScrollView(this);
        wrap.addView(form);
        editorDialog = new AlertDialog.Builder(this)
                .setTitle(original == null ? "添加名单项" : "编辑名单项")
                .setView(wrap).setNegativeButton("取消", null)
                .setPositiveButton(enabled ? "保存到每日名单" : "保存", null).create();
        editorDialog.setOnDismissListener(dialog -> editorDialog = null);
        editorDialog.show();
        editorDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> storeEditor());
    }

    private void setNameHint(TextView label) {
        label.setText(groupInput.isChecked() ? "群聊名称" : "好友备注");
        nameInput.setHint(groupInput.isChecked() ? "填写抖音中唯一的群名" : "填写抖音中唯一的好友备注");
    }

    private void storeEditor() {
        boolean group = groupInput.isChecked();
        String name = nameInput.getText().toString().trim();
        String message = bodyInput.getText().toString();
        if (name.isEmpty()) {
            nameInput.setError(group ? "请填写群名" : "请填写好友备注");
            return;
        }
        if (message.trim().isEmpty()) {
            bodyInput.setError("请填写要发送的内容");
            return;
        }
        Roster.Entry duplicate = find(group, name);
        if (duplicate != null && duplicate != editing) {
            nameInput.setError(group ? "名单里已经有这个群" : "名单里已经有这位好友");
            return;
        }
        Roster.Entry updated = new Roster.Entry(group, name, message);
        if (editing == null) entries.add(updated);
        else entries.set(entries.indexOf(editing), updated);
        selected = updated;
        Roster.save(prefs, entries, selected);
        SparkSchedule.sync(this);
        editorDialog.dismiss();
        refreshList();
    }

    private void removeEntry(Roster.Entry entry) {
        new AlertDialog.Builder(this).setTitle("从名单移除「" + display(entry) + "」？")
                .setMessage("之后的每日任务会跳过这个对象。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (dialog, which) -> {
                    int index = entries.indexOf(entry);
                    entries.remove(index);
                    if (selected == entry) selected = entries.isEmpty() ? null : entries.get(Math.min(index, entries.size() - 1));
                    Roster.save(prefs, entries, selected);
                    SparkSchedule.sync(this);
                    refreshList();
                    refreshStatus();
                }).show();
    }

    private String time(int h, int m) {
        return String.format(Locale.ROOT, "%02d:%02d", h, m);
    }

    private void chooseTime() {
        new TimePickerDialog(this, (picker, h, m) -> {
            prefs.edit().putInt("hour", h).putInt("minute", m).apply();
            SparkSchedule.sync(this);
            refreshStatus();
            if (prefs.getBoolean("enabled", false)) requestExactAlarmIfNeeded();
        }, prefs.getInt("hour", 8), prefs.getInt("minute", 0), true).show();
    }

    private void changeDaily(boolean enable) {
        if (!enable) {
            prefs.edit().putBoolean("enabled", false).apply();
            SparkSchedule.sync(this);
            return;
        }
        daily.setChecked(false);
        if (entries.isEmpty()) return;
        StringBuilder body = new StringBuilder("每天 ")
                .append(time(prefs.getInt("hour", 8), prefs.getInt("minute", 0)))
                .append(" 将按名单顺序分别发送");
        for (Roster.Entry entry : entries) {
            body.append("\n\n").append(display(entry)).append("\n").append(entry.message);
        }
        new AlertDialog.Builder(this).setTitle("开启整个名单的每日任务？")
                .setMessage(body.toString()).setNegativeButton("取消", null)
                .setPositiveButton("开启", (dialog, which) -> {
                    prefs.edit().putBoolean("enabled", true).apply();
                    SparkSchedule.sync(this);
                    refreshStatus();
                    requestExactAlarmIfNeeded();
                }).show();
    }

    private void manual(boolean all, boolean onlyPreview) {
        if (entries.isEmpty() || (!all && selected == null)) return;
        List<Roster.Entry> snapshot = all ? new ArrayList<>(entries) : Collections.singletonList(selected);
        if (onlyPreview) {
            startManual(snapshot, true);
            return;
        }
        StringBuilder body = new StringBuilder("今天已处理过的会话也会再次发送。");
        for (Roster.Entry entry : snapshot) {
            body.append("\n\n").append(display(entry)).append("\n").append(entry.message);
        }
        new AlertDialog.Builder(this)
                .setTitle(all ? "按顺序发送给全部 " + snapshot.size() + " 个会话？" : "立即发送给选中项？")
                .setMessage(body.toString())
                .setNegativeButton("取消", null)
                .setPositiveButton("确认发送", (dialog, which) -> startManual(snapshot, false)).show();
    }

    private void startManual(List<Roster.Entry> snapshot, boolean onlyPreview) {
        String feedback = SparkService.runManual(this, snapshot, onlyPreview);
        status.setText(feedback);
        scrollToRecent();
        if (!SparkService.isConnected()) {
            new AlertDialog.Builder(this).setTitle("检查无障碍服务")
                    .setMessage(feedback + "\n\n在系统设置中选择「续火花」，开启后回来重新运行。")
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("打开无障碍设置", (dialog, which) -> openAccessibilitySettings()).show();
            return;
        }
        Toast.makeText(this, feedback, Toast.LENGTH_LONG).show();
    }

    private String reportText(boolean dailyRun) {
        String result = dailyRun ? SparkService.dailyReport(prefs) : SparkService.manualReport(prefs);
        return TextUtils.isEmpty(result) ? "暂无运行记录" : result;
    }

    private void showReport(boolean dailyRun) {
        showingDailyReport = dailyRun;
        reportDialog = new AlertDialog.Builder(this).setTitle(dailyRun ? "每日发送记录" : "手动运行逐项结果")
                .setMessage(reportText(dailyRun)).setPositiveButton("关闭", null).create();
        reportDialog.setOnDismissListener(dialog -> reportDialog = null);
        reportDialog.show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("allTargets", allTargets);
        if (editorDialog == null || !editorDialog.isShowing()) return;
        state.putBoolean("editorOpen", true);
        if (editing != null) {
            state.putString("oldName", editing.name);
            state.putBoolean("oldGroup", editing.group);
        }
        state.putString("name", nameInput.getText().toString());
        state.putString("body", bodyInput.getText().toString());
        state.putBoolean("group", groupInput.isChecked());
    }

    @Override protected void onStart() {
        super.onStart();
        prefs.registerOnSharedPreferenceChangeListener(changes);
        refreshStatus();
    }

    @Override protected void onStop() {
        prefs.unregisterOnSharedPreferenceChangeListener(changes);
        super.onStop();
    }

    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (ActivityNotFoundException e) {
            toast("请打开系统设置，搜索“无障碍”，找到「续火花」");
        }
    }

    private boolean canScheduleExactAlarms() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager alarms = getSystemService(AlarmManager.class);
        return alarms != null && alarms.canScheduleExactAlarms();
    }

    private void requestExactAlarmIfNeeded() {
        if (!canScheduleExactAlarms()) requestExactAlarmPermission();
    }

    private void requestExactAlarmPermission() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:" + getPackageName())));
        } catch (ActivityNotFoundException e) {
            toast("请在系统设置中允许「续火花」使用精确闹钟");
        }
    }

    private void refreshStatus() {
        boolean enabled = prefs.getBoolean("enabled", false);
        daily.setChecked(enabled);
        daily.setText(enabled ? "已开启" : "已关闭");
        daily.setContentDescription(enabled ? "每日发送已开启" : "每日发送已关闭");
        int hour = prefs.getInt("hour", 8);
        int minute = prefs.getInt("minute", 0);
        scheduleTime.setText(time(hour, minute));
        ((View) scheduleTime.getParent()).setContentDescription("更改每日发送时间，当前 " + time(hour, minute));
        dial.setTime(hour, minute);
        status.setText(prefs.getString("status", "暂无运行记录"));
        if (reportDialog != null && reportDialog.isShowing()) reportDialog.setMessage(reportText(showingDailyReport));
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int color(int resource) { return getColor(resource); }

    private LinearLayout.LayoutParams size(int w, int h) {
        return new LinearLayout.LayoutParams(dp(w), dp(h));
    }

    private LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, WRAP, 1);
    }

    private LinearLayout.LayoutParams spaced(int space) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.topMargin = dp(space);
        return lp;
    }

    private void pad(View view, int left, int top, int right, int bottom) {
        view.setPaddingRelative(dp(left), dp(top), dp(right), dp(bottom));
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private RippleDrawable ripple(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x337d91ad), shape(fill, radius), shape(Color.WHITE, radius));
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        return result;
    }

    private LinearLayout row() {
        LinearLayout result = new LinearLayout(this);
        result.setGravity(Gravity.CENTER_VERTICAL);
        return result;
    }

    private LinearLayout panel() {
        LinearLayout box = column();
        box.setBackground(shape(color(R.color.spark_panel), 16));
        box.setClipToOutline(true);
        return box;
    }

    private TextView text(String value, int sp, int tint, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color(tint));
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private TextView label(LinearLayout parent, String value) {
        TextView t = text(value, 14, R.color.spark_ink, false);
        parent.addView(t);
        return t;
    }

    private LinearLayout heading(String value) {
        LinearLayout head = row();
        head.setMinimumHeight(dp(47));
        head.addView(text(value, 19, R.color.spark_ink, true));
        page.addView(head, spaced(3));
        return head;
    }

    private ImageButton moreButton(String description, int tint, View.OnClickListener listener) {
        ImageButton button = new ImageButton(this);
        button.setImageResource(R.drawable.spark_more);
        button.setImageTintList(ColorStateList.valueOf(color(tint)));
        button.setScaleType(ImageView.ScaleType.CENTER);
        button.setContentDescription(description);
        button.setBackground(ripple(Color.TRANSPARENT, 12));
        button.setOnClickListener(listener);
        return button;
    }

    private Button action(String value, int tint, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(value);
        b.setTextSize(14);
        b.setTextColor(color(tint));
        b.setAllCaps(false);
        b.setLetterSpacing(0);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setBackgroundTintList(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(45));
        b.setMinimumHeight(dp(45));
        pad(b, 8, 3, 8, 3);
        b.setBackground(ripple(Color.TRANSPARENT, 10));
        b.setOnClickListener(listener);
        return b;
    }

    private final class Avatar extends View {
        private final boolean group;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Avatar(boolean group, boolean chosen) {
            super(MainActivity.this);
            this.group = group;
            setBackground(shape(color(chosen ? R.color.spark_selected : R.color.spark_inset), 12));
            paint.setColor(color(chosen ? R.color.spark_primary : R.color.spark_muted));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.65f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.save();
            canvas.scale(getWidth() / 36f, getHeight() / 36f);
            float x = group ? 14.2f : 18f;
            canvas.drawCircle(x, 13.9f, 3.2f, paint);
            Path shoulders = new Path();
            shoulders.moveTo(x - 6.7f, 25f);
            shoulders.cubicTo(x - 6.4f, 17.4f, x + 6.4f, 17.4f, x + 6.7f, 25f);
            canvas.drawPath(shoulders, paint);
            if (group) {
                canvas.drawArc(19.1f, 10.6f, 25.2f, 16.7f, -88, 171, false, paint);
                Path side = new Path();
                side.moveTo(22.2f, 19.8f);
                side.quadTo(27.1f, 20.1f, 27.5f, 24.7f);
                canvas.drawPath(side, paint);
            }
            canvas.restore();
        }
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
