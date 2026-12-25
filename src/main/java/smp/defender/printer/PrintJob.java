package smp.defender.printer;

import java.util.UUID;

/** The page in a printer. It is saved in the block, so it is still there after a restart. */
record PrintJob(UUID owner, String ownerName, String map, String file, int size, long start, long end) {
    static int seconds(int size) { return 3 + size * 2; }

    boolean done(long now) { return now >= end; }
    int percent(long now) { return (int) Math.clamp((now - start) * 100 / Math.max(1, end - start), 0, 100); }
    int left(long now) { return (int) Math.max(0, (end - now + 999) / 1000); }

    String save() { return String.join("\t", owner.toString(), ownerName, map, file, "" + size, "" + start, "" + end); }

    static PrintJob load(String s) {
        if (s == null) return null;
        try {
            String[] a = s.split("\t", -1);
            return new PrintJob(UUID.fromString(a[0]), a[1], a[2], a[3], Integer.parseInt(a[4]), Long.parseLong(a[5]), Long.parseLong(a[6]));
        } catch (RuntimeException e) { return null; }
    }
}
