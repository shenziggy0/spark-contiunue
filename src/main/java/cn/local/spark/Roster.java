package cn.local.spark;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

final class Roster {
    static final class Entry {
        public final boolean group;
        public final String name, message;

        Entry(boolean group, String name, String message) {
            this.group = group;
            this.name = name.trim();
            this.message = message;
        }

        boolean sameTarget(Entry other) {
            return other != null && group == other.group && name.equals(other.name);
        }
    }

    private Roster() {}

    static List<Entry> entries(SharedPreferences prefs) {
        List<Entry> result = new ArrayList<>();
        if (!prefs.contains("roster")) {
            Entry old = selected(prefs);
            if (old != null) result.add(old);
            return result;
        }
        try {
            JSONArray data = new JSONArray(prefs.getString("roster", "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONArray item = data.getJSONArray(i);
                result.add(new Entry(item.getBoolean(0), item.getString(1), item.getString(2)));
            }
        } catch (JSONException e) {
            // 无法完整读取名单时停止，避免只发给其中一部分人。
            result.clear();
        }
        return result;
    }

    static Entry selected(SharedPreferences prefs) {
        String name = prefs.getString("target", "");
        String message = prefs.getString("message", "");
        if (name.trim().isEmpty() || message.trim().isEmpty()) return null;
        return new Entry(prefs.getBoolean("group", false), name, message);
    }

    static void save(SharedPreferences prefs, List<Entry> entries, Entry selected) {
        JSONArray data = new JSONArray();
        Entry choice = null;
        for (Entry entry : entries) {
            data.put(new JSONArray().put(entry.group).put(entry.name).put(entry.message));
            if (entry.sameTarget(selected)) choice = entry;
        }
        SharedPreferences.Editor edit = prefs.edit().putString("roster", data.toString());
        if (choice == null && !entries.isEmpty()) choice = entries.get(0);
        if (choice == null) {
            edit.remove("target").remove("message").remove("group").putBoolean("enabled", false);
        } else {
            edit.putString("target", choice.name).putString("message", choice.message).putBoolean("group", choice.group);
        }
        edit.apply();
    }
}
