package com.lifestealsmp.potions;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.items.Items;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Registry;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BrewEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Potion rules:
 *  - brewing a final potion gives an Essence instead (the essence -> potion recipe comes later)
 *  - Strength potions are capped at Strength I
 *  - extended Invisibility lasts 16 minutes
 *  - Turtle Master lasts max 8 seconds, with Resistance buffed by 25%
 */
public final class PotionListener implements Listener {
    private final LifestealSMP pl;
    private final NamespacedKey potKey, formKey;
    private final Map<UUID, Long> turtleUntil = new HashMap<>();

    public PotionListener(LifestealSMP pl) {
        this.pl = pl;
        this.potKey = new NamespacedKey(pl, "essence_potion");
        this.formKey = new NamespacedKey(pl, "essence_form");
        registerRecipe();
    }

    private NamespacedKey recipeKey;

    /** Essence in the middle of the crafting table, surrounded by 8 end crystals = the real potion. */
    private void registerRecipe() {
        try {
            recipeKey = new NamespacedKey(pl, "essence_to_potion");
            ShapedRecipe r = new ShapedRecipe(recipeKey, new ItemStack(Material.POTION));
            r.shape("CCC", "CEC", "CCC");
            r.setIngredient('C', Material.END_CRYSTAL);
            r.setIngredient('E', Material.PRISMARINE_CRYSTALS);
            Bukkit.addRecipe(r);
        } catch (Exception ex) {
            pl.getLogger().warning("Essence recipe not registered: " + ex.getMessage());
        }
    }

    private ItemStack potionFrom(ItemStack essence) {
        if (essence == null || !"essence".equals(Items.id(essence))) return null;
        var pdc = essence.getItemMeta().getPersistentDataContainer();
        String key = pdc.get(potKey, PersistentDataType.STRING), form = pdc.get(formKey, PersistentDataType.STRING);
        if (key == null || form == null) return null;
        PotionType type = Registry.POTION.get(NamespacedKey.minecraft(key));
        if (type == null) return null;
        Material m;
        try { m = Material.valueOf(form); } catch (IllegalArgumentException ex) { return null; }
        ItemStack out = new ItemStack(m);
        if (!(out.getItemMeta() instanceof PotionMeta pm)) return null;
        pm.setBasePotionType(type);
        out.setItemMeta(pm);
        return out;
    }

    @EventHandler
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        if (recipeKey == null || !(e.getRecipe() instanceof Keyed k) || !k.getKey().equals(recipeKey)) return;
        ItemStack[] m = e.getInventory().getMatrix();
        e.getInventory().setResult(m.length == 9 ? potionFrom(m[4]) : null);   // null unless the middle item is a real Essence
    }

    @EventHandler
    public void onCraftItem(CraftItemEvent e) {
        if (recipeKey != null && e.getRecipe() instanceof Keyed k && k.getKey().equals(recipeKey) && e.isShiftClick()) e.setCancelled(true);
    }

    private FileConfiguration c() { return pl.getConfig(); }

    private static boolean isFinal(PotionType t) {
        return t != PotionType.WATER && t != PotionType.AWKWARD && t != PotionType.MUNDANE && t != PotionType.THICK;
    }

    private static String pretty(String base) {
        if (base.equals("swiftness")) return "Speed";
        StringBuilder sb = new StringBuilder();
        for (String w : base.split("_")) sb.append(sb.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return sb.toString();
    }

    /** The essence keeps which potion (and form) it came from so the crafting recipe can use it later. */
    private ItemStack essence(PotionType t, Material form) {
        String key = t.getKey().getKey();
        boolean strong = key.startsWith("strong_"), lng = key.startsWith("long_");
        String name = pretty(key.replace("strong_", "").replace("long_", ""));
        String formName = form == Material.SPLASH_POTION ? "Splash" : form == Material.LINGERING_POTION ? "Lingering" : "Drinkable";
        ItemStack s = Items.custom(Material.PRISMARINE_CRYSTALS, "<gradient:#7cf9ff:#b388ff><bold>" + name + " Essence</bold></gradient>",
            List.of("<gray>" + formName + " " + name + (strong ? " (Strong)" : lng ? " (Long)" : ""), "<dark_gray>Can be crafted into the real potion."), "essence", true);
        ItemMeta m = s.getItemMeta();
        m.getPersistentDataContainer().set(potKey, PersistentDataType.STRING, key);
        m.getPersistentDataContainer().set(formKey, PersistentDataType.STRING, form.name());
        s.setItemMeta(m);
        return s;
    }

    // ------------------------------------------------------------ brewing
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBrew(BrewEvent e) {
        boolean essenceMode = c().getBoolean("potions.essence-mode", true);
        boolean capStrength = c().getInt("potions.strength-max-level", 1) < 2;
        List<ItemStack> res = e.getResults();
        for (int i = 0; i < res.size(); i++) {
            ItemStack it = res.get(i);
            if (it == null || !(it.getItemMeta() instanceof PotionMeta pm)) continue;
            PotionType t = pm.getBasePotionType();
            if (t == null) continue;
            ItemStack orig = i < 3 ? e.getContents().getItem(i) : null;
            boolean unchanged = orig != null && orig.getType() == it.getType()
                && orig.getItemMeta() instanceof PotionMeta om && om.getBasePotionType() == t;
            if (unchanged) continue;
            PotionType fixed = (capStrength && t == PotionType.STRONG_STRENGTH) ? PotionType.STRENGTH : t;
            if (essenceMode && isFinal(fixed)) { res.set(i, essence(fixed, it.getType())); continue; }
            if (fixed != t) { pm.setBasePotionType(fixed); it.setItemMeta(pm); }
        }
    }

    // ------------------------------------------------------------ drinking / splashing
    @EventHandler
    public void onDrink(PlayerItemConsumeEvent e) {
        if (!(e.getItem().getItemMeta() instanceof PotionMeta pm)) return;
        PotionType t = pm.getBasePotionType();
        if (t == null) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(pl, () -> tune(p, t));
    }

    @EventHandler
    public void onSplash(PotionSplashEvent e) {
        PotionType t = e.getPotion().getPotionMeta().getBasePotionType();
        if (t == null) return;
        List<LivingEntity> hit = new ArrayList<>(e.getAffectedEntities());
        Bukkit.getScheduler().runTask(pl, () -> hit.forEach(l -> tune(l, t)));
    }

    /** Runs one tick after vanilla applied the effects. */
    private void tune(LivingEntity l, PotionType t) {
        if (t == PotionType.STRONG_STRENGTH && c().getInt("potions.strength-max-level", 1) < 2) {
            PotionEffect s = l.getPotionEffect(PotionEffectType.STRENGTH);
            if (s != null && s.getAmplifier() > 0 && s.getDuration() != PotionEffect.INFINITE_DURATION)
                l.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, s.getDuration(), 0, s.isAmbient(), s.hasParticles(), s.hasIcon()));
        }
        if (t == PotionType.LONG_INVISIBILITY) {
            int min = c().getInt("potions.invisibility-extended-minutes", 16);
            PotionEffect s = l.getPotionEffect(PotionEffectType.INVISIBILITY);
            if (min > 0 && s != null)
                l.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, min * 1200, s.getAmplifier(), s.isAmbient(), s.hasParticles(), s.hasIcon()));
        }
        if (t == PotionType.TURTLE_MASTER || t == PotionType.LONG_TURTLE_MASTER || t == PotionType.STRONG_TURTLE_MASTER) {
            int max = c().getInt("potions.turtle-master.max-seconds", 8) * 20;
            for (PotionEffectType et : new PotionEffectType[]{PotionEffectType.SLOWNESS, PotionEffectType.RESISTANCE}) {
                PotionEffect s = l.getPotionEffect(et);
                if (s != null && s.getDuration() > max)
                    l.addPotionEffect(new PotionEffect(et, max, s.getAmplifier(), s.isAmbient(), s.hasParticles(), s.hasIcon()));
            }
            if (l instanceof Player p) turtleUntil.put(p.getUniqueId(), System.currentTimeMillis() + max * 50L);
        }
    }

    /** Turtle Master Resistance: damage reduction x1.25 (e.g. 60% becomes 75%), capped at 95%. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Long until = turtleUntil.get(p.getUniqueId());
        if (until == null) return;
        if (System.currentTimeMillis() > until) { turtleUntil.remove(p.getUniqueId()); return; }
        PotionEffect r = p.getPotionEffect(PotionEffectType.RESISTANCE);
        if (r == null) return;
        double red = 0.2 * (r.getAmplifier() + 1);
        if (red >= 1) return;
        double boosted = Math.min(0.95, red * (1 + c().getDouble("potions.turtle-master.resistance-bonus-percent", 25) / 100.0));
        e.setDamage(e.getDamage() * (1 - boosted) / (1 - red));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { turtleUntil.remove(e.getPlayer().getUniqueId()); }
}
