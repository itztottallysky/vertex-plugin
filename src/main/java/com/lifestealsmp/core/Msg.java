package com.lifestealsmp.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.command.CommandSender;

public final class Msg {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    public static final String PREFIX = "<gradient:#ff3b3b:#ff9a3b><bold>LifeSteal</bold></gradient> <dark_gray>»</dark_gray> ";

    private Msg() {}

    /** MiniMessage -> Component with italics disabled (for item names / lore). */
    public static Component mm(String s) {
        return MM.deserialize(s).decoration(TextDecoration.ITALIC, false);
    }

    public static Component raw(String s) {
        return MM.deserialize(s);
    }

    public static String esc(String s) {
        return MM.escapeTags(s);
    }

    public static void send(CommandSender to, String s) {
        to.sendMessage(MM.deserialize(PREFIX + s));
    }

    public static void plain(CommandSender to, String s) {
        to.sendMessage(MM.deserialize(s));
    }
}
