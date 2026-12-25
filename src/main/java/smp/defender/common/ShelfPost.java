package smp.defender.common;

import java.nio.file.Path;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/** Makes a shelf that talks to the players of this server. */
public final class ShelfPost implements Listener {
    private final JavaPlugin plugin;
    private Shelf shelf;
    private ShelfPost(JavaPlugin plugin) { this.plugin = plugin; }

    public static Shelf open(JavaPlugin plugin, String folder, String thing, String types, Shelf.Kind kind) {
        ShelfPost post = new ShelfPost(plugin);
        Path data = plugin.getDataFolder().toPath();
        post.shelf = new Shelf(data, data.resolve(folder), thing, types, kind, id -> plugin.getServer().getOfflinePlayer(id).getName(), post::tell);
        plugin.getServer().getPluginManager().registerEvents(post, plugin);
        return post.shelf;
    }

    private boolean tell(UUID id, String text) {
        Player p = plugin.getServer().getPlayer(id);
        if (p == null) return false;
        p.sendMessage(Component.text(text, NamedTextColor.GOLD));
        return true;
    }

    /** A moment after joining, so it is not lost above all the join messages. */
    @EventHandler public void onJoin(PlayerJoinEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> { if (plugin.getServer().getPlayer(id) != null) shelf.letters(id).forEach(t -> tell(id, t)); }, 60);
    }
}
