package com.lifestealsmp.items;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.world.Hunts;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

public final class Items {
    private Items() {}

    private static LifestealSMP plugin;
    private static NamespacedKey KEY, HUNT;

    public static final List<String> IDS = List.of("heart", "revive", "strength_crystal", "emberfang", "voidstalker", "aegis", "gem");

    public static void init(LifestealSMP pl) {
        plugin = pl;
        KEY = new NamespacedKey(pl, "item");
        HUNT = new NamespacedKey(pl, "hunt");
    }

    public static String id(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return null;
        return s.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
    }

    public static String huntOf(ItemStack s) {
        if (!"hunt_map".equals(id(s))) return null;
        return s.getItemMeta().getPersistentDataContainer().get(HUNT, PersistentDataType.STRING);
    }

    public static boolean isWeapon(String id) {
        return "emberfang".equals(id) || "voidstalker".equals(id) || "aegis".equals(id) || "gem".equals(id);
    }

    public static ItemStack create(String id) {
        if (id == null) return null;
        if (id.startsWith("map_")) return huntMap(id.substring(4));
        return switch (id) {
            case "heart" -> make(Material.HEART_OF_THE_SEA, "<gradient:#ff1744:#ff8a80><bold>Heart</bold></gradient>",
                List.of("<gray>Right-click to gain <red>+1 heart</red>.", "<dark_gray>Taken from a fallen rival."), id, true);
            case "revive" -> make(Material.AMETHYST_SHARD, "<gradient:#7cf9ff:#b388ff><bold>Revive Crystal</bold></gradient>",
                List.of("<gray>Use <yellow>/ls revive <player></yellow>", "<gray>to bring back an eliminated player."), id, true);
            case "strength_crystal" -> make(Material.FIRE_CHARGE, "<gradient:#ff5f6d:#ffc371><bold>Strength Crystal</bold></gradient>",
                List.of("<gray>Right-click to gain <red>+1 Strength</red>.", "<dark_gray>Maximum +3."), id, true);
            case "emberfang", "voidstalker", "aegis", "gem" -> weapon(id);
            default -> null;
        };
    }

    private static ItemStack make(Material m, String name, List<String> lore, String id, boolean glint) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.displayName(Msg.mm(name));
        meta.lore(lore.stream().map(Msg::mm).toList());
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, id);
        if (glint) meta.setEnchantmentGlintOverride(true);
        s.setItemMeta(meta);
        return s;
    }

    public static ItemStack custom(Material m, String name, List<String> lore, String id, boolean glint) {
        return make(m, name, lore, id, glint);
    }

    private static ItemStack weapon(String id) {
        Material m = switch (id) {
            case "aegis" -> Material.SHIELD;
            case "gem" -> Material.ECHO_SHARD;
            default -> Material.NETHERITE_SWORD;
        };
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("weapons." + id);
        String name = c != null ? c.getString("name", id) : id;
        List<String> lore = c != null ? c.getStringList("lore") : List.of();
        ItemStack s = make(m, name, lore, id, true);
        ItemMeta meta = s.getItemMeta();
        meta.setUnbreakable(true);
        ConfigurationSection en = c != null ? c.getConfigurationSection("enchants") : null;
        if (en != null) {
            for (String k : en.getKeys(false)) {
                Enchantment e = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(k.toLowerCase()));
                if (e != null) meta.addEnchant(e, en.getInt(k), true);
            }
        }
        s.setItemMeta(meta);
        return s;
    }

    public static ItemStack huntMap(String huntId) {
        Hunts.Hunt h = Hunts.get(huntId);
        if (h == null) return null;
        ItemStack s = make(Material.MAP, "<" + h.color() + "><bold>" + h.name() + " Hunt Map</bold>",
            List.of("<gray>Hold it to see the way (arrow + distance).", "<gray>Right-click to re-read your current clue."), "hunt_map", true);
        ItemMeta meta = s.getItemMeta();
        meta.getPersistentDataContainer().set(HUNT, PersistentDataType.STRING, h.id());
        s.setItemMeta(meta);
        return s;
    }

    public static void give(Player p, ItemStack it) {
        p.getInventory().addItem(it).values().forEach(r -> p.getWorld().dropItemNaturally(p.getLocation(), r));
    }
}
