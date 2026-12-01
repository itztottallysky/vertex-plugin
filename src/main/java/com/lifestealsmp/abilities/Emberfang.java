package com.lifestealsmp.abilities;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Emberfang: Bloodlust (passive) + Blaze Dash. */
public final class Emberfang implements Listener {
    private record Trail(Location loc, long until, UUID owner) {}

    private final LifestealSMP pl;
    private final AbilityManager mgr;
    private final List<Trail> trails = new ArrayList<>();
    private final Map<UUID, Long> noFireRes = new HashMap<>();

    Emberfang(LifestealSMP pl, AbilityManager mgr) {
        this.pl = pl;
        this.mgr = mgr;
        Bukkit.getScheduler().runTaskTimer(pl, this::tickTrails, 5L, 5L);
    }

    private FileConfiguration c() { return pl.getConfig(); }

    // ------------------------------------------------------------ Bloodlust
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKill(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player k = dead.getKiller();
        if (k == null || k.getUniqueId().equals(dead.getUniqueId()) || !mgr.holds(k, "emberfang", false)) return;
        String b = "abilities.emberfang.";
        if (dead instanceof Player) {                                   // PvP kill: +1 Strength and +1 Speed, stacking, timer restarts
            int sec = c().getInt(b + "player-kill.seconds", 120);
            pl.boosts.add(k, PotionEffectType.STRENGTH, c().getInt(b + "player-kill.strength-bonus", 1), sec);
            pl.boosts.add(k, PotionEffectType.SPEED, c().getInt(b + "player-kill.speed-bonus", 1), sec);
            Msg.send(k, "<gold>Bloodlust:</gold> <gray>+1 Strength and +1 Speed, timer reset to " + sec + "s");
        } else if (mgr.cdLeftMs(k, "bloodlust") == 0) {                 // mob kill (boss-lair mobs included)
            int sec = c().getInt(b + "mob-kill.seconds", 45) * 20;
            k.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, sec, c().getInt(b + "mob-kill.regen-level", 2) - 1, true, true, true));
            k.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, sec, c().getInt(b + "mob-kill.speed-level", 2) - 1, true, true, true));
            mgr.startCd(k, "bloodlust", c().getDouble(b + "mob-kill.cooldown-seconds", 260));
            k.sendActionBar(Msg.raw("<gold>Bloodlust!"));
        }
    }

    // ------------------------------------------------------------ Blaze Dash
    public boolean blazeDash(Player p) {
        String b = "abilities.emberfang.blaze-dash.";
        double dist = c().getDouble(b + "distance", 10), dmg = c().getDouble(b + "damage-hearts", 3) * 2;
        int slow = c().getInt(b + "slowness-seconds", 3) * 20;
        long trailMs = c().getLong(b + "trail-seconds", 5) * 1000L;
        double yaw = Math.toRadians(p.getLocation().getYaw());
        Vector dir = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        Set<UUID> hit = new HashSet<>();
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 1f, 0.8f);
        DashUtil.dash(pl, p, dir, dist, 5, (from, to) -> {
            Vector seg = to.toVector().subtract(from.toVector());
            int n = Math.max(1, (int) Math.ceil(seg.length()));
            for (int i = 1; i <= n; i++)
                trails.add(new Trail(from.clone().add(seg.clone().multiply(i / (double) n)), System.currentTimeMillis() + trailMs, p.getUniqueId()));
            for (Entity en : to.getWorld().getNearbyEntities(to, 1.8, 1.6, 1.8)) {
                if (en instanceof LivingEntity le && AbilityManager.enemy(p, le) && hit.add(le.getUniqueId())) {
                    le.damage(dmg, p);
                    le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slow, 0));
                }
            }
        });
        return true;
    }

    /** Fire trail: sets enemies on fire and strips Fire Resistance, even if they already have it. */
    private void tickTrails() {
        long now = System.currentTimeMillis();
        long suppress = c().getLong("abilities.emberfang.blaze-dash.fire-resistance-removed-seconds", 10) * 1000L;
        trails.removeIf(t -> now > t.until());
        noFireRes.values().removeIf(v -> now > v);
        for (Trail t : trails) {
            World w = t.loc().getWorld();
            w.spawnParticle(Particle.FLAME, t.loc().clone().add(0, 0.3, 0), 3, 0.3, 0.1, 0.3, 0.01);
            for (Entity en : w.getNearbyEntities(t.loc(), 0.9, 1.3, 0.9)) {
                if (!(en instanceof LivingEntity le) || le.getUniqueId().equals(t.owner()) || !le.isValid()) continue;
                if (le instanceof Player pl2 && pl2.getGameMode() != GameMode.SURVIVAL && pl2.getGameMode() != GameMode.ADVENTURE) continue;
                if (!(le instanceof Player) && !(le instanceof Enemy)) continue;
                le.setFireTicks(Math.max(le.getFireTicks(), 100));
                le.removePotionEffect(PotionEffectType.FIRE_RESISTANCE);
                noFireRes.put(le.getUniqueId(), now + suppress);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEffect(EntityPotionEffectEvent e) {
        if (e.getModifiedType() != PotionEffectType.FIRE_RESISTANCE || !noFireRes.containsKey(e.getEntity().getUniqueId())) return;
        if (e.getAction() == EntityPotionEffectEvent.Action.ADDED || e.getAction() == EntityPotionEffectEvent.Action.CHANGED) e.setCancelled(true);
    }
}
