package com.lifestealsmp.abilities;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Voidstalker: Phase Shift + Void Lunge. */
public final class Voidstalker implements Listener {
    private static final class Window { long start; int used; }

    private final LifestealSMP pl;
    private final AbilityManager mgr;
    private final Map<UUID, Long> phased = new HashMap<>();
    private final Map<UUID, Window> windows = new HashMap<>();

    Voidstalker(LifestealSMP pl, AbilityManager mgr) {
        this.pl = pl;
        this.mgr = mgr;
    }

    private FileConfiguration c() { return pl.getConfig(); }

    // ------------------------------------------------------------ Phase Shift
    public boolean phaseShift(Player p) {
        String b = "abilities.voidstalker.phase-shift.";
        int sec = c().getInt(b + "seconds", 90);
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, sec * 20, 0, true, false, true));
        pl.boosts.add(p, PotionEffectType.SPEED, c().getInt(b + "speed-bonus", 2), sec);
        phased.put(p.getUniqueId(), System.currentTimeMillis() + sec * 1000L);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 0.6f);
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0.2);
        return true;
    }

    /** Ends the invisibility (the Speed boost keeps running until its 90 seconds are up). */
    public void breakPhase(Player p) {
        Long until = phased.remove(p.getUniqueId());
        if (until != null && System.currentTimeMillis() < until) {
            p.removePotionEffect(PotionEffectType.INVISIBILITY);
            p.sendActionBar(Msg.raw("<gray>Phase Shift broken"));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player v) breakPhase(v);
        if (e instanceof EntityDamageByEntityEvent be) {
            if (be.getDamager() instanceof Player a) breakPhase(a);
            else if (be.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player s) breakPhase(s);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player p) breakPhase(p);          // bow or crossbow
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity() instanceof FishHook) return;
        if (e.getEntity().getShooter() instanceof Player p) breakPhase(p);   // ender pearls, tridents, potions, snowballs...
    }

    // ------------------------------------------------------------ Void Lunge
    /** Up to 3 lunges inside one 3-second window; the 45s cooldown starts when the window closes (or after the 3rd lunge). */
    public boolean voidLunge(Player p) {
        String b = "abilities.voidstalker.void-lunge.";
        int max = c().getInt(b + "lunges", 3), windowS = c().getInt(b + "window-seconds", 3);
        double cd = c().getDouble(b + "cooldown-seconds", 45), dist = c().getDouble(b + "distance", 7.0);
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        Window w = windows.get(id);
        if (w != null && now - w.start > windowS * 1000L) { windows.remove(id); w = null; }
        if (w == null) {
            final Window fresh = new Window();
            fresh.start = now;
            windows.put(id, fresh);
            Bukkit.getScheduler().runTaskLater(pl, () -> endWindow(p, fresh, cd), windowS * 20L);
            w = fresh;
        }
        if (w.used >= max) return false;
        w.used++;
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.7f, 1.6f);
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 25, 0.3, 0.6, 0.3, 0.2);
        DashUtil.dash(pl, p, p.getLocation().getDirection(), dist, 3, null);
        if (w.used >= max) endWindow(p, w, cd);
        return true;
    }

    private void endWindow(Player p, Window w, double cd) {
        if (windows.remove(p.getUniqueId(), w)) mgr.startCd(p, "void_lunge", cd);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        phased.remove(e.getPlayer().getUniqueId());
        windows.remove(e.getPlayer().getUniqueId());
    }
}
