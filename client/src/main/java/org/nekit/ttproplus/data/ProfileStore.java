package org.nekit.ttproplus.data;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.nekit.ttproplus.R;

/** The original profile keeps its original files. Renaming never moves user data. */
public final class ProfileStore {
    private static final String ACTIVE = "active";
    private static final String NAME = "name.";
    interface Files { SharedPreferences open(String name); }
    private final Files files;
    private final String baseName;
    private final String mainLabel;
    private final SharedPreferences index;

    public ProfileStore(Context ctx) {
        this(name -> ctx.getSharedPreferences(name, Context.MODE_PRIVATE),
                base(ctx), ctx.getString(R.string.profile_default_name));
    }

    ProfileStore(Files files, String baseName, String mainLabel) {
        this.files = files;
        this.baseName = baseName;
        this.mainLabel = mainLabel;
        index = files.open("tt_profile_index");
    }

    private static SharedPreferences catalog(Context ctx) {
        return ctx.getSharedPreferences("tt_profile_index", Context.MODE_PRIVATE);
    }

    private static String active(SharedPreferences index) {
        String id = index.getString(ACTIVE, ProfileRules.MAIN);
        return index.contains(NAME + id) ? id : ProfileRules.MAIN;
    }

    public String current() { return active(index); }

    private static String base(Context ctx) { return ctx.getPackageName() + "_preferences"; }

    public static String settingsName(Context ctx) {
        return ProfileRules.file(base(ctx), active(catalog(ctx)));
    }

    public static SharedPreferences settings(Context ctx) {
        return ctx.getSharedPreferences(settingsName(ctx), Context.MODE_PRIVATE);
    }

    public static SharedPreferences servers(Context ctx) {
        return ctx.getSharedPreferences(ProfileRules.file("serverlist", active(catalog(ctx))), Context.MODE_PRIVATE);
    }

    private SharedPreferences file(String base, String id) {
        return files.open(ProfileRules.file(base, id));
    }

    public Map<String, String> names() {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(ProfileRules.MAIN, mainLabel);
        for (Map.Entry<String, ?> entry : new TreeMap<>(index.getAll()).entrySet()) {
            if (entry.getKey().startsWith(NAME)) {
                result.put(entry.getKey().substring(NAME.length()), (String) entry.getValue());
            }
        }
        return result;
    }

    public boolean valid(String editing, String name) {
        return ProfileRules.valid(names(), editing, name);
    }

    @SuppressWarnings("unchecked")
    private boolean copy(String base, String source, String dest) {
        SharedPreferences.Editor out = file(base, dest).edit().clear();
        for (Map.Entry<String, ?> entry : file(base, source).getAll().entrySet()) {
            String k = entry.getKey();
            if (!transferable(base, k)) continue;
            Object v = entry.getValue();
            if (v instanceof String) out.putString(k, (String) v);
            else if (v instanceof Integer) out.putInt(k, (Integer) v);
            else if (v instanceof Boolean) out.putBoolean(k, (Boolean) v);
            else if (v instanceof Float) out.putFloat(k, (Float) v);
            else if (v instanceof Long) out.putLong(k, (Long) v);
            else if (v instanceof Set) out.putStringSet(k, new HashSet<>((Set<String>) v));
        }
        return out.commit();
    }

    private static boolean transferable(String base, String key) {
        return ProfileRules.copyable(key) || ("serverlist".equals(base)
                && key.matches("[0-9]+(?:" + ServerEntry.KEY_PASSWORD + "|" + ServerEntry.KEY_CHANPASSWD + ")"));
    }

    private Map<String, Object> portable(String base, String id) {
        Map<String, Object> result = new TreeMap<>();
        for (Map.Entry<String, ?> entry : file(base, id).getAll().entrySet()) {
            String key = entry.getKey();
            if (!transferable(base, key) || key.startsWith("geo_")) continue;
            Object value = entry.getValue();
            Map<String, Object> field = new LinkedHashMap<>();
            field.put("type", value instanceof Set ? "StringSet" : value.getClass().getSimpleName());
            field.put("value", value);
            result.put(key, field);
        }
        return result;
    }

    public String exportJson(String selected) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("format", "TeamTalk Next");
        doc.put("version", 1);
        java.util.List<Map<String, Object>> profiles = new java.util.ArrayList<>();
        String activeId = current();
        for (Map.Entry<String, String> e : names().entrySet()) {
            String id = e.getKey();
            if (selected != null && !id.equals(selected)) continue;
            Map<String, Object> profile = new LinkedHashMap<>();
            profile.put("name", e.getValue());
            profile.put("active", activeId.equals(id));
            profile.put("settings", portable(baseName, id));
            profile.put("servers", portable("serverlist", id));
            profiles.add(profile);
        }
        if (profiles.isEmpty()) throw new IllegalArgumentException("Profile no longer exists");
        doc.put("profiles", profiles);
        return new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(doc);
    }

    public static SharedPreferences settingsFor(Context ctx, String id) {
        return ctx.getSharedPreferences(ProfileRules.file(base(ctx), id), Context.MODE_PRIVATE);
    }

    public boolean create(String name, String source) {
        if (!valid(null, name) || (source != null && !names().containsKey(source))) return false;
        String id = UUID.randomUUID().toString();
        if (source != null && (!copy(baseName, source, id) || !copy("serverlist", source, id))) {
            erase(id);
            return false;
        }
        return index.edit().putString(NAME + id, name.trim()).commit();
    }

    public boolean rename(String id, String name) {
        return names().containsKey(id) && valid(id, name)
                && index.edit().putString(NAME + id, name.trim()).commit();
    }

    public boolean select(String id) {
        return names().containsKey(id) && index.edit().putString(ACTIVE, id).commit();
    }

    public interface LiveSession {
        boolean restore(String id);
    }

    // The caller has already parked the old session. If the target dropped
    // meanwhile, put the original profile and connection back together.
    public String switchLive(String target, LiveSession session) {
        String previous = current();
        if (select(target) && session.restore(target)) return target;
        if (select(previous) && session.restore(previous)) return previous;
        return null;
    }

    private boolean erase(String id) {
        return file(baseName, id).edit().clear().commit()
                && file("serverlist", id).edit().clear().commit();
    }

    public boolean delete(String id) {
        if (ProfileRules.MAIN.equals(id) || current().equals(id) || !names().containsKey(id)) return false;
        return erase(id) && index.edit().remove(NAME + id).commit();
    }
}
