package com.lifestealsmp.abilities;

import com.lifestealsmp.LifestealSMP;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Weapon effect stacking. A boost adds levels ON TOP of the effect the player already has (potion, Strength SMP level...),
 * can go past vanilla maximums (Speed III, Strength IV...), and when it ends the player goes back to the previous level
 * with whatever time that potion still had left.
 */
public final class BoostManager implements Listener {
    private static final class Boost {
        int baseAmp = -1, bonus, baseLeftTicks;
        boolean baseInfinite, ambient;
        long baseAt, expiresAt;
    }

    private final LifestealSMP pl;
    private final Map<UUID, Map<PotionEffectType, Boost>> boosts = new HashMap<>();

    public BoostManager(LifestealSMP pl) {
        this.pl = pl;
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 10L, 10L);
    }

    public boolean active(Player p, PotionEffectType t) {
        Map<PotionEffectType, Boost> m = boosts.get(p.getUniqueId());
        return m != null && m.containsKey(t);
    }

    /** +levels on top of the current effect for `seconds`. Calling again stacks more levels and restarts the timer. */
    public void add(Player p, PotionEffectType type, int levels, int seconds) {
        long now = System.currentTimeMillis();
        Map<PotionEffectType, Boost> m = boosts.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
        Boost b = m.get(type);
        if (b == null) {
            b = new Boost();
            PotionEffect cur = p.getPotionEffect(type);
            if (cur != null) {
                b.baseAmp = cur.getAmplifier();
                b.baseInfinite = cur.getDuration() == PotionEffect.INFINITE_DURATION;
                b.baseLeftTicks = cur.getDuration();
                b.baseAt = now;
                b.ambient = cur.isAmbient();
            }
            m.put(type, b);
        }
        if (type == PotionEffectType.STRENGTH) {      // the Strength SMP level can change mid-boost (a kill), keep the base in sync
            int s = pl.players.get(p.getUniqueId()).strength;
            int life = s >= 1 ? s - 1 : -1;
            if (life >= 0 && life >= b.baseAmp) { b.baseAmp = life; b.baseInfinite = true; }
        }
        b.bonus += levels;
        b.expiresAt = now + seconds * 1000L;
        p.addPotionEffect(new PotionEffect(type, seconds * 20, Math.max(0, b.baseAmp + b.bonus), b.ambient, true, true));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Map<PotionEffectType, Boost>>> it = boosts.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Map<PotionEffectType, Boost>> en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null || !p.isOnline()) { it.remove(); continue; }
            en.getValue().entrySet().removeIf(be -> {
                Boost b = be.getValue();
                if (now < b.expiresAt) return p.getPotionEffect(be.getKey()) == null;   // effect vanished early (milk...): just drop the record
                restore(p, be.getKey(), b, now);
                return true;
            });
            if (en.getValue().isEmpty()) it.remove();
        }
    }

    private void restore(Player p, PotionEffectType type, Boost b, long now) {
        p.removePotionEffect(type);
        if (b.baseAmp >= 0) {
            if (b.baseInfinite) {
                p.addPotionEffect(new PotionEffect(type, PotionEffect.INFINITE_DURATION, b.baseAmp, b.ambient, true, true));
            } else {
                int left = b.baseLeftTicks - (int) ((now - b.baseAt) / 50);
                if (left > 0) p.addPotionEffect(new PotionEffect(type, left, b.baseAmp, b.ambient, true, true));
            }
        }
        if (type == PotionEffectType.STRENGTH) Bukkit.getScheduler().runTask(pl, () -> pl.life.applyStrength(p));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Map<PotionEffectType, Boost> m = boosts.remove(e.getPlayer().getUniqueId());
        if (m == null) return;
        long now = System.currentTimeMillis();
        for (Map.Entry<PotionEffectType, Boost> en : m.entrySet()) restore(e.getPlayer(), en.getKey(), en.getValue(), now);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        boosts.remove(e.getEntity().getUniqueId());
    }
}
