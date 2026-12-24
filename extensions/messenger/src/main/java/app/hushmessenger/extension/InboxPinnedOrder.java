/* SPDX-License-Identifier: GPL-3.0-only */
package app.hushmessenger.extension;

import java.lang.reflect.Field;
import java.util.*;

/** Presentation only: reorder pinned chat row objects in the returned inbox list.
 * Never alter supplier lists, summary flags, pin storage, or the share snapshot. */
public final class InboxPinnedOrder {
    private InboxPinnedOrder() {}
    private static final String ROW = "X.2TL";
    private static final String SUMMARY = "com.facebook.messaging.model.threads.ThreadSummary";
    private static final String IMMUTABLE = "com.google.common.collect.ImmutableList";
    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field f = type.getDeclaredField(name); f.setAccessible(true); return f;
    }
    private static final class Pin {
        final Object row; final long time;
        Pin(Object row, long time) { this.row = row; this.time = time; }
    }
    public static Object sort(Object raw) {
        try {
            if (!Settings.enabled(PinnedShareCompletion.INBOX) || !(raw instanceof List)) return raw;
            List<?> rows = (List<?>) raw;
            if (rows.size() < 2 || rows.size() > 10000) return raw;
            ClassLoader cl = raw.getClass().getClassLoader();
            Class<?> immutable = Class.forName(IMMUTABLE, false, cl);
            if (!immutable.isInstance(raw)) return raw;
            Class<?> rowType = Class.forName(ROW, false, cl);
            Class<?> summaryType = Class.forName(SUMMARY, false, cl);
            Field summary = field(rowType, "A02");
            Field flag = field(summaryType, "A2T"), other = field(summaryType, "A2S"), time = field(summaryType, "A0M");
            List<Integer> slots = new ArrayList<>(); List<Pin> pins = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                Object row = rows.get(i);
                if (row == null || row.getClass() != rowType) continue;
                Object s = summary.get(row);
                if (!summaryType.isInstance(s)) return raw;
                if (!flag.getBoolean(s) && !other.getBoolean(s)) continue;
                slots.add(i); pins.add(new Pin(row, time.getLong(s)));
            }
            if (pins.size() < 2) return raw;
            // Stable ties preserve stock/Hush order. Unknown times follow known times.
            pins.sort((a,b) -> Long.compare(Math.max(0L,b.time), Math.max(0L,a.time)));
            List<Object> out = new ArrayList<>(rows);
            boolean changed = false;
            for (int i = 0; i < slots.size(); i++) {
                int at = slots.get(i); Object row = pins.get(i).row;
                changed |= out.get(at) != row; out.set(at, row);
            }
            if (!changed) return raw;
            Object result = immutable.getMethod("copyOf", Collection.class).invoke(null, out);
            return immutable.isInstance(result) ? result : raw;
        } catch (Exception | LinkageError e) { return raw; }
    }
}
