package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.callback.StringValueChangedCallback;
import com.bitwig.extension.controller.api.SettableStringValue;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** Small numbers kept in the Bitwig project itself (drum offsets, step lengths). The oldest go first when full. */
public class Memory {
    public static final int MAX_CHARS = 8000;
    private final Map<String, Integer> values = new LinkedHashMap<>();
    private final SettableStringValue store;

    public Memory(SettableStringValue store) {
        this.store = store;
        store.addValueObserver((StringValueChangedCallback) text -> load((String) text));
    }

    public Integer get(String key) { return values.get(clean(key)); }

    public void put(String key, int value) {
        values.remove(clean(key));
        values.put(clean(key), value);
        save();
    }

    private void save() {
        String text = text();
        for (Iterator<String> it = values.keySet().iterator(); text.length() > MAX_CHARS && it.hasNext(); text = text()) {
            it.next();
            it.remove();
        }
        store.set(text);
    }

    /** Gives the keys starting with {@code to} the values of those starting with {@code from}, and no other. */
    public void copy(String from, String to) {
        String source = clean(from), target = clean(to);
        Map<String, Integer> copies = new LinkedHashMap<>();
        values.forEach((key, value) -> { if (key.startsWith(source)) copies.put(target + key.substring(source.length()), value); });
        values.keySet().removeIf(key -> key.startsWith(target));
        values.putAll(copies);
        save();
    }

    private void load(String text) {
        values.clear();
        for (String entry : text.split(";")) {
            int equals = entry.lastIndexOf('=');
            if (equals < 1) continue;
            try {
                values.put(entry.substring(0, equals), Integer.parseInt(entry.substring(equals + 1)));
            } catch (NumberFormatException e) {
                // edited by hand: skip this entry
            }
        }
    }

    private String text() {
        StringBuilder text = new StringBuilder();
        values.forEach((key, value) -> text.append(key).append('=').append(value).append(';'));
        return text.toString();
    }

    private static String clean(String key) { return key.replace(';', '_').replace('=', '_'); }
}
