package smp.defender.printer;

import java.util.UUID;
import org.bukkit.block.BlockFace;

/** One part of a hanging picture. It is saved in the frame, so every part knows the whole picture, also after a restart. */
record Hung(UUID id, UUID owner, String ownerName, Print print, BlockFace up, int col, int row) {
    /** What is on the picture: the number that ImageFrame gave it, how many blocks wide and high, and its name. */
    record Print(int image, int size, String name) {
        String save() { return image + "\t" + size + "\t" + name; }
        static Print load(String s) {
            if (s == null) return null;
            try {
                String[] a = s.split("\t", -1);
                int size = Integer.parseInt(a[1]);
                return size < 1 || size > 5 ? null : new Print(Integer.parseInt(a[0]), size, a[2]);
            } catch (RuntimeException e) { return null; }
        }
    }

    String save() { return String.join("\t", id.toString(), owner.toString(), ownerName, up.name(), "" + col, "" + row, print.save()); }

    static Hung load(String s) {
        if (s == null) return null;
        try {
            String[] a = s.split("\t", 7);
            Print p = Print.load(a[6]);
            return p == null ? null : new Hung(UUID.fromString(a[0]), UUID.fromString(a[1]), a[2], p, BlockFace.valueOf(a[3]), Integer.parseInt(a[4]), Integer.parseInt(a[5]));
        } catch (RuntimeException e) { return null; }
    }
}
