package smp.defender.printer;

import smp.defender.common.*;
import smp.defender.common.Shelf;   // there is a block with that name too
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A printer block: a jukebox underneath, covered by the printer model from the pack. */
final class Printer implements Listener {
    private static final class Holder implements ScreenHolder {
        final Block block; final PrinterScreen.State state; Inventory inv;
        Holder(Block block, PrinterScreen.State state) { this.block = block; this.state = state; }
        @Override public Inventory getInventory() { return inv; }
    }
    private static final class Choice { int index, size = 1; boolean sure; String note; }

    static final int PAPER_MAX = 64, INK_MAX = 10;
    private static final PersistentDataType<Integer, Integer> INT = PersistentDataType.INTEGER;

    private final DefenderPrinter plugin;
    private final Screens screens;
    private final Pictures pictures;
    private final Shelf shelf;
    private final Wall wall;
    private final PrinterScreen screen = new PrinterScreen();
    private final NamespacedKey key, model = new NamespacedKey("stalin", "printer"), sheet = new NamespacedKey("stalin", "printer_sheet");
    private final Map<UUID, Choice> choices = new HashMap<>();
    private final NamespacedKey paperKey, inkKey, jobKey, pageKey, cartridgeKey;
    private final Set<Location> collecting = new HashSet<>();

    Printer(DefenderPrinter plugin, Screens screens, Wall wall) {
        this.plugin = plugin;
        this.wall = wall;
        this.screens = screens;
        key = Keys.of("printer");
        paperKey = Keys.of("paper");
        inkKey = Keys.of("ink");
        jobKey = Keys.of("job");
        pageKey = Keys.of("page");
        cartridgeKey = Keys.of("ink_cartridge");
        pictures = new Pictures(plugin.getDataFolder());
        shelf = ShelfPost.open(plugin, "pictures", "picture", "png|jpg|gif", pictures.kind());
        ShapedRecipe recipe = new ShapedRecipe(key, item());
        recipe.shape("IGI", "RDR", "III");
        recipe.setIngredient('I', Material.IRON_INGOT);
        recipe.setIngredient('G', Material.GLASS);
        recipe.setIngredient('R', Material.REDSTONE);
        recipe.setIngredient('D', Material.DISPENSER);
        plugin.getServer().addRecipe(recipe);
        ShapedRecipe ink = new ShapedRecipe(cartridgeKey, cartridge());
        ink.shape("NCN", "MSY", "NNN");
        ink.setIngredient('N', Material.IRON_NUGGET);
        ink.setIngredient('C', Material.CYAN_DYE);
        ink.setIngredient('M', Material.MAGENTA_DYE);
        ink.setIngredient('S', Material.INK_SAC);
        ink.setIngredient('Y', Material.YELLOW_DYE);
        plugin.getServer().addRecipe(ink);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::refresh, 20, 20);
        for (World w : plugin.getServer().getWorlds()) w.getEntitiesByClass(ItemDisplay.class).forEach(this::removeIfLost);
    }

    void close() { pictures.worker.shutdownNow(); }

    ItemStack cartridge() {
        ItemStack i = new ItemStack(Material.ECHO_SHARD);
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(cartridgeKey, PersistentDataType.BYTE, (byte) 1);
        m.setItemModel(new NamespacedKey("stalin", "printer_ink"));
        m.itemName(Component.text("Ink Cartridge", NamedTextColor.LIGHT_PURPLE));
        m.lore(List.of(Component.text("Good for " + INK_MAX + " prints", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        i.setItemMeta(m);
        return i;
    }

    private boolean isCartridge(ItemStack i) {
        return i != null && i.getType() == Material.ECHO_SHARD && i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(cartridgeKey, PersistentDataType.BYTE);
    }

    ItemStack item() { return item(0); }

    /** A printer that was picked up keeps its ink. */
    private ItemStack item(int ink) {
        ItemStack i = new ItemStack(Material.JUKEBOX);
        ItemMeta m = i.getItemMeta();
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        m.setItemModel(model);
        m.itemName(Component.text("Printer", NamedTextColor.AQUA));
        List<Component> lore = new ArrayList<>(List.of(Component.text("Place it and right-click to print pictures", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        if (ink > 0) {
            m.getPersistentDataContainer().set(inkKey, INT, ink);
            lore.add(Component.text("Ink: " + ink + "/" + INK_MAX, NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false));
        }
        m.lore(lore);
        i.setItemMeta(m);
        return i;
    }

    private void later(Runnable r) { if (plugin.isEnabled()) plugin.getServer().getScheduler().runTask(plugin, r); }

    // ---- the block

    private boolean isPrinter(Block b) {
        return b.getType() == Material.JUKEBOX && b.getState(false) instanceof TileState t && t.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private boolean isCover(Entity e) { return e instanceof ItemDisplay && e.getPersistentDataContainer().has(key, PersistentDataType.BYTE); }

    private boolean isPage(Entity e) { return e instanceof ItemDisplay && e.getPersistentDataContainer().has(pageKey, PersistentDataType.BYTE); }

    private int stored(Block b, NamespacedKey what) {
        return b.getState(false) instanceof TileState t ? t.getPersistentDataContainer().getOrDefault(what, INT, 0) : 0;
    }

    private PrintJob job(Block b) {
        return b.getState(false) instanceof TileState t ? PrintJob.load(t.getPersistentDataContainer().get(jobKey, PersistentDataType.STRING)) : null;
    }

    private void store(Block b, int paper, int ink, PrintJob job) {
        if (!(b.getState() instanceof TileState t)) return;
        var data = t.getPersistentDataContainer();
        data.set(paperKey, INT, paper);
        data.set(inkKey, INT, ink);
        if (job == null) data.remove(jobKey); else data.set(jobKey, PersistentDataType.STRING, job.save());
        t.update();
    }

    private void removeIfLost(Entity e) {
        if (!isCover(e) && !isPage(e)) return;
        Block b = e.getLocation().getBlock().getRelative(BlockFace.DOWN);
        if (!isPrinter(b) || isPage(e) && job(b) == null) e.remove();
    }

    private void removePage(Block b) {
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.5, 0.5), 0.3, 0.3, 0.3, this::isPage)) e.remove();
    }

    private void removeCover(Block b) {
        removePage(b);
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.5, 0.5), 0.3, 0.3, 0.3, this::isCover)) e.remove();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void onPlace(BlockPlaceEvent e) {
        ItemStack item = e.getItemInHand();
        if (item.getType() != Material.JUKEBOX || !item.hasItemMeta() || !item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE)) return;
        Block b = e.getBlockPlaced();
        int ink = item.getItemMeta().getPersistentDataContainer().getOrDefault(inkKey, INT, 0);
        float yaw = b.getLocation().setDirection(e.getPlayer().getFacing().getOppositeFace().getDirection()).getYaw();
        later(() -> {
            if (!(b.getType() == Material.JUKEBOX && b.getState() instanceof TileState t)) return;
            t.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            t.getPersistentDataContainer().set(inkKey, INT, ink);
            t.update();
            removeCover(b);
            // It stands in the block above and is moved down, because inside the block it would be drawn black.
            b.getWorld().spawn(b.getLocation().add(0.5, 1.5, 0.5), ItemDisplay.class, d -> {
                d.setItemStack(item());
                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                d.setRotation(yaw, 0);
                d.setTransformation(new Transformation(new Vector3f(0, -1, 0), new Quaternionf(), new Vector3f(1.01f), new Quaternionf()));
                d.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            });
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        if (!isPrinter(b)) return;
        e.setDropItems(false);
        removeCover(b);
        // A page nobody collected turns back into its paper and ink.
        PrintJob job = job(b);
        int paper = stored(b, paperKey) + (job == null ? 0 : job.size() * job.size()), ink = stored(b, inkKey) + (job == null ? 0 : 1);
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) b.getWorld().dropItemNaturally(at, item(Math.min(ink, INK_MAX)));
        for (; paper > 0; paper -= 64) b.getWorld().dropItemNaturally(at, new ItemStack(Material.PAPER, Math.min(paper, 64)));
    }

    @EventHandler public void onExplode(EntityExplodeEvent e) { e.blockList().removeIf(this::isPrinter); }
    @EventHandler public void onExplode(BlockExplodeEvent e) { e.blockList().removeIf(this::isPrinter); }
    @EventHandler public void onLoad(EntitiesLoadEvent e) { e.getEntities().forEach(this::removeIfLost); }
    @EventHandler public void onJoin(PlayerJoinEvent e) { e.getPlayer().discoverRecipe(key); e.getPlayer().discoverRecipe(cartridgeKey); }

    /** The cartridge is an echo shard underneath, so it must not work as one. */
    @EventHandler public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack i : e.getInventory().getMatrix()) if (isCartridge(i)) { e.getInventory().setResult(null); return; }
    }
    @EventHandler public void onQuit(PlayerQuitEvent e) { choices.remove(e.getPlayer().getUniqueId()); }

    @EventHandler(ignoreCancelled = true) public void onHopper(InventoryMoveItemEvent e) {
        if (e.getDestination().getHolder(false) instanceof Jukebox j && isPrinter(j.getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST) public void onUse(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || b == null || !isPrinter(b)) return;
        if (e.getPlayer().isSneaking() && e.getItem() != null) { e.setUseInteractedBlock(Event.Result.DENY); return; }
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Choice c = choices.computeIfAbsent(e.getPlayer().getUniqueId(), k -> new Choice());
        c.note = null;
        c.sure = false;
        later(() -> open(e.getPlayer(), b));
    }

    // ---- the screen

    private void open(Player p, Block b) {
        if (!p.isOnline() || !isPrinter(b)) return;
        Holder h = new Holder(b, state(p, b));
        h.inv = plugin.getServer().createInventory(h, 54, screen.draw(h.state));
        screens.show(p, h.inv);
    }

    private PrinterScreen.State state(Player p, Block b) {
        Choice c = choices.computeIfAbsent(p.getUniqueId(), k -> new Choice());
        List<Path> mine = pictures.of(p.getUniqueId());
        c.index = mine.isEmpty() ? 0 : Math.floorMod(c.index, mine.size());
        Path file = mine.isEmpty() ? null : mine.get(c.index);
        int[] dots = file == null ? null : pictures.preview(file, () -> later(() -> { if (current(p) instanceof Holder h) open(p, h.block); }));
        long now = System.currentTimeMillis();
        PrintJob job = job(b);
        var tray = job == null ? PrinterScreen.Tray.EMPTY : !job.done(now) ? PrinterScreen.Tray.PRINTING
            : job.owner().equals(p.getUniqueId()) ? PrinterScreen.Tray.READY : PrinterScreen.Tray.OTHER;
        boolean busy = tray == PrinterScreen.Tray.PRINTING;
        return new PrinterScreen.State(file == null ? null : Pictures.name(file), p.getName(), c.index, mine.size(), c.size, c.sure, dots,
            stored(b, paperKey), stored(b, inkKey), tray, busy ? job.percent(now) : 0, busy ? job.left(now) : 0, job == null ? null : job.ownerName(), c.note);
    }

    /** Once a second: moves the loading bar, shows what other players did to the same printer, and sees who holds a picture. */
    private void refresh() {
        for (Player p : plugin.getServer().getOnlinePlayers()) {
            wall.check(p);
            if (!(current(p) instanceof Holder h)) continue;
            if (!isPrinter(h.block)) p.closeInventory();
            else if (!state(p, h.block).equals(h.state)) open(p, h.block);
        }
    }

    private InventoryHolder current(Player p) { return p.getOpenInventory().getTopInventory().getHolder(false); }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder(false) instanceof Holder h)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 27 || slot >= 81 || e.getClick() == ClickType.DOUBLE_CLICK || !(e.getWhoClicked() instanceof Player p)) return;
        later(() -> press(p, h.block, slot / 9 - 3, slot % 9));
    }

    private void press(Player p, Block b, int row, int col) {
        if (!p.isOnline() || !isPrinter(b)) return;
        Choice c = choices.computeIfAbsent(p.getUniqueId(), k -> new Choice());
        List<Path> mine = pictures.of(p.getUniqueId());
        boolean wasSure = c.sure;
        if (row == 0 && col >= 3 && col <= 5 || row >= 3 && row < 5 && col < 6) return;
        c.sure = false;
        c.note = null;
        Screens.click(p);
        if (row == 0) c.index += col < 3 ? -1 : 1;
        else if (row == 1 && col < 5) c.size = col + 1;
        else if (row == 1) { askLink(p, b, "Paste a picture link", false, "", ""); return; }
        else if (row == 3) c.note = addPaper(p, b);
        else if (row == 4) c.note = addInk(p, b);
        else if (row == 5) { if (collect(p, b, c)) return; }
        else if (!mine.isEmpty()) {
            Path file = mine.get(Math.floorMod(c.index, mine.size()));
            if (col < 6) c.note = print(p, b, file, c.size);
            else if (wasSure) pictures.delete(file); else c.sure = true;
        }
        open(p, b);
    }

    private void askLink(Player p, Block b, String message, boolean bad, String name, String link) {
        var once = ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build();
        ActionButton add = ActionButton.builder(Component.text("Add")).width(100).action(DialogAction.customClick((view, who) -> {
            String n = Objects.requireNonNullElse(view.getText("name"), ""), l = Objects.requireNonNullElse(view.getText("link"), "");
            if (who instanceof Player q) later(() -> addFromScreen(q, b, n, l));
        }, once)).build();
        ActionButton cancel = ActionButton.builder(Component.text("Cancel")).width(100).action(DialogAction.customClick((view, who) -> {
            if (who instanceof Player q) later(() -> open(q, b));
        }, once)).build();
        Dialog dialog = Dialog.create(f -> f.empty()
            .base(DialogBase.builder(Component.text("Add a picture", NamedTextColor.AQUA)).canCloseWithEscape(true)
                .body(List.of(DialogBody.plainMessage(Component.text(message, bad ? NamedTextColor.RED : NamedTextColor.WHITE))))
                .inputs(List.of(DialogInput.text("name", Component.text("Name")).maxLength(16).width(250).initial(name).build(),
                    DialogInput.text("link", Component.text("Picture link")).maxLength(1000).width(250).initial(link).build())).build())
            .type(DialogType.confirmation(add, cancel)));
        p.closeInventory();
        p.showDialog(dialog);
    }

    private void addFromScreen(Player p, Block b, String rawName, String link) {
        String name = Web.cleanName(rawName);
        URI uri;
        try {
            if (name.isEmpty()) throw new Problem("Give the picture a name (letters and numbers).");
            uri = Pictures.checkLink(link);
        } catch (Problem e) { askLink(p, b, e.getMessage(), true, name, link.length() > 1000 ? "" : link); return; }
        p.sendActionBar(Component.text("Downloading " + name + "...", NamedTextColor.AQUA));
        add(p.getUniqueId(), name, uri, problem -> {
            if (!p.isOnline()) return;
            if (problem != null) { askLink(p, b, problem, true, name, link); return; }
            select(p.getUniqueId(), name);
            open(p, b);
        });
    }

    /** Runs done on the main thread with the problem, or null when it worked. */
    private void add(UUID owner, String name, URI uri, java.util.function.Consumer<String> done) {
        pictures.worker.execute(() -> {
            String problem = null;
            try { pictures.add(owner, name, uri); }
            catch (Problem e) { problem = e.getMessage(); }
            catch (RuntimeException e) { problem = "Something went wrong with that picture."; plugin.getLogger().warning("Picture failed: " + e); }
            String result = problem;
            later(() -> done.accept(result));
        });
    }

    private void select(UUID player, String name) {
        List<Path> mine = pictures.of(player);
        for (int i = 0; i < mine.size(); i++) if (Pictures.name(mine.get(i)).startsWith(name)) choices.computeIfAbsent(player, k -> new Choice()).index = i;
    }

    // ---- printing

    /** Only plain items, so a walkie-talkie (which is made of paper) is never used up. */
    private static int count(Player p, Material m) {
        int n = 0;
        for (ItemStack i : p.getInventory().getStorageContents()) if (i != null && i.getType() == m && !i.hasItemMeta()) n += i.getAmount();
        return n;
    }

    private static void take(Player p, Material m, int n) {
        ItemStack[] all = p.getInventory().getStorageContents();
        for (int s = 0; s < all.length && n > 0; s++) {
            ItemStack i = all[s];
            if (i == null || i.getType() != m || i.hasItemMeta()) continue;
            int used = Math.min(n, i.getAmount());
            n -= used;
            if (used == i.getAmount()) all[s] = null; else i.setAmount(i.getAmount() - used);
        }
        p.getInventory().setStorageContents(all);
    }

    /** These return a short note for the screen when it did not work, or null. */
    private String addPaper(Player p, Block b) {
        int have = stored(b, paperKey), room = PAPER_MAX - have;
        if (room <= 0) return "Paper is full";
        int n = p.getGameMode() == GameMode.CREATIVE ? room : Math.min(room, count(p, Material.PAPER));
        if (n == 0) return "No paper on you";
        if (p.getGameMode() != GameMode.CREATIVE) take(p, Material.PAPER, n);
        store(b, have + n, stored(b, inkKey), job(b));
        b.getWorld().playSound(b.getLocation(), "minecraft:item.book.page_turn", SoundCategory.BLOCKS, 1, 0.8f);
        return null;
    }

    private String addInk(Player p, Block b) {
        if (stored(b, inkKey) > 0) return "Use up the ink";
        if (p.getGameMode() != GameMode.CREATIVE) {
            ItemStack[] all = p.getInventory().getStorageContents();
            int s = 0;
            while (s < all.length && !isCartridge(all[s])) s++;
            if (s == all.length) return "No cartridge";
            if (all[s].getAmount() == 1) all[s] = null; else all[s].setAmount(all[s].getAmount() - 1);
            p.getInventory().setStorageContents(all);
        }
        store(b, stored(b, paperKey), INK_MAX, job(b));
        b.getWorld().playSound(b.getLocation(), "minecraft:item.bundle.insert", SoundCategory.BLOCKS, 1, 0.8f);
        return null;
    }

    private String print(Player p, Block b, Path file, int size) {
        PrintJob old = job(b);
        if (old != null) return old.done(System.currentTimeMillis()) ? "Empty the tray" : null;
        int paper = stored(b, paperKey) - size * size, ink = stored(b, inkKey) - 1;
        if (paper < 0) return "Add more paper";
        if (ink < 0) return "Add ink first";
        long now = System.currentTimeMillis();
        PrintJob job = new PrintJob(p.getUniqueId(), p.getName(), MapMaker.name(file, size), file.getFileName().toString(), size, now, now + PrintJob.seconds(size) * 1000L);
        store(b, paper, ink, job);
        slideOut(b, PrintJob.seconds(size) * 20);
        // Made early so it is there when the page is collected. If this fails, collecting tries once more.
        pictures.worker.execute(() -> {
            try { MapMaker.make(job.owner(), job.map(), file, size); }
            catch (Exception | LinkageError e) { plugin.getLogger().warning("Printing " + job.map() + " failed: " + e); }
        });
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4) || !isPrinter(b) || !job.equals(job(b))) return;
            b.getWorld().playSound(b.getLocation(), "minecraft:block.note_block.bell", SoundCategory.BLOCKS, 0.7f, 1.6f);
            Player q = plugin.getServer().getPlayer(job.owner());
            if (q != null) q.sendActionBar(Component.text("Your picture is ready! Collect it from the printer.", NamedTextColor.GREEN));
        }, PrintJob.seconds(size) * 20L + 1);
        return null;
    }

    /** Returns true when the page is on its way, so the screen can stay closed. */
    private boolean collect(Player p, Block b, Choice c) {
        PrintJob job = job(b);
        if (job == null || !job.done(System.currentTimeMillis())) return false;
        if (!job.owner().equals(p.getUniqueId())) { c.note = "Not your page"; return false; }
        if (p.getInventory().firstEmpty() < 0) { c.note = "Inventory full"; return false; }
        if (!collecting.add(b.getLocation())) return true;
        p.closeInventory();
        pictures.worker.execute(() -> {
            Object map = null;
            try { map = MapMaker.make(job.owner(), job.map(), pictures.file(job.owner(), job.file()), job.size()); }
            catch (Exception | LinkageError e) { plugin.getLogger().log(java.util.logging.Level.WARNING, "Printing failed", e); }
            Object made = map;
            later(() -> {
                collecting.remove(b.getLocation());
                if (!p.isOnline() || !isPrinter(b) || !job.equals(job(b))) return;
                removePage(b);
                if (made == null) {
                    store(b, stored(b, paperKey) + job.size() * job.size(), Math.min(INK_MAX, stored(b, inkKey) + 1), null);
                    p.sendMessage(Component.text("The printer jammed. The paper and ink are back inside it.", NamedTextColor.RED));
                    return;
                }
                store(b, stored(b, paperKey), stored(b, inkKey), null);
                Wall.give(p, wall.item(new Hung.Print(MapMaker.number(made), job.size(), Pictures.name(Path.of(job.file())))), p.getLocation());
                b.getWorld().playSound(b.getLocation(), "minecraft:entity.item.pickup", SoundCategory.BLOCKS, 0.7f, 1);
                p.sendActionBar(Component.text("Got it! Right-click a wall to hang it.", NamedTextColor.GREEN));
            });
        });
        return true;
    }

    /** The page starts inside the printer and slides forward onto the tray, where it stays until it is collected. */
    private void slideOut(Block b, int ticks) {
        removePage(b);
        float yaw = 0;
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.5, 0.5), 0.3, 0.3, 0.3, this::isCover)) yaw = e.getLocation().getYaw();
        float turn = yaw;
        ItemDisplay page = b.getWorld().spawn(b.getLocation().add(0.5, 1.5, 0.5), ItemDisplay.class, d -> {
            ItemStack i = new ItemStack(Material.PAPER);
            ItemMeta m = i.getItemMeta();
            m.setItemModel(sheet);
            i.setItemMeta(m);
            d.setItemStack(i);
            d.setRotation(turn, 0);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setTransformation(at(-0.62f));
            d.getPersistentDataContainer().set(pageKey, PersistentDataType.BYTE, (byte) 1);
        });
        new org.bukkit.scheduler.BukkitRunnable() {
            int t;
            @Override public void run() {
                if (!page.isValid() || t >= ticks) { cancel(); return; }
                if (t == 2) {
                    page.setInterpolationDelay(0);
                    page.setInterpolationDuration(ticks - 4);
                    page.setTransformation(at(0));
                }
                if (t % 6 == 0) b.getWorld().playSound(page.getLocation(), t % 12 == 0 ? "minecraft:block.piston.extend" : "minecraft:block.piston.contract", SoundCategory.BLOCKS, 0.25f, 1.9f);
                if (t % 16 == 0) b.getWorld().playSound(page.getLocation(), "minecraft:entity.villager.work_cartographer", SoundCategory.BLOCKS, 0.7f, 1.2f);
                t += 2;
            }
        }.runTaskTimer(plugin, 0, 2);
    }

    private static Transformation at(float forward) {
        return new Transformation(new Vector3f(0, -1, forward), new Quaternionf(), new Vector3f(1.01f), new Quaternionf());
    }

    // ---- /printer

    boolean command(CommandSender s, String[] args, Inbox inbox) {
        if (inbox.command(s, args)) return true;
        // Only the Discord bot uses this
        if (args.length > 1 && args[0].equals("admin")) {
            String answer = args.length == 4 && args[1].equals("preview") && args[3].matches("\\d{1,3}") ? pictures.part(args[2], Integer.parseInt(args[3])) : shelf.answer(Arrays.copyOfRange(args, 1, args.length));
            s.sendMessage(Component.text(answer == null ? "FAIL Use /library in Discord." : answer));
            return true;
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("add")) {
            String link = inbox.link(args[3]);
            OfflinePlayer owner = plugin.getServer().getOfflinePlayerIfCached(args[1]);
            String name = Web.cleanName(args[2]);
            if (owner == null) { s.sendMessage(Component.text(args[1] + " has never joined this server.", NamedTextColor.RED)); return true; }
            try {
                if (name.isEmpty()) throw new Problem("The name needs letters or numbers.");
                if (pictures.of(owner.getUniqueId()).size() >= Pictures.LIMIT) throw new Problem("That printer is full. Delete a picture in game first.");
                add(owner.getUniqueId(), name, Pictures.checkLink(link), problem -> {
                    inbox.finish(args[3], problem);
                    if (problem != null) plugin.getLogger().warning("Picture " + name + " for " + args[1] + ": " + problem);
                    Player p = plugin.getServer().getPlayer(owner.getUniqueId());
                    if (p != null) p.sendMessage(problem == null ? Component.text("New picture \"" + name + "\" is ready in your printer!", NamedTextColor.GREEN)
                        : Component.text("Picture \"" + name + "\" did not work: " + problem, NamedTextColor.RED));
                });
                s.sendMessage(Component.text("Sent " + name + " to " + args[1] + "'s printer.", NamedTextColor.GREEN));
            } catch (Problem e) { s.sendMessage(Component.text(e.getMessage(), NamedTextColor.RED)); }
            return true;
        }
        if (args.length >= 2 && (args[0].equalsIgnoreCase("list") || args[0].equalsIgnoreCase("remove") && args.length == 3)) {
            OfflinePlayer owner = plugin.getServer().getOfflinePlayerIfCached(args[1]);
            List<Path> theirs = owner == null ? List.of() : pictures.of(owner.getUniqueId());
            if (args.length == 2) {
                s.sendMessage(Component.text(args[1] + "'s pictures: " + (theirs.isEmpty() ? "none" : String.join(", ", theirs.stream().map(Pictures::name).toList())), NamedTextColor.AQUA));
                return true;
            }
            for (Path f : theirs) if (Pictures.name(f).equalsIgnoreCase(args[2])) {
                if (shelf.answer("remove", owner.getUniqueId() + "/" + f.getFileName(), s.getName()) instanceof String a && a.startsWith("FAIL ")) { s.sendMessage(Component.text(a.substring(5), NamedTextColor.RED)); return true; }
                s.sendMessage(Component.text("Removed " + args[2] + " from " + args[1] + "'s printer.", NamedTextColor.GREEN));
                return true;
            }
            s.sendMessage(Component.text(args[1] + " has no picture called " + args[2] + ".", NamedTextColor.RED));
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("ink")) {
            Player who = plugin.getServer().getPlayerExact(args[1]);
            if (who == null) { s.sendMessage(Component.text("Player not found.", NamedTextColor.RED)); return true; }
            for (ItemStack left : who.getInventory().addItem(cartridge()).values()) who.getWorld().dropItem(who.getLocation(), left);
            s.sendMessage(Component.text("Gave an ink cartridge to " + who.getName(), NamedTextColor.GREEN));
            return true;
        }
        Player target = args.length > 0 ? plugin.getServer().getPlayerExact(args[0]) : s instanceof Player p ? p : null;
        if (target == null) { s.sendMessage(Component.text("Player not found. Use /printer <player>", NamedTextColor.RED)); return true; }
        for (ItemStack left : target.getInventory().addItem(item()).values()) target.getWorld().dropItem(target.getLocation(), left);
        s.sendMessage(Component.text("Gave a printer to " + target.getName(), NamedTextColor.GREEN));
        return true;
    }
}
