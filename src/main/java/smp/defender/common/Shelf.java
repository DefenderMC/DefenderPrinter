package smp.defender.common;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * What admins do with the files of players from Discord: see them, remove them and bring them back. Removed files stay in the trash for a week.
 * A file is folder/name, where the folder is "shared" or the id of a player. No game code here, so it can be tested without a server. Main thread only.
 */
public final class Shelf {
    /** What is special about songs or pictures. */
    public interface Kind {
        /** Shown in the list after everything else, without a | in it. */
        default String extra(String id) { return ""; }
        /** What has to be remembered while the file is in the trash. */
        default String keep(String id) { return ""; }
        default void removed(String id) {}
        default void restored(String id, String kept) {}
        /** How many files a folder can hold. */
        int room(String folder);
    }

    public static final long KEEP = 7L * 24 * 3600 * 1000;
    static final int PAGE = 10;
    private static final String UUID_ = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";

    private final Path data, root, trash;
    private final String thing, file;
    private final Kind kind;
    private final Function<UUID, String> names;
    /** Tells a player something, false when they are not there. */
    private final BiPredicate<UUID, String> tell;

    /** thing is "song" or "picture", types are file endings such as "png|jpg". */
    public Shelf(Path data, Path root, String thing, String types, Kind kind, Function<UUID, String> names, BiPredicate<UUID, String> tell) {
        this.data = data; this.root = root; this.thing = thing; this.kind = kind; this.names = names; this.tell = tell;
        trash = data.resolve("trash");
        file = "[\\w-]{1,64}\\.(?:" + types + ")";
        clean();
    }

    private boolean isId(String id) { return id.matches("(?:shared|" + UUID_ + ")/" + file); }
    private static String title(String id) { String n = id.substring(id.lastIndexOf('/') + 1); return n.substring(0, n.lastIndexOf('.')).replace('_', ' '); }
    private String owner(String folder) { if (folder.equals("shared")) return "-"; String n = names.apply(UUID.fromString(folder)); return n == null ? "?" : n; }
    public static String who(String raw) { String n = raw.replaceAll("[^\\w.-]", ""); return n.isEmpty() ? "?" : n.length() > 32 ? n.substring(0, 32) : n; }

    /** Answers "list global|players <page>", "trash <page>", "remove <id> <admin>" and "restore <trash id> <admin>". Null when it is something else. */
    public String answer(String... a) {
        try {
            if (a.length == 3 && a[0].equals("list") && a[1].matches("global|players")) return list(a[1].equals("global"), number(a[2]));
            if (a.length == 2 && a[0].equals("trash")) return trash(number(a[1]));
            if (a.length == 3 && a[0].equals("remove")) { remove(a[1], who(a[2])); return "DONE"; }
            if (a.length == 3 && a[0].equals("restore")) { restore(a[1]); return "DONE"; }
            return null;
        } catch (Problem e) { return "FAIL " + e.getMessage(); }
        catch (IOException | UncheckedIOException e) { return "FAIL The server could not do that with its files."; }
    }
    private static int number(String s) throws Problem { if (!s.matches("\\d{1,5}")) throw new Problem("That is not a page."); return Integer.parseInt(s); }

    /** Remembers who added a file for everyone. */
    public void added(String id, String by) { Properties p = read("shelf"); p.setProperty("by:" + id, who(by)); write("shelf", p); }

    private static String page(List<String> all, int page) {
        int pages = Math.max(1, (all.size() + PAGE - 1) / PAGE), at = Math.min(page, pages - 1);
        StringBuilder b = new StringBuilder("PAGE " + at + " " + pages + " " + all.size());
        for (String l : all.subList(at * PAGE, Math.min(all.size(), (at + 1) * PAGE))) b.append('\n').append(l);
        return b.append("\nEND").toString();
    }

    private String list(boolean global, int page) throws IOException {
        if (!Files.isDirectory(root)) return page(List.of(), 0);
        List<String> ids;
        // A name can come from a file of that player, so everyone is asked for once.
        Map<String, String> owners = new HashMap<>();
        Function<String, String> owner = i -> owners.computeIfAbsent(i.substring(0, i.indexOf('/')), this::owner);
        try (var s = Files.walk(root, 2)) {
            ids = s.filter(Files::isRegularFile).map(f -> root.relativize(f).toString().replace('\\', '/')).filter(this::isId).filter(i -> i.startsWith("shared/") == global)
                .sorted(Comparator.comparing((String i) -> owner.apply(i).toLowerCase(Locale.ROOT)).thenComparing(i -> i.toLowerCase(Locale.ROOT))).toList();
        }
        Properties info = read("shelf");
        // Only the files on this page are looked at closer.
        int pages = Math.max(1, (ids.size() + PAGE - 1) / PAGE), at = Math.min(page, pages - 1);
        List<String> lines = new ArrayList<>(ids);
        for (int i = at * PAGE; i < Math.min(ids.size(), (at + 1) * PAGE); i++) {
            String id = ids.get(i);
            lines.set(i, id + "|" + owner.apply(id) + "|" + info.getProperty("by:" + id, "-") + "|" + Files.getLastModifiedTime(root.resolve(id)).toMillis() / 1000 + "|" + kind.extra(id));
        }
        return page(lines, at);
    }

    /** Newest first. The id is the time and then the old id. */
    private List<String> inTrash() throws IOException {
        if (!Files.isDirectory(trash)) return List.of();
        try (var s = Files.walk(trash, 3)) {
            return s.filter(Files::isRegularFile).map(f -> trash.relativize(f).toString().replace('\\', '/')).filter(t -> t.matches("\\d{13}/.+") && isId(t.substring(14))).sorted(Comparator.reverseOrder()).toList();
        }
    }

    private String trash(int page) throws IOException {
        clean();
        Properties info = read("shelf");
        List<String> all = new ArrayList<>();
        Map<String, String> owners = new HashMap<>();
        for (String t : inTrash()) {
            String id = t.substring(14), by = info.getProperty("gone:" + t, "?");
            all.add(t + "|" + owners.computeIfAbsent(id.substring(0, id.indexOf('/')), this::owner) + "|" + by.split("\\|", 2)[0] + "|" + Long.parseLong(t.substring(0, 13)) / 1000 + "|");
        }
        return page(all, page);
    }

    /** Puts it in the trash and tells the player. */
    public void remove(String id, String admin) throws Problem, IOException {
        Path from = root.resolve(isId(id) ? id : "-");
        if (!isId(id) || !Files.isRegularFile(from)) throw new Problem("That " + thing + " is not there any more.");
        clean();
        long now = System.currentTimeMillis();
        while (Files.exists(trash.resolve(now + "/" + id))) now++;
        String t = now + "/" + id, kept = kind.keep(id);
        Properties p = read("shelf");
        p.setProperty("gone:" + t, who(admin) + "|" + p.getProperty("by:" + id, "") + "|" + (kept == null ? "" : kept));
        p.remove("by:" + id);
        Path to = trash.resolve(t);
        Files.createDirectories(to.getParent());
        Files.move(from, to);
        write("shelf", p);
        kind.removed(id);
        letter(id, "An admin removed your " + thing + " \"" + title(id) + "\".");
    }

    private void restore(String t) throws Problem, IOException {
        clean();
        if (!t.matches("\\d{13}/.+") || !isId(t.substring(14)) || !Files.isRegularFile(trash.resolve(t))) throw new Problem("That " + thing + " is not in the trash any more.");
        String id = t.substring(14), folder = id.substring(0, id.indexOf('/'));
        Path dir = Files.createDirectories(root.resolve(folder));
        List<String> there;
        try (var s = Files.list(dir)) { there = s.map(f -> f.getFileName().toString()).filter(f -> f.matches(file)).toList(); }
        // Two pictures with different endings would look the same to the player.
        if (there.stream().anyMatch(f -> title(folder + "/" + f).equalsIgnoreCase(title(id)))) throw new Problem("There is a new " + thing + " with that name. Remove that one first.");
        if (there.size() >= kind.room(folder)) throw new Problem("There is no room for it, " + kind.room(folder) + " is the most.");
        Files.move(trash.resolve(t), root.resolve(id));
        Properties p = read("shelf");
        String[] was = p.getProperty("gone:" + t, "||").split("\\|", 3);
        p.remove("gone:" + t);
        if (was.length > 1 && !was[1].isEmpty()) p.setProperty("by:" + id, was[1]);
        write("shelf", p);
        kind.restored(id, was.length > 2 && !was[2].isEmpty() ? was[2] : null);
        letter(id, "Your " + thing + " \"" + title(id) + "\" is back.");
        clean();
    }

    /** Takes out what is older than a week, and empty folders. */
    private void clean() {
        try {
            if (!Files.isDirectory(trash)) return;
            Properties p = read("shelf");
            boolean changed = false;
            for (String t : inTrash()) if (System.currentTimeMillis() - Long.parseLong(t.substring(0, 13)) > KEEP) { Files.deleteIfExists(trash.resolve(t)); p.remove("gone:" + t); changed = true; }
            if (changed) write("shelf", p);
            List<Path> dirs;
            try (var s = Files.walk(trash)) { dirs = s.filter(Files::isDirectory).sorted(Comparator.reverseOrder()).toList(); }
            for (Path d : dirs) if (!d.equals(trash)) try { Files.delete(d); } catch (DirectoryNotEmptyException ignored) { }
        } catch (IOException | UncheckedIOException ignored) { }
    }

    // ---- letters for players who are not online

    private void letter(String id, String text) {
        if (id.startsWith("shared/")) return;
        String to = id.substring(0, id.indexOf('/'));
        if (tell.test(UUID.fromString(to), text)) return;
        Properties p = read("letters");
        String all = p.getProperty(to, "") + text + "\n";
        if (all.length() < 2000) { p.setProperty(to, all); write("letters", p); }
    }
    /** What this player has to be told. Call when they join, it is forgotten afterwards. */
    public List<String> letters(UUID to) {
        if (!Files.exists(data.resolve("letters.properties"))) return List.of();
        Properties p = read("letters");
        String all = (String) p.remove(to.toString());
        if (all == null) return List.of();
        write("letters", p);
        return all.lines().toList();
    }

    private Properties read(String name) {
        Properties p = new Properties();
        try (Reader in = Files.newBufferedReader(data.resolve(name + ".properties"))) { p.load(in); } catch (IOException | IllegalArgumentException ignored) { }
        return p;
    }
    private void write(String name, Properties p) {
        try {
            Files.createDirectories(data);
            Path half = data.resolve(name + ".new");
            try (Writer out = Files.newBufferedWriter(half)) { p.store(out, null); }
            Files.move(half, data.resolve(name + ".properties"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) { }
    }
}
