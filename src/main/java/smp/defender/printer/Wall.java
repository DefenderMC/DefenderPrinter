package smp.defender.printer;

import smp.defender.common.Keys;
import io.papermc.paper.event.player.PlayerItemFrameChangeEvent;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.hanging.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.*;
import org.bukkit.util.Vector;

/**
 * Pictures on walls: one item for the whole picture, invisible item frames with the maps in them on the wall.
 * The game itself looks after every frame (is the wall still there?), so nothing here runs while pictures just hang.
 */
final class Wall implements Listener {
    /** The maps, made by ImageFrame. */
    interface Maps {
        /** The map of one part, or null when the picture is gone. */
        ItemStack part(int image, int col, int row);
        boolean isPicture(ItemStack map);
    }

    static final String ADMIN = "defender.printer";
    private static final Color GOLD = Color.fromRGB(0xFFC83C), RED = Color.fromRGB(0xE8402C);
    private static final PersistentDataType<String, String> TEXT = PersistentDataType.STRING;

    private final JavaPlugin plugin;
    private final Maps maps;
    private final NamespacedKey print = Keys.of("picture"), part = Keys.of("picture_part"), plain = Keys.of("picture_no_wood"), goneKey = Keys.of("pictures_gone");
    private final Map<UUID, String> holding = new HashMap<>();
    private BukkitTask outline;
    private int turn;

    Wall(JavaPlugin plugin, Maps maps) {
        this.plugin = plugin;
        this.maps = maps;
        // ImageFrame reads its pictures after the start, in the background, so frames that are already loaded are looked at again.
        for (int wait : new int[]{1, 100, 600}) plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            for (World w : plugin.getServer().getWorlds()) loaded(w, w.getEntitiesByClass(ItemFrame.class));
        }, wait);
    }

    // ---- the item

    /** A painting underneath: it looks right without a texture pack, and nothing can be crafted from it. */
    ItemStack item(Hung.Print p) {
        ItemStack i = new ItemStack(Material.PAINTING);
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(print, TEXT, p.save());
        m.itemName(Component.text("Picture: " + p.name(), NamedTextColor.AQUA));
        m.lore(List.of(line(p.size() + "x" + p.size() + " blocks"), line("Right-click a wall, floor or ceiling to hang it"), line("The middle goes where you look"), line("Punch it to take it down again")));
        i.setItemMeta(m);
        return i;
    }

    private static Component line(String s) { return Component.text(s, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false); }

    Hung.Print read(ItemStack i) {
        return i == null || i.getType() != Material.PAINTING || !i.hasItemMeta() ? null : Hung.Print.load(i.getItemMeta().getPersistentDataContainer().get(print, TEXT));
    }

    static void give(Player p, ItemStack i, Location rest) {
        for (ItemStack left : p.getInventory().addItem(i).values()) rest.getWorld().dropItem(rest, left);
    }

    private static void say(Player p, String s, NamedTextColor c) { p.sendActionBar(Component.text(s, c)); }

    // ---- the outline while it is in the hand

    private Hung.Print held(Player p) {
        Hung.Print main = read(p.getInventory().getItemInMainHand());
        return main != null ? main : read(p.getInventory().getItemInOffHand());
    }

    /** The only task, and it only runs while somebody holds a picture. */
    void check(Player p) {
        if (holding.containsKey(p.getUniqueId()) || !p.isOnline() || held(p) == null) return;
        holding.put(p.getUniqueId(), "");
        if (outline == null) outline = plugin.getServer().getScheduler().runTaskTimer(plugin, this::outline, 0, 5);
    }

    private void outline() {
        turn++;
        holding.entrySet().removeIf(e -> {
            Player p = plugin.getServer().getPlayer(e.getKey());
            Hung.Print what = p == null ? null : held(p);
            if (what == null) return true;
            e.setValue(outline(p, what, e.getValue()));
            return false;
        });
        if (holding.isEmpty()) { outline.cancel(); outline = null; }
    }

    /** @return the text over the hotbar */
    private String outline(Player p, Hung.Print what, String before) {
        RayTraceResult r = p.rayTraceBlocks(4.5);
        if (r == null || r.getHitBlock() == null || r.getHitBlockFace() == null) return "";
        Spot.Fit fit = Spot.find(r.getHitBlock(), r.getHitBlockFace(), p.getFacing(), r.getHitPosition(), what.size());
        boolean ok = fit.problem() == null;
        var dust = new Particle.DustOptions(ok ? GOLD : RED, 0.7f);
        // At most 20 dots, one at every block (at every half block when it is small).
        int size = what.size(), steps = size < 3 ? size * 2 : size;
        for (int i = 0; i < steps * 4; i++) {
            double go = (double) (i % steps) * size / steps;
            Vector v = switch (i / steps) { case 0 -> fit.spot().point(go, 0, 0.1); case 1 -> fit.spot().point(size, go, 0.1); case 2 -> fit.spot().point(size - go, size, 0.1); default -> fit.spot().point(0, size - go, 0.1); };
            p.spawnParticle(Particle.DUST, v.getX(), v.getY(), v.getZ(), 1, 0, 0, 0, 0, dust);
        }
        String text = ok ? "Right-click to hang it" : fit.problem() + " (it needs " + size + "x" + size + ")";
        if (!text.equals(before) || turn % 8 == 0) say(p, text, ok ? NamedTextColor.GOLD : NamedTextColor.RED);
        return text;
    }

    @EventHandler public void onHold(PlayerItemHeldEvent e) { soon(1, () -> check(e.getPlayer())); }
    @EventHandler public void onQuit(PlayerQuitEvent e) { holding.remove(e.getPlayer().getUniqueId()); }

    private void soon(int ticks, Runnable r) { if (plugin.isEnabled()) plugin.getServer().getScheduler().runTaskLater(plugin, r, ticks); }

    // ---- hanging it up

    @EventHandler(priority = EventPriority.HIGHEST) public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Hung.Print what = read(e.getItem());
        if (what == null || e.useItemInHand() == Event.Result.DENY) return;
        // Whatever happens, it must never become a normal painting.
        e.setUseItemInHand(Event.Result.DENY);
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (p.getGameMode() == GameMode.ADVENTURE || p.getGameMode() == GameMode.SPECTATOR) return;
        if (b.getType().isInteractable() && !p.isSneaking()) { say(p, "Sneak and right-click to hang it on this block", NamedTextColor.GOLD); return; }
        e.setCancelled(true);
        Location hit = e.getInteractionPoint();
        String problem = hang(p, e.getHand(), what, b, e.getBlockFace(), hit == null ? b.getLocation().add(0.5, 0.5, 0.5).toVector() : hit.toVector());
        if (problem == null) return;
        say(p, problem, NamedTextColor.RED);
        p.updateInventory();
    }

    @EventHandler(priority = EventPriority.LOWEST) public void onPainting(HangingPlaceEvent e) {
        if (e.getEntity() instanceof Painting && read(e.getItemStack()) != null) e.setCancelled(true);
    }

    /** @return the problem, or null when it hangs. All parts or none. */
    private String hang(Player p, EquipmentSlot hand, Hung.Print what, Block clicked, BlockFace face, Vector point) {
        Spot.Fit fit = Spot.find(clicked, face, p.getFacing(), point, what.size());
        if (fit.problem() != null) return fit.problem() + " (it needs " + what.size() + "x" + what.size() + ")";
        Spot s = fit.spot();
        World w = clicked.getWorld();
        UUID id = UUID.randomUUID();
        List<ItemFrame> made = new ArrayList<>();
        String problem = null;
        try {
            for (int row = 0; row < s.size && problem == null; row++) for (int col = 0; col < s.size && problem == null; col++) {
                ItemStack map = maps.part(what.image(), col, row);
                if (map == null) { problem = "This picture was deleted"; break; }
                int[] c = s.cell(col, row);
                String data = new Hung(id, p.getUniqueId(), p.getName(), what, s.up, col, row).save();
                ItemFrame f = w.spawn(new Location(w, c[0] + 0.5, c[1] + 0.5, c[2] + 0.5), ItemFrame.class, x -> {
                    x.getPersistentDataContainer().set(part, TEXT, data);
                    x.setFacingDirection(face, true);
                    x.setVisible(false);
                    x.setItemDropChance(0);
                    x.setRotation(Rotation.values()[s.turns()]);
                    x.setItem(map, false);
                });
                made.add(f);
                // Other plugins may say no here, and ImageFrame needs it to move GIFs.
                HangingPlaceEvent place = new HangingPlaceEvent(f, p, w.getBlockAt(c[0] - face.getModX(), c[1] - face.getModY(), c[2] - face.getModZ()), face, hand, p.getInventory().getItem(hand));
                plugin.getServer().getPluginManager().callEvent(place);
                if (place.isCancelled() || !f.isValid()) problem = "You cannot hang it here";
            }
        } catch (RuntimeException e) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Hanging a picture failed", e);
            problem = "That did not work here";
        }
        ItemStack now = p.getInventory().getItem(hand);
        if (problem == null && !what.equals(read(now))) problem = "Hold the picture in your hand";
        if (problem != null) { made.forEach(Entity::remove); return problem; }
        // Also in creative mode: there is always exactly one.
        ItemStack left = now.clone();
        left.setAmount(now.getAmount() - 1);
        p.getInventory().setItem(hand, now.getAmount() > 1 ? left : null);
        w.playSound(s.point(s.size / 2.0, s.size / 2.0, 0).toLocation(w), "minecraft:entity.painting.place", SoundCategory.BLOCKS, 1, 1);
        return null;
    }

    // ---- taking it down

    Hung hung(Entity e) { return e instanceof ItemFrame ? Hung.load(e.getPersistentDataContainer().get(part, TEXT)) : null; }

    /** Every part goes, and there is one item for all of them: to this player, or on the ground when null. */
    private void takeDown(ItemFrame f, Hung h, Player to) {
        if (f.isDead()) return;   // the picture went with another part, in this same moment
        World w = f.getWorld();
        Location at = f.getLocation();
        Spot s = Spot.of(at.getBlock(), f.getFacing(), h.up(), h.print().size(), h.col(), h.row());
        boolean again = gone(w).containsKey(h.id());
        for (Entity e : w.getNearbyEntities(s.box(), e -> hung(e) instanceof Hung o && o.id().equals(h.id()))) e.remove();
        f.remove();
        if (again) return;
        Set<Long> away = new TreeSet<>();
        for (int c = 0; c < s.size; c++) for (int r = 0; r < s.size; r++) {
            int[] p = s.cell(c, r);
            if (!Spot.loaded(w, p[0], p[2])) away.add(Chunk.getChunkKey(p[0] >> 4, p[2] >> 4));
        }
        if (!away.isEmpty()) { gone(w).put(h.id(), away); saveGone(w); }
        if (to != null) give(to, item(h.print()), at); else w.dropItem(at, item(h.print()));
        w.playSound(at, "minecraft:entity.painting.break", SoundCategory.BLOCKS, 1, 1);
    }

    private void punch(ItemFrame f, Hung h, Player p) {
        if (p.getUniqueId().equals(h.owner()) || p.hasPermission(ADMIN)) takeDown(f, h, p);
        else say(p, "This picture belongs to " + h.ownerName(), NamedTextColor.RED);
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof ItemFrame f)) return;
        Hung h = hung(f);
        if (h == null) { tidySoon(f); return; }
        boolean forbidden = e.isCancelled();
        e.setCancelled(true);
        if (!forbidden && e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Player p) punch(f, h, p);
    }

    /** The game found out that the wall is gone or that something was put into the picture. */
    @EventHandler(priority = EventPriority.HIGHEST) public void onBreak(HangingBreakEvent e) {
        if (!(e.getEntity() instanceof ItemFrame f)) return;
        Hung h = hung(f);
        if (h == null) return;
        boolean forbidden = e.isCancelled();
        e.setCancelled(true);
        if (forbidden) return;
        if (e instanceof HangingBreakByEntityEvent by && by.getRemover() instanceof Player p) punch(f, h, p);
        else if (e.getCause() != HangingBreakEvent.RemoveCause.EXPLOSION && e.getCause() != HangingBreakEvent.RemoveCause.ENTITY) takeDown(f, h, null);
    }

    /** No turning, and nothing goes in or out. */
    @EventHandler(priority = EventPriority.LOWEST) public void onClick(PlayerInteractEntityEvent e) { if (hung(e.getRightClicked()) != null) e.setCancelled(true); }
    @EventHandler(priority = EventPriority.HIGHEST) public void onChange(PlayerItemFrameChangeEvent e) { if (hung(e.getItemFrame()) != null) e.setCancelled(true); }

    // ---- pictures that were taken down while a part of them was not loaded

    /** For every world: which pictures are gone, and in which chunks parts of them may still hang. Almost always empty. Saved in the world. */
    private final Map<UUID, Map<UUID, Set<Long>>> gone = new HashMap<>();

    private Map<UUID, Set<Long>> gone(World w) {
        return gone.computeIfAbsent(w.getUID(), k -> {
            Map<UUID, Set<Long>> m = new HashMap<>();
            String all = w.getPersistentDataContainer().get(goneKey, TEXT);
            if (all != null) for (String s : all.split("\n")) {
                String[] a = s.split(" ");
                Set<Long> chunks = new TreeSet<>();
                for (int i = 1; i < a.length; i++) chunks.add(Long.parseLong(a[i]));
                if (!chunks.isEmpty()) m.put(UUID.fromString(a[0]), chunks);
            }
            return m;
        });
    }

    private void saveGone(World w) {
        StringJoiner all = new StringJoiner("\n");
        gone(w).forEach((id, chunks) -> { StringJoiner s = new StringJoiner(" ").add(id.toString()); chunks.forEach(c -> s.add("" + c)); all.add(s.toString()); });
        if (all.length() == 0) w.getPersistentDataContainer().remove(goneKey); else w.getPersistentDataContainer().set(goneKey, TEXT, all.toString());
    }

    @EventHandler public void onLoad(EntitiesLoadEvent e) {
        loaded(e.getWorld(), e.getEntities());
        Map<UUID, Set<Long>> m = gone(e.getWorld());
        if (m.isEmpty()) return;
        long key = Chunk.getChunkKey(e.getChunk().getX(), e.getChunk().getZ());
        boolean changed = false;
        for (Set<Long> chunks : m.values()) changed |= chunks.remove(key);
        if (!changed) return;
        m.values().removeIf(Set::isEmpty);
        saveGone(e.getWorld());
    }

    private void loaded(World w, Collection<? extends Entity> all) {
        for (Entity e : all) {
            if (!(e instanceof ItemFrame f)) continue;
            Hung h = hung(f);
            if (h == null) tidy(f); else if (gone(w).containsKey(h.id())) f.remove();
        }
    }

    // ---- maps in normal item frames, from before and from old maps in chests

    /** With a picture in it the wood is hidden. When the picture is out, the wood comes back, but only if it was hidden here. */
    private void tidy(ItemFrame f) {
        if (f.isDead() || hung(f) != null) return;
        ItemStack i = f.getItem();
        boolean map = i.getType() == Material.FILLED_MAP, hidden = f.getPersistentDataContainer().has(plain, PersistentDataType.BYTE);
        if (!hidden && map && f.isVisible() && maps.isPicture(i)) {
            f.setVisible(false);
            f.getPersistentDataContainer().set(plain, PersistentDataType.BYTE, (byte) 1);
        } else if (hidden && !map) {
            f.setVisible(true);
            f.getPersistentDataContainer().remove(plain);
        }
    }

    /** After a click or a punch. ImageFrame fills or empties up to 5x5 frames at once, so the ones around are looked at too. */
    private void tidySoon(ItemFrame f) {
        soon(2, () -> {
            for (Entity e : f.getWorld().getNearbyEntities(f.getLocation(), 5, 5, 5, e -> e instanceof ItemFrame)) tidy((ItemFrame) e);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onFill(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof ItemFrame f && hung(f) == null) tidySoon(f);
    }
}
