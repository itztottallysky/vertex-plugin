package com.lifestealsmp.abilities;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.items.Items;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Aegis of the Deep: Tidal Guard (passive) + Riptide Slam. */
public final class Aegis implements Listener {
    private static final class Guard { int count; long first; }

    private final LifestealSMP pl;
    private final AbilityManager mgr;
    private final Map<UUID, Guard> guards = new HashMap<>();
    private final Map<UUID, Long> stunned = new HashMap<>();

    Aegis(LifestealSMP pl, AbilityManager mgr) {
        this.pl = pl;
        this.mgr = mgr;
    }

    private FileConfiguration c() { return pl.getConfig(); }

    // ------------------------------------------------------------ Tidal Guard
    /** Block 5 attacks within 15 seconds: Resistance III for 2 seconds. The counter resets when the 15s window runs out. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlock(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !p.isBlocking() || e.getFinalDamage() > 0.0001) return;   // damage went through = not blocked
        if (!"aegis".equals(Items.id(p.getActiveItem()))) return;
        String b = "abilities.aegis.tidal-guard.";
        long now = System.currentTimeMillis(), windowMs = c().getLong(b + "window-seconds", 15) * 1000L;
        Guard g = guards.computeIfAbsent(p.getUniqueId(), k -> new Guard());
        if (g.count == 0 || now - g.first > windowMs) { g.first = now; g.count = 0; }
        g.count++;
        if (g.count >= c().getInt(b + "blocks", 5)) {
            g.count = 0;
            p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, c().getInt(b + "resistance-seconds", 2) * 20,
                c().getInt(b + "resistance-level", 3) - 1, true, true, true));
            p.sendActionBar(Msg.raw("<aqua>Tidal Guard!"));
        }
    }

    // ------------------------------------------------------------ Riptide Slam
    public boolean riptideSlam(Player p) {
        String b = "abilities.aegis.riptide-slam.";
        double half = c().getDouble(b + "size", 15) / 2.0, height = c().getDouble(b + "height", 4);
        double dmg = c().getDouble(b + "damage-hearts", 3) * 2;
        int stun = c().getInt(b + "stun-seconds", 2) * 20, nausea = c().getInt(b + "nausea-seconds", 5) * 20, slow = c().getInt(b + "slowness-seconds", 12) * 20;
        Location l = p.getLocation();
        World w = p.getWorld();
        w.playSound(l, Sound.ITEM_TRIDENT_RIPTIDE_3, 1.2f, 0.7f);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.2f);
        w.spawnParticle(Particle.CLOUD, l.clone().add(0, 0.3, 0), 120, half / 2.5, 0.2, half / 2.5, 0.05);
        w.spawnParticle(Particle.SPLASH, l.clone().add(0, 0.5, 0), 200, half / 2.5, 0.3, half / 2.5, 0.1);
        for (Entity en : w.getNearbyEntities(l, half, height, half)) {
            if (en instanceof LivingEntity le && AbilityManager.enemy(p, le)) {
                le.damage(dmg, p);
                stun(le, stun, nausea, slow);
            }
        }
        return true;
    }

    /** Full movement lock (they can still look around and use their shield), then Nausea + Slowness I. */
    private void stun(LivingEntity le, int stunTicks, int nausea, int slow) {
        UUID id = le.getUniqueId();
        if (le instanceof Player) stunned.put(id, System.currentTimeMillis() + stunTicks * 50L);
        else if (le instanceof Mob m) m.setAI(false);
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (le instanceof Mob m && m.isValid()) m.setAI(true);
            if (!le.isValid() || le.isDead()) return;
            le.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, nausea, 0));
            le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slow, 0));
        }, stunTicks);
    }

    private boolean isStunned(Player p) {
        Long u = stunned.get(p.getUniqueId());
        if (u == null) return false;
        if (System.currentTimeMillis() >= u) { stunned.remove(p.getUniqueId()); return false; }
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedPosition() || !isStunned(e.getPlayer())) return;
        Location to = e.getFrom().clone();
        to.setYaw(e.getTo().getYaw());
        to.setPitch(e.getTo().getPitch());
        e.setTo(to);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent e) {
        if (isStunned(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        guards.remove(e.getPlayer().getUniqueId());
        stunned.remove(e.getPlayer().getUniqueId());
    }
}
