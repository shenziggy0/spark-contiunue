package cn.local.spark;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RosterTest {
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("spark-roster", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    @Test
    public void emptyPrefsHaveNoEntriesOrSelection() {
        assertTrue(Roster.entries(prefs).isEmpty());
        assertNull(Roster.selected(prefs));
    }

    @Test
    public void selectedRequiresNameAndMessage() {
        prefs.edit().putString("target", "  ").putString("message", "你好").commit();
        assertNull(Roster.selected(prefs));

        prefs.edit().putString("target", "阿明").putString("message", "   ").commit();
        assertNull(Roster.selected(prefs));

        prefs.edit().putString("target", " 阿明 ").putString("message", "续火花").putBoolean("group", false).commit();
        Roster.Entry selected = Roster.selected(prefs);
        assertNotNull(selected);
        assertEquals("阿明", selected.name);
        assertEquals("续火花", selected.message);
        assertFalse(selected.group);
    }

    @Test
    public void migratesLegacySelectionWhenRosterKeyMissing() {
        prefs.edit()
                .putString("target", "周末群")
                .putString("message", "大家早")
                .putBoolean("group", true)
                .commit();

        List<Roster.Entry> entries = Roster.entries(prefs);
        assertEquals(1, entries.size());
        assertTrue(entries.get(0).group);
        assertEquals("周末群", entries.get(0).name);
        assertEquals("大家早", entries.get(0).message);
    }

    @Test
    public void saveWritesRosterAndKeepsMatchingSelection() {
        Roster.Entry friend = new Roster.Entry(false, "阿明", "早");
        Roster.Entry group = new Roster.Entry(true, "周末群", "大家好");
        Roster.save(prefs, Arrays.asList(friend, group), group);

        List<Roster.Entry> loaded = Roster.entries(prefs);
        assertEquals(2, loaded.size());
        assertTrue(friend.sameTarget(loaded.get(0)));
        assertTrue(group.sameTarget(loaded.get(1)));
        assertEquals("大家好", loaded.get(1).message);

        Roster.Entry selected = Roster.selected(prefs);
        assertNotNull(selected);
        assertTrue(group.sameTarget(selected));
        assertEquals("大家好", selected.message);
        assertTrue(prefs.contains("roster"));
    }

    @Test
    public void saveFallsBackToFirstEntryWhenSelectionMissing() {
        Roster.Entry friend = new Roster.Entry(false, "阿明", "早");
        Roster.Entry other = new Roster.Entry(false, "阿华", "晚安");
        Roster.save(prefs, Arrays.asList(friend, other), new Roster.Entry(true, "不存在", "x"));

        Roster.Entry selected = Roster.selected(prefs);
        assertNotNull(selected);
        assertTrue(friend.sameTarget(selected));
    }

    @Test
    public void saveEmptyRosterClearsSelectionAndDisablesDaily() {
        prefs.edit().putBoolean("enabled", true).commit();
        Roster.save(prefs, Collections.singletonList(new Roster.Entry(false, "阿明", "早")), null);
        Roster.save(prefs, Collections.emptyList(), null);

        assertTrue(Roster.entries(prefs).isEmpty());
        assertNull(Roster.selected(prefs));
        assertFalse(prefs.getBoolean("enabled", true));
        assertFalse(prefs.contains("target"));
    }

    @Test
    public void corruptRosterReturnsEmptyListInsteadOfPartialSend() {
        prefs.edit().putString("roster", "{not-json").commit();
        assertTrue(Roster.entries(prefs).isEmpty());
    }

    @Test
    public void sameTargetIgnoresMessageAndDistinguishesGroup() {
        Roster.Entry friend = new Roster.Entry(false, "同名", "一");
        Roster.Entry sameFriend = new Roster.Entry(false, "同名", "二");
        Roster.Entry group = new Roster.Entry(true, "同名", "一");

        assertTrue(friend.sameTarget(sameFriend));
        assertFalse(friend.sameTarget(group));
        assertFalse(friend.sameTarget(null));
    }

    @Test
    public void entryTrimsName() {
        Roster.Entry entry = new Roster.Entry(false, "  阿明  ", "早");
        assertEquals("阿明", entry.name);
    }
}
