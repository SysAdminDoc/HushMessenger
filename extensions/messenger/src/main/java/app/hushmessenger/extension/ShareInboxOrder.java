/* SPDX-License-Identifier: GPL-3.0-only */
package app.hushmessenger.extension;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;

/**
 * LocalPins can replace a supplier's list with the same rows in a different order.
 * Keep the order before that replacement for sharing, not for rendering the inbox.
 * Identity-only, bounded and weak: no keys, summaries or lists are kept alive.
 * A fresh stock list, even one containing the same rows, starts with its own order.
 */
final class ShareInboxOrder {
    private static final int MAX_LISTS = 16, MAX_ROWS = 1000;
    private static final List<Entry> entries = new ArrayList<>();

    private static final class Entry {
        final WeakReference<Collection<?>> list;
        final List<WeakReference<Object>> rows = new ArrayList<>();

        Entry(Collection<?> replacement, Collection<?> original) {
            list = new WeakReference<>(replacement);
            for (Object row : original) rows.add(new WeakReference<>(row));
        }
    }

    private ShareInboxOrder() {}

    static synchronized Collection<?> original(Collection<?> current) {
        for (Iterator<Entry> it = entries.iterator(); it.hasNext();) {
            Entry entry = it.next();
            Collection<?> list = entry.list.get();
            if (list == null) {
                it.remove();
            } else if (list == current) {
                if (entry.rows.size() != current.size()) return current;
                IdentityHashMap<Object, Boolean> remaining = new IdentityHashMap<>();
                for (Object row : current) remaining.put(row, true);
                List<Object> ordered = new ArrayList<>(current.size());
                for (WeakReference<Object> ref : entry.rows) {
                    Object row = ref.get();
                    if (row == null || remaining.remove(row) == null) return current;
                    ordered.add(row);
                }
                return remaining.isEmpty() ? ordered : current;
            }
        }
        return current;
    }

    static synchronized void remember(List<?> before, List<?> replacement) {
        if (before == replacement || before.size() != replacement.size() || before.size() > MAX_ROWS) return;
        // A second arrange() of an already reordered list retains the first stock order.
        Collection<?> ordered = original(before);
        for (Iterator<Entry> it = entries.iterator(); it.hasNext();) {
            Collection<?> list = it.next().list.get();
            if (list == null || list == replacement) it.remove();
        }
        if (entries.size() >= MAX_LISTS) entries.remove(0);
        entries.add(new Entry(replacement, ordered));
    }
}
