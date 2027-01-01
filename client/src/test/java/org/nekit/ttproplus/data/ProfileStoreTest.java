package org.nekit.ttproplus.data;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProfileStoreTest {
    private final Map<String, Map<String, Object>> disk = new HashMap<>();

    private SharedPreferences open(String name) {
        Map<String, Object> values = disk.computeIfAbsent(name, n -> new HashMap<>());
        return (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SharedPreferences.class, SharedPreferences.Editor.class}, (proxy, m, args) -> {
                    switch (m.getName()) {
                        case "getAll": return new HashMap<>(values);
                        case "contains": return values.containsKey(args[0]);
                        case "getString": return values.getOrDefault(args[0], args[1]);
                        case "edit": return proxy;
                        case "clear": values.clear(); return proxy;
                        case "remove": values.remove(args[0]); return proxy;
                        case "commit": return true;
                        default:
                            if (!m.getName().startsWith("put")) throw new AssertionError(m);
                            values.put((String) args[0], args[1]);
                            return proxy;
                    }
                });
    }

    private ProfileStore store() { return new ProfileStore(this::open, "app_preferences", "Main"); }
    private String other(ProfileStore p) {
        for (String id : p.names().keySet()) if (!id.equals("main")) return id;
        throw new AssertionError();
    }

    @Test public void existingDataAndCleanProfileStaySeparate() {
        open("app_preferences").edit().putString("nickname_text", "Original").commit();
        ProfileStore p = store();
        assertEquals("main", p.current());
        assertTrue(p.create("Работа", null));
        String id = other(p);
        assertTrue(p.select(id));
        assertEquals(id, store().current());
        SharedPreferences clean = open(ProfileRules.file("app_preferences", id));
        assertTrue(clean.getAll().isEmpty());
        clean.edit().putString("nickname_text", "Other").commit();
        assertTrue(p.rename(id, "Дом"));
        assertTrue(p.select("main"));
        assertEquals("Original", open(ProfileRules.file("app_preferences", p.current())).getString("nickname_text", ""));
        assertEquals("Other", clean.getString("nickname_text", ""));
    }

    @Test public void clonePreservesServerPasswordsButOmitsAccounts() {
        open("serverlist").edit().putString("0ipaddr", "example.org").putString("0password", "test")
                .putString("0chanpasswd", "channel-test").putString("1password", "second-test").putInt("0tcpport", 10333).commit();
        open("app_preferences").edit().putString("bearware_accounts_json", "test")
                .putString("bearware_token", "test").putBoolean("pref_tts_muted", true).commit();
        ProfileStore p = store();
        assertTrue(p.create("Copy", "main"));
        String id = other(p);
        Map<String, ?> servers = open(ProfileRules.file("serverlist", id)).getAll();
        assertEquals(5, servers.size());
        assertEquals("test", servers.get("0password"));
        assertEquals("channel-test", servers.get("0chanpasswd"));
        assertEquals("second-test", servers.get("1password"));
        assertTrue(p.exportJson(id).contains("second-test"));
        assertEquals(10333, servers.get("0tcpport"));
        assertEquals("example.org", servers.get("0ipaddr"));
        Map<String, ?> settings = open(ProfileRules.file("app_preferences", id)).getAll();
        assertEquals(1, settings.size());
        assertEquals(true, settings.get("pref_tts_muted"));
    }

    @Test public void deletionAndNameGuards() {
        ProfileStore p = store();
        assertFalse(p.create("  ", null));
        assertFalse(p.create(" MAIN ", null));
        assertFalse(p.select("unknown"));
        assertTrue(p.create("Тест", null));
        assertFalse(p.create("тЕст", null));
        String id = other(p);
        assertTrue(p.select(id));
        assertFalse(p.delete(id));
        assertFalse(p.delete("main"));
        assertFalse(p.rename(id, "main"));
        assertTrue(p.select("main"));
        assertTrue(p.delete(id));
        assertFalse(store().select(id));
    }

    @Test public void exportOneAndAllIncludeServerPasswordsAndExcludeTokens() {
        ProfileStore p = store();
        open("serverlist").edit().putString("0password", "server-test").putString("0chanpasswd", "channel-test")
                .putString("0ipaddr", "a.example").putInt("0tcpport", 10333).commit();
        open("app_preferences").edit().putString("bearware_accounts_json", "hidden")
                .putString("bearware_token", "hidden").putBoolean("pref_tts_muted", true).commit();
        assertTrue(p.create("Работа", null));
        String id = other(p);
        assertTrue(p.select(id));
        String all = p.exportJson(null);
        assertFalse(all.contains("hidden"));
        com.google.gson.JsonArray profiles = new com.google.gson.Gson().fromJson(all,
                com.google.gson.JsonObject.class).getAsJsonArray("profiles");
        assertEquals(2, profiles.size());
        for (String json : new String[]{all, p.exportJson("main")}) {
            assertTrue(json.contains("server-test"));
            assertTrue(json.contains("channel-test"));
            assertFalse(json.contains("hidden"));
        }
        assertEquals("Integer", profiles.get(0).getAsJsonObject().getAsJsonObject("servers")
                .getAsJsonObject("0tcpport").get("type").getAsString());
        assertTrue(profiles.get(1).getAsJsonObject().get("active").getAsBoolean());
        String one = p.exportJson(id);
        assertTrue(one.contains("Работа"));
        assertFalse(one.contains("a.example"));
        assertFalse(one.contains("server-test"));
    }

    @Test public void liveSwitchDoesNotReopenPreviousServerOnSuccess() {
        ProfileStore p = store();
        assertTrue(p.create("B", null));
        String target = other(p);
        assertEquals(target, p.switchLive(target, id -> {
            assertEquals(target, id);
            assertEquals(target, store().current());
            return true;
        }));
    }

    @Test public void lostTargetRestoresPreviousProfileAndSession() {
        ProfileStore p = store();
        p.create("B", null);
        String target = other(p);
        java.util.List<String> attempts = new java.util.ArrayList<>();
        assertEquals("main", p.switchLive(target, id -> {
            attempts.add(id);
            assertEquals(id, p.current());
            return id.equals("main");
        }));
        assertEquals(java.util.Arrays.asList(target, "main"), attempts);
        assertEquals("main", store().current());
        assertNull(p.switchLive(target, id -> false));
        assertEquals("main", store().current());
    }
}
