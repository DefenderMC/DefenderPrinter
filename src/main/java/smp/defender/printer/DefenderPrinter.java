package smp.defender.printer;

import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import smp.defender.common.*;

/** Printers that need paper and ink, and print pictures for the wall. */
public final class DefenderPrinter extends JavaPlugin {
    private final Inbox inbox = new Inbox();
    private Screens screens;
    private Printer printer;
    private Recipes recipes;

    @Override public void onEnable() {
        if (!OldData.start(this)) return;
        OldData.copy(this, "pictures");
        screens = new Screens(this);
        recipes = new Recipes(this);
        Wall wall = new Wall(this, new MapMaker());
        getServer().getPluginManager().registerEvents(wall, this);
        printer = new Printer(this, screens, wall);
        getServer().getPluginManager().registerEvents(printer, this);
    }

    @Override public void onDisable() {
        if (screens != null) screens.close();
        if (printer != null) printer.close();
    }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] args) {
        if (cmd.getName().equals("printer")) return printer.command(s, args, inbox);
        if (s instanceof Player p) recipes.open(p, 0);
        return true;
    }
}
