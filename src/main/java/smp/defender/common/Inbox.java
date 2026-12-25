package smp.defender.common;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;

/** Links the Discord bot sends in pieces, and how each one ended. Both forget the oldest entries. Main thread only. */
public final class Inbox {
    private final Map<String, String> parts = recent(), results = recent();

    private static Map<String, String> recent() {
        return new LinkedHashMap<>() { @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 50; } };
    }

    public void part(String code, String text) {
        String link = parts.getOrDefault(code, "") + text;
        if (link.length() <= 1500) parts.put(code, link);
    }

    /** Turns "part:code" into the whole link. Anything else is already a link. */
    public String link(String arg) { return code(arg) == null ? arg : Objects.requireNonNullElse(parts.remove(code(arg)), ""); }
    private static String code(String arg) { return arg.startsWith("part:") ? arg.substring(5) : null; }

    public void finish(String arg, String problem) { if (code(arg) != null) results.put(code(arg), problem == null ? "DONE" : "FAIL " + problem); }
    public String result(String code) { return results.getOrDefault(code, "WAIT"); }

    /** Answers "part <code> <text>" and "result <code>", which only the Discord bot uses. */
    public boolean command(CommandSender s, String[] args) {
        if (args.length == 3 && args[0].equals("part")) { part(args[1], args[2]); s.sendMessage(Component.text("ok")); return true; }
        if (args.length == 2 && args[0].equals("result")) { s.sendMessage(Component.text(result(args[1]))); return true; }
        return false;
    }
}
