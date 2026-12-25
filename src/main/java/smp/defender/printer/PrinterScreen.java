package smp.defender.printer;

import smp.defender.common.*;
import java.util.Arrays;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/** Draws the printer. */
final class PrinterScreen extends Canvas {
    static final int DOTS = 26;
    private static final Key[] LINES = new Key[8];
    static { for (int i = 0; i < 8; i++) LINES[i] = Key.key("stalin", "printer_l" + (i + 1)); }
    private static final TextColor WHITE = TextColor.color(0xFFFFFF), INK = TextColor.color(0x0A1E3C), RED = TextColor.color(0xA01810), GREY = TextColor.color(0x3C404A),
        GREEN = TextColor.color(0x14782A), PALE = TextColor.color(0xCDD0D6), PAPER = TextColor.color(0x96A0BE), PURPLE = TextColor.color(0xAA3CAA), LOADED = TextColor.color(0x309646);

    /** What the tray button says. */
    enum Tray { EMPTY, PRINTING, READY, OTHER }

    /** picture is null when the player has none; dots is null while the preview is loading. */
    record State(String picture, String owner, int index, int count, int size, boolean sure, int[] dots,
                 int paper, int ink, Tray tray, int percent, int seconds, String trayOwner, String note) {}

    PrinterScreen() { super("/printer.properties", Key.key("stalin", "printer_ui")); }

    Component draw(State s) {
        begin();
        art("bg", 0, WHITE);
        art("size" + s.size(), 7 + (s.size() - 1) * 18, WHITE);
        if (s.sure()) art("sure", 115, WHITE);
        if (s.picture() == null) {
            text("No pictures yet!", 14, LINES[0], 1, INK);
            text("Click ADD LINK and", 14, LINES[1], 1, INK);
            text("paste a picture link", 14, LINES[2], 1, INK);
        } else {
            if (s.dots() != null) for (int y = 0; y < DOTS; y++) dots("px" + y, 13, Arrays.copyOfRange(s.dots(), y * DOTS, y * DOTS + DOTS));
            text(cut(s.picture(), 92), 71, LINES[0], 1, INK);
            text(cut("by " + s.owner(), 92), 71, LINES[1], 1, INK);
            text("Size " + s.size() + "x" + s.size(), 71, LINES[2], 1, INK);
            if (s.note() == null && s.tray() == Tray.EMPTY || s.note() == null && s.tray() == Tray.OTHER)
                text(s.size() * s.size() + " paper, 1 ink", 71, LINES[3], 1, s.paper() >= s.size() * s.size() && s.ink() >= 1 ? INK : RED);
        }
        if (s.tray() == Tray.PRINTING) {
            art("busy", 7, WHITE);
            art("load", 71, WHITE);
            bar("lbar", 73, 88 * s.percent() / 100, LOADED);
            middle(s.percent() + "%", 117, LINES[3], WHITE);
        } else if (s.note() != null) text(cut(s.note(), 92), s.picture() == null ? 14 : 71, LINES[3], 1, RED);
        else if (s.tray() == Tray.READY) text("READY!", s.picture() == null ? 14 : 71, LINES[3], 1, GREEN);
        bar("pbar", 42, Math.min(69, 69 * s.paper() / Printer.PAPER_MAX), PAPER);
        bar("ibar", 42, Math.min(69, 69 * s.ink() / Printer.INK_MAX), PURPLE);
        middle(s.paper() + "/" + Printer.PAPER_MAX, 76, LINES[5], WHITE);
        middle(s.ink() + "/" + Printer.INK_MAX, 76, LINES[6], WHITE);
        switch (s.tray()) {
            case READY -> art("collect", 7, WHITE);
            case EMPTY -> middle("TRAY IS EMPTY", 88, LINES[7], PALE);
            case PRINTING -> middle("WAIT, " + s.seconds() + (s.seconds() == 1 ? " SECOND" : " SECONDS"), 88, LINES[7], PALE);
            case OTHER -> middle("PAGE OF " + s.trayOwner(), 88, LINES[7], PALE);
        }
        String count = s.count() == 0 ? "0" : (s.index() + 1) + " of " + s.count();
        text(count, 88 - width(count, 1) / 2, LINES[4], 1, GREY);
        return end();
    }

    private void middle(String s, int x, Key font, TextColor color) { text(s, x - width(s, 1) / 2, font, 1, color); }

    private String cut(String s, int max) {
        s = s.replaceAll("[^ -~]", "?");
        while (width(s, 1) > max) s = s.substring(0, s.length() - 1);
        return s;
    }
}
