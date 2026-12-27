package smp.defender.printer;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.util.*;
import org.bukkit.util.Vector;

/** Where a picture hangs: size x size blocks on one side of a wall, a floor or a ceiling. Nothing here changes the world. */
final class Spot {
    /** A place, and what is wrong with it (null: it fits). */
    record Fit(Spot spot, String problem) {}

    final BlockFace face, up;
    final int size;
    private final int[] right, down, out;
    /** The first part from the left and from the top, and the side of the wall, counted along right, down and out. */
    private final int left, top, wall;

    private Spot(BlockFace face, BlockFace up, int size, int left, int top, int wall) {
        this.face = face; this.up = up; this.size = size; this.left = left; this.top = top; this.wall = wall;
        right = right(face, up); down = steps(up.getOppositeFace()); out = steps(face);
    }

    private static int[] steps(BlockFace f) { return new int[]{f.getModX(), f.getModY(), f.getModZ()}; }
    /** To the right for somebody who looks at the wall. */
    private static int[] right(BlockFace face, BlockFace up) {
        int[] u = steps(up), f = steps(face);
        return new int[]{u[1] * f[2] - u[2] * f[1], u[2] * f[0] - u[0] * f[2], u[0] * f[1] - u[1] * f[0]};
    }
    private static double along(int[] way, double x, double y, double z) { return way[0] * x + way[1] * y + way[2] * z; }

    /** The place of a picture, seen from the block of one of its parts. */
    static Spot of(Block part, BlockFace face, BlockFace up, int size, int col, int row) {
        double x = part.getX() + 0.5, y = part.getY() + 0.5, z = part.getZ() + 0.5;
        return new Spot(face, up, size, (int) Math.floor(along(right(face, up), x, y, z)) - col, (int) Math.floor(along(steps(up.getOppositeFace()), x, y, z)) - row, (int) Math.floor(along(steps(face), x, y, z)));
    }

    int[] cell(int col, int row) {
        int[] c = new int[3];
        for (int i = 0; i < 3; i++) c[i] = (int) Math.floor(right[i] * (left + col + 0.5) + down[i] * (top + row + 0.5) + out[i] * (wall + 0.5));
        return c;
    }

    /** A point on the picture, counted in blocks from its top left corner. */
    Vector point(double fromLeft, double fromTop, double away) {
        double a = left + fromLeft, b = top + fromTop, c = wall + away;
        return new Vector(right[0] * a + down[0] * b + out[0] * c, right[1] * a + down[1] * b + out[1] * c, right[2] * a + down[2] * b + out[2] * c);
    }

    BoundingBox box() { return BoundingBox.of(point(0, 0, 0), point(size, size, 0.2)); }

    /** How far the map is turned in its frame, so that its top points up. */
    int turns() {
        return switch (face) {
            case UP -> switch (up) { case EAST -> 1; case SOUTH -> 2; case WEST -> 3; default -> 0; };
            case DOWN -> switch (up) { case EAST -> 1; case NORTH -> 2; case WEST -> 3; default -> 0; };
            default -> 0;
        };
    }

    /**
     * The middle goes to the point that was clicked. If it does not fit there, the picture slides to the nearest place where it does,
     * as long as the clicked block stays behind it.
     */
    static Fit find(Block clicked, BlockFace face, BlockFace looks, Vector point, int size) {
        BlockFace up = face == BlockFace.UP ? looks : face == BlockFace.DOWN ? looks.getOppositeFace() : BlockFace.UP;
        Spot one = of(clicked.getRelative(face), face, up, 1, 0, 0);
        double wantLeft = along(one.right, point.getX(), point.getY(), point.getZ()) - size / 2.0, wantTop = along(one.down, point.getX(), point.getY(), point.getZ()) - size / 2.0;
        List<Spot> all = new ArrayList<>();
        for (int l = one.left - size + 1; l <= one.left; l++) for (int t = one.top - size + 1; t <= one.top; t++) all.add(new Spot(face, up, size, l, t, one.wall));
        all.sort(java.util.Comparator.comparingDouble(s -> Math.hypot(s.left - wantLeft, s.top - wantTop)));
        World w = clicked.getWorld();
        Spot around = new Spot(face, up, size * 2 - 1, one.left - size + 1, one.top - size + 1, one.wall);
        List<Entity> hanging = new ArrayList<>(w.getNearbyEntities(around.box(), e -> e instanceof Hanging));
        Map<Long, String> known = new HashMap<>();
        String first = null;
        for (Spot s : all) {
            String problem = null;
            for (int c = 0; c < size && problem == null; c++) for (int r = 0; r < size && problem == null; r++) {
                int[] at = s.cell(c, r);
                String p = known.computeIfAbsent((long) (s.left + c) << 32 | (s.top + r) & 0xFFFFFFFFL, k -> problem(w, at, face, hanging));
                if (!p.isEmpty()) problem = p;
            }
            if (problem == null) return new Fit(s, null);
            if (first == null) first = problem;
        }
        return new Fit(all.getFirst(), first);
    }

    static boolean loaded(World w, int x, int z) { return w.isChunkLoaded(x >> 4, z >> 4) && w.getChunkAt(x >> 4, z >> 4).isEntitiesLoaded(); }

    /** The same rules as for an item frame, and nothing may stand in front. Empty when it is fine. */
    private static String problem(World w, int[] c, BlockFace face, List<Entity> hanging) {
        int bx = c[0] - face.getModX(), by = c[1] - face.getModY(), bz = c[2] - face.getModZ();
        if (c[1] < w.getMinHeight() || c[1] >= w.getMaxHeight() || by < w.getMinHeight() || by >= w.getMaxHeight() || !loaded(w, c[0], c[2]) || !loaded(w, bx, bz)
            || !w.getWorldBorder().isInside(new Location(w, c[0] + 0.5, c[1], c[2] + 0.5))) return "Not enough room";
        if (!w.getBlockAt(bx, by, bz).isSolid()) return "No wall behind a part";
        Block front = w.getBlockAt(c[0], c[1], c[2]);
        if (!front.isReplaceable() || front.getType() == Material.LAVA || front.getType() == Material.FIRE || front.getType() == Material.SOUL_FIRE) return "Something is in the way";
        BoundingBox part = BoundingBox.of(new Vector(c[0], c[1], c[2]), new Vector(c[0] + 1, c[1] + 1, c[2] + 1)).expand(face, -0.9).expand(-0.01);
        // In a corner two frames may touch, if they are on different walls. Everything else may not.
        for (Entity e : hanging) if (e.getBoundingBox().overlaps(part) && (!(e instanceof ItemFrame f) || f.getFacing() == face)) return "Something hangs there already";
        return "";
    }
}
