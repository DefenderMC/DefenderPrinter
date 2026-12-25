package smp.defender.printer;

import smp.defender.common.*;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.*;
import javax.imageio.stream.ImageInputStream;

/** Each player's pictures, saved as files so they keep working after a link expires. */
final class Pictures {
    static final int LIMIT = 10;
    private static final int MAX_BYTES = 10 << 20;
    private static final Set<String> HOSTS = Set.of("cdn.discordapp.com", "media.discordapp.net", "i.imgur.com", "i.ibb.co", "media.tenor.com", "media.giphy.com", "i.giphy.com");

    private final Path root;
    private final Map<Path, int[]> previews = new ConcurrentHashMap<>();
    private final Set<Path> loading = ConcurrentHashMap.newKeySet();
    final ExecutorService worker = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "DefenderPrinter"); t.setDaemon(true); return t; });

    Pictures(File folder) { root = folder.toPath().resolve("pictures"); }

    List<Path> of(UUID player) {
        Path dir = root.resolve(player.toString());
        if (!Files.isDirectory(dir)) return List.of();
        try (var s = Files.list(dir)) {
            return s.filter(f -> f.getFileName().toString().matches("[\\w-]+\\.(png|jpg|gif)")).sorted(Comparator.comparing(f -> f.getFileName().toString())).toList();
        } catch (IOException e) { return List.of(); }
    }

    Path file(UUID player, String fileName) { return root.resolve(player.toString()).resolve(fileName); }

    static String name(Path file) { String n = file.getFileName().toString(); return n.substring(0, n.lastIndexOf('.')); }

    static URI checkLink(String link) throws Problem { return Web.check(link, HOSTS, "Use a picture link from Discord, Imgur, ImgBB, Tenor or Giphy."); }

    /** Downloads and saves a picture. Call on the worker thread. */
    void add(UUID player, String name, URI link) throws Problem {
        if (of(player).size() >= LIMIT) throw new Problem("Your printer is full (" + LIMIT + " pictures). Delete one first.");
        byte[] data = Web.get(link, MAX_BYTES, "picture");
        save(player, name, data);
    }

    void save(UUID player, String name, byte[] data) throws Problem {
        if (data.length > MAX_BYTES) throw new Problem("That picture is too big (10 MB max).");
        String type = type(data);
        try {
            Path dir = Files.createDirectories(root.resolve(player.toString()));
            Set<String> used = new HashSet<>();
            for (Path f : of(player)) used.add(name(f).toLowerCase(Locale.ROOT));
            String free = name;
            for (int i = 2; used.contains(free.toLowerCase(Locale.ROOT)); i++) free = name + "_" + i;
            Files.write(dir.resolve(free + "." + type), data);
        } catch (IOException e) { throw new Problem("The server could not save that picture."); }
    }

    /** Reads only the header first, so a tiny file cannot unpack into a giant picture. */
    private static String type(byte[] data) throws Problem {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new Problem("That is not a PNG, JPG or GIF picture.");
            ImageReader r = readers.next();
            try {
                r.setInput(in);
                String type = switch (r.getFormatName().toLowerCase(Locale.ROOT)) {
                    case "png" -> "png"; case "jpeg", "jpg" -> "jpg"; case "gif" -> "gif";
                    default -> throw new Problem("That is not a PNG, JPG or GIF picture.");
                };
                if ((long) r.getWidth(0) * r.getHeight(0) > 25_000_000L) throw new Problem("That picture has too many pixels.");
                return type;
            } finally { r.dispose(); }
        } catch (IOException e) { throw new Problem("That picture is broken."); }
    }

    /** What the admin list needs to know about pictures. */
    Shelf.Kind kind() {
        return new Shelf.Kind() {
            @Override public void removed(String id) { previews.remove(root.resolve(id)); }
            @Override public int room(String folder) { return LIMIT; }
        };
    }

    /** Small versions for Discord, as text, by file and date because a new picture can get an old name. The oldest is forgotten. */
    private final Map<String, String> small = Collections.synchronizedMap(new LinkedHashMap<>() { @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 30; } });
    private final Set<String> shrinking = ConcurrentHashMap.newKeySet();
    static final int PART = 3000;   // an answer to the bot can have 4096 letters

    /** One part of the small version: "PART <number> <parts> <text>". WAIT while it is being made. */
    String part(String id, int n) {
        if (!id.matches("[0-9a-f-]{36}/[\\w-]+\\.(png|jpg|gif)") || !Files.isRegularFile(root.resolve(id))) return "FAIL That picture is not there any more.";
        Path file = root.resolve(id);
        String key = id + " " + file.toFile().lastModified(), text = small.get(key);
        if (text == null) {
            if (shrinking.add(key)) worker.execute(() -> {
                String t = "";
                try { t = Base64.getEncoder().encodeToString(jpeg(readSmall(file))); }
                catch (IOException | RuntimeException e) { /* shown without a picture */ }
                finally { small.put(key, t); shrinking.remove(key); }
            });
            return "WAIT";
        }
        int parts = (text.length() + PART - 1) / PART;
        if (parts == 0) return "FAIL That picture has no preview.";
        if (n < 0 || n >= parts) return "FAIL There is no such part.";
        return "PART " + n + " " + parts + " " + text.substring(n * PART, Math.min(text.length(), (n + 1) * PART));
    }

    /** Skips dots of a big picture while reading, so it never has to fit into the memory as a whole. */
    static BufferedImage readSmall(Path file) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IOException("not a picture");
            ImageReader r = readers.next();
            try {
                r.setInput(in, true, true);
                ImageReadParam how = r.getDefaultReadParam();
                int skip = Math.max(1, Math.max(r.getWidth(0), r.getHeight(0)) / 640);
                // A very long and thin picture must keep at least one dot.
                how.setSourceSubsampling(Math.min(skip, r.getWidth(0)), Math.min(skip, r.getHeight(0)), 0, 0);
                return r.read(0, how);
            } finally { r.dispose(); }
        }
    }

    /** At most 160 dots wide or high. */
    static byte[] jpeg(BufferedImage src) throws IOException {
        double k = Math.min(1, 160.0 / Math.max(src.getWidth(), src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * k)), h = Math.max(1, (int) Math.round(src.getHeight() * k));
        while (true) {
            int nw = Math.max(w, src.getWidth() / 2), nh = Math.max(h, src.getHeight() / 2);
            BufferedImage out = new BufferedImage(nw, nh, BufferedImage.TYPE_INT_RGB);
            var g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, nw, nh);
            g.drawImage(src, 0, 0, nw, nh, null);
            g.dispose();
            src = out;
            if (nw == w && nh == h) break;
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(src, "jpg", b);
        return b.toByteArray();
    }

    void delete(Path file) {
        previews.remove(file);
        try { Files.deleteIfExists(file); } catch (IOException ignored) { }
    }

    /** Returns the preview, or null and calls ready (on the worker thread) once it has loaded. */
    int[] preview(Path file, Runnable ready) {
        int[] dots = previews.get(file);
        if (dots != null || !loading.add(file)) return dots;
        worker.execute(() -> {
            try { previews.put(file, shrink(ImageIO.read(file.toFile()))); ready.run(); }
            catch (IOException | RuntimeException e) { /* shown without a preview */ }
            finally { loading.remove(file); }
        });
        return null;
    }

    static int[] shrink(BufferedImage image) {
        int n = PrinterScreen.DOTS;
        BufferedImage src = image;
        // Halving step by step keeps the small version smooth.
        while (true) {
            int w = Math.max(n, src.getWidth() / 2), h = Math.max(n, src.getHeight() / 2);
            boolean last = w == n && h == n;
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            var g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(java.awt.Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            src = out;
            if (last) break;
        }
        int[] dots = src.getRGB(0, 0, n, n, null, 0, n);
        for (int i = 0; i < dots.length; i++) dots[i] = dots[i] & 0xF8F8F8 | 0x040404;
        return dots;
    }
}
