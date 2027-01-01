package org.nekit.ttproplus.data;

import java.util.Locale;
import java.util.Map;

public final class ProfileRules {
    public static final String MAIN = "main";

    static String file(String base, String id) {
        return MAIN.equals(id) ? base : base + "_profile_" + id;
    }

    static boolean valid(Map<String, String> names, String editing, String name) {
        if (name == null || name.trim().isEmpty() || name.length() > 64) return false;
        for (Map.Entry<String, String> entry : names.entrySet()) {
            if (!entry.getKey().equals(editing) && entry.getValue().equalsIgnoreCase(name.trim())) return false;
        }
        return true;
    }

    static boolean copyable(String key) {
        String k = key.toLowerCase(Locale.ROOT);
        return !k.contains("password") && !k.contains("passwd") && !k.contains("bearware")
                && !k.contains("token") && !k.contains("secret") && !k.contains("credential");
    }
}
