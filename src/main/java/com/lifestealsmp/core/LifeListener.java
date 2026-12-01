package com.lifestealsmp.core;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.items.Items;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Keyed;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** LifeSteal hearts + the Strength system (-1 .. +3). */
public final class LifeListener implements Listener {
    private final LifestealSMP pl;
    private final Map<String, Long> pairCooldown = new HashMap<>();

    public LifeListener(LifestealSMP pl) { this.pl = pl; }

    private FileConfiguration c() { return pl.getConfig(); }

    // ------------------------------------------------------------ apply helpers
    public void applyHearts(Player p) {
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        int max = c().getInt("lifesteal.max-hearts", 20);
        int h = Math.max(1, Math.min(d.hearts, max));
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        if (a == null) return;
        a.setBaseValue(h * 2.0);
        if (p.getHealth() > h * 2.0) p.setHealth(h * 2.0);
    }

    public int minStrength() { return c().getInt("strength.min", -1); }
    public int maxStrength() { return c().getInt("strength.max", 3); }

    public void applyStrength(Player p) {
        if (!c().getBoolean("strength.enabled", true)) return;
        if (pl.boosts != null && pl.boosts.active(p, PotionEffectType.STRENGTH)) return;   // a weapon boost owns Strength for now
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        d.strength = Math.max(minStrength(), Math.min(maxStrength(), d.strength));
        PotionEffect cur = p.getPotionEffect(PotionEffectType.STRENGTH);
        boolean ours = cur != null && cur.getDuration() == PotionEffect.INFINITE_DURATION;
        if (d.strength >= 1 && "EFFECT".equalsIgnoreCase(c().getString("strength.positive-mode", "EFFECT"))) {
            if (cur == null || !ours || cur.getAmplifier() != d.strength - 1)
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, PotionEffect.INFINITE_DURATION, d.strength - 1, true, false, true));
        } else if (ours) {
            p.removePotionEffect(PotionEffectType.STRENGTH);
        }
    }

    public void applyAll(Player p) {
        applyHearts(p);
        applyStrength(p);
    }

    public void eliminate(Player p) {
        String msg = c().getString("lifesteal.elimination.message", "<red>You are out of hearts.");
        if ("SPECTATOR".equalsIgnoreCase(c().getString("lifesteal.elimination.mode", "BAN"))) {
            p.setGameMode(GameMode.SPECTATOR);
            p.sendMessage(Msg.raw(msg));
        } else {
            p.kick(Msg.raw(msg));
        }
    }

    // ------------------------------------------------------------ join / login / respawn
    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        PlayerStore.PData d = pl.players.peek(e.getUniqueId());
        if (d != null && d.eliminated && "BAN".equalsIgnoreCase(c().getString("lifesteal.elimination.mode", "BAN")))
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_BANNED, Msg.raw(c().getString("lifesteal.elimination.message", "<red>Eliminated.")));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        d.name = p.getName();
        pl.players.markDirty();
        applyAll(p);
        if (d.eliminated) eliminate(p);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (!p.isOnline()) return;
            PlayerStore.PData d = pl.players.get(p.getUniqueId());
            if (d.eliminated) { eliminate(p); return; }
            applyAll(p);
            AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
            if (a != null && p.getGameMode() != GameMode.SPECTATOR) p.setHealth(a.getValue());
        }, 2L);
    }

    // ------------------------------------------------------------ deaths = hearts + strength
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player v = e.getEntity();
        Player k = v.getKiller();
        if (k != null && k.getUniqueId().equals(v.getUniqueId())) k = null;
        boolean pvp = k != null;

        if (!pvp && pl.lairs.inLair(v) && c().getBoolean("lair.keep-inventory-on-death", true)) {
            e.setKeepInventory(true);
            e.getDrops().clear();
            e.setKeepLevel(true);
            e.setDroppedExp(0);
        }

        PlayerStore.PData vd = pl.players.get(v.getUniqueId());
        boolean loseHeart = pvp || c().getBoolean("lifesteal.natural-death-loses-heart", true);
        if (loseHeart) vd.hearts -= c().getInt("lifesteal.heart-loss-on-death", 1);
        if (pvp || c().getBoolean("strength.lose-on-natural-death", false))
            vd.strength = Math.max(minStrength(), vd.strength - c().getInt("strength.loss-on-death", 1));

        if (pvp) {
            String key = k.getUniqueId() + ">" + v.getUniqueId();
            long now = System.currentTimeMillis(), cd = c().getLong("lifesteal.same-victim-cooldown-seconds", 300) * 1000L;
            Long last = pairCooldown.get(key);
            if (last == null || now - last >= cd) {
                pairCooldown.put(key, now);
                PlayerStore.PData kd = pl.players.get(k.getUniqueId());
                int max = c().getInt("lifesteal.max-hearts", 20);
                if (kd.hearts < max) {
                    kd.hearts = Math.min(max, kd.hearts + c().getInt("lifesteal.heart-gain-on-kill", 1));
                    Msg.send(k, "<red>+1 heart</red> <gray>from " + Msg.esc(v.getName()));
                } else if (c().getBoolean("lifesteal.drop-heart-item-at-max", true)) {
                    v.getWorld().dropItemNaturally(v.getLocation(), Items.create("heart"));
                    Msg.send(k, "<gray>You are at max hearts, a <red>Heart</red> item dropped instead.");
                }
                kd.strength = Math.min(maxStrength(), kd.strength + c().getInt("strength.gain-on-kill", 1));
                applyAll(k);
            } else {
                Msg.send(k, "<gray>No reward: you recently killed this player.");
            }
        }

        if (vd.hearts <= 0) {
            vd.hearts = 0;
            vd.eliminated = true;
            Bukkit.broadcast(Msg.raw(Msg.PREFIX + "<dark_red>" + Msg.esc(v.getName()) + "</dark_red> <gray>lost their final heart and was eliminated."));
        }
        pl.players.markDirty();
    }

    // ------------------------------------------------------------ using items
    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        String id = Items.id(it);
        if (id == null) return;
        Player p = e.getPlayer();
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        switch (id) {
            case "heart" -> {
                e.setCancelled(true);
                int max = c().getInt("lifesteal.max-hearts", 20);
                if (d.hearts >= max) { Msg.send(p, "<red>You already have the maximum of " + max + " hearts."); return; }
                d.hearts++;
                it.setAmount(it.getAmount() - 1);
                applyHearts(p);
                pl.players.markDirty();
                Msg.send(p, "<red>+1 heart</red> <gray>(" + d.hearts + "/" + max + ")");
            }
            case "strength_crystal" -> {
                e.setCancelled(true);
                if (d.strength >= maxStrength()) { Msg.send(p, "<red>You are already at maximum Strength (+" + maxStrength() + ")."); return; }
                d.strength++;
                it.setAmount(it.getAmount() - 1);
                applyStrength(p);
                pl.players.markDirty();
                Msg.send(p, "<gold>Strength is now " + (d.strength > 0 ? "+" : "") + d.strength + ".");
            }
            case "revive" -> {
                e.setCancelled(true);
                Msg.send(p, "<gray>Use <yellow>/ls revive <player></yellow> while holding this crystal.");
            }
            default -> { }
        }
    }

    /** Stops custom items (Hearts etc.) from being eaten by random vanilla recipes. */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        Recipe r = e.getRecipe();
        if (r == null) return;
        if (r instanceof Keyed k && k.getKey().getNamespace().equals(pl.getName().toLowerCase())) return;
        for (ItemStack it : e.getInventory().getMatrix())
            if (it != null && Items.id(it) != null) { e.getInventory().setResult(null); return; }
    }

    // ------------------------------------------------------------ strength damage (-1 is only 1.25% weaker)
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Player p = null;
        if (e.getDamager() instanceof Player pl2) p = pl2;
        else if (c().getBoolean("strength.affect-projectiles", false) && e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player sh) p = sh;
        if (p == null) return;
        double dmg = e.getDamage();
        if (c().getBoolean("strength.enabled", true)) {
            int s = pl.players.get(p.getUniqueId()).strength;
            if (s < 0) dmg *= 1.0 - c().getDouble("strength.negative-reduction-percent", 1.25) / 100.0;
            else if (s > 0 && "PERCENT".equalsIgnoreCase(c().getString("strength.positive-mode", "EFFECT")))
                dmg *= 1.0 + c().getDouble("strength.positive-percent-per-level", 10.0) * s / 100.0;
        }
        String wid = Items.id(p.getInventory().getItemInMainHand());
        if (Items.isWeapon(wid)) dmg *= c().getDouble("weapons." + wid + ".damage-multiplier", 1.0);
        e.setDamage(dmg);
    }
}
