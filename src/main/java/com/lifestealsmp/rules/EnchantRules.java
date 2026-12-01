package com.lifestealsmp.rules;

import com.lifestealsmp.LifestealSMP;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.view.AnvilView;

import java.util.List;
import java.util.Map;

/**
 * Enchant rules:
 *  - swords: Sharpness max 4 (axes keep Sharpness 5)
 *  - armor: Protection max 5, and Protection / Fire / Blast / Projectile can be mixed on one piece
 */
public final class EnchantRules implements Listener {
    private static final List<Enchantment> PROT = List.of(
        Enchantment.PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.PROJECTILE_PROTECTION);

    private final LifestealSMP pl;

    public EnchantRules(LifestealSMP pl) { this.pl = pl; }

    private FileConfiguration c() { return pl.getConfig(); }

    private static boolean isSword(Material m) { return m.name().endsWith("_SWORD"); }

    private static boolean isArmor(Material m) {
        String n = m.name();
        return n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS");
    }

    private static Map<Enchantment, Integer> enchantsOf(ItemStack it) {
        if (it.getItemMeta() instanceof EnchantmentStorageMeta sm) return sm.getStoredEnchants();
        return it.getEnchantments();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvil(PrepareAnvilEvent e) {
        AnvilInventory inv = e.getInventory();
        ItemStack a = inv.getFirstItem(), b = inv.getSecondItem();
        ItemStack res = e.getResult();
        int protMax = c().getInt("enchants.protection-max-level", 5);
        int sharpMax = c().getInt("enchants.sharpness-max-level-swords", 4);

        if (c().getBoolean("enchants.mixed-protection", true) && a != null && b != null && isArmor(a.getType())
            && (b.getType() == Material.ENCHANTED_BOOK || b.getType() == a.getType())) {
            Map<Enchantment, Integer> ra = a.getEnchantments(), rb = enchantsOf(b);
            boolean any = false;
            for (Enchantment en : PROT) if (rb.containsKey(en)) any = true;
            if (any) {
                boolean hadResult = res != null;
                ItemStack out = hadResult ? res.clone() : a.clone();
                ItemMeta m = out.getItemMeta();
                int cost = 0;
                for (Enchantment en : PROT) {
                    int la = ra.getOrDefault(en, 0), lb = rb.getOrDefault(en, 0);
                    if (la == 0 && lb == 0) continue;
                    int lvl = Math.min(protMax, la == lb ? la + 1 : Math.max(la, lb));
                    m.addEnchant(en, lvl, true);
                    cost += lvl;
                }
                out.setItemMeta(m);
                e.setResult(out);
                res = out;
                if (!hadResult && e.getView() instanceof AnvilView av) av.setRepairCost(Math.max(1, cost));
            }
        }

        if (res != null && isSword(res.getType()) && res.getEnchantmentLevel(Enchantment.SHARPNESS) > sharpMax) {
            ItemStack out = res.clone();
            out.addUnsafeEnchantment(Enchantment.SHARPNESS, sharpMax);
            e.setResult(out);
        }
    }

    @EventHandler
    public void onTable(EnchantItemEvent e) {
        int sharpMax = c().getInt("enchants.sharpness-max-level-swords", 4);
        if (isSword(e.getItem().getType()) && e.getEnchantsToAdd().getOrDefault(Enchantment.SHARPNESS, 0) > sharpMax)
            e.getEnchantsToAdd().put(Enchantment.SHARPNESS, sharpMax);
    }

    /** Swords that already carry Sharpness V (old loot, trades) are trimmed down to the cap when they hit. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        ItemStack it = p.getInventory().getItemInMainHand();
        if (!isSword(it.getType())) return;
        int max = c().getInt("enchants.sharpness-max-level-swords", 4), lvl = it.getEnchantmentLevel(Enchantment.SHARPNESS);
        if (lvl > max) e.setDamage(Math.max(0, e.getDamage() - 0.5 * (lvl - max)));
    }
}
