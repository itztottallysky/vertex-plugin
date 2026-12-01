package com.lifestealsmp.rules;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * TNT minecarts:
 *  - one cart: explosion damage buffed (26%)
 *  - 2+ carts on the same rail block: buff removed; every extra cart lowers damage by 4% until total power
 *    reaches 71%, then every further cart raises it by 2%
 *  - MORE than 45 carts on one rail block: the stack infuses and explodes by itself after a random 7-27 minutes
 */
public final class TntCartRules implements Listener {
    private final LifestealSMP pl;
    private final NamespacedKey stackKey, infuseKey;
    private final Random rnd = new Random();

    public TntCartRules(LifestealSMP pl) {
        this.pl = pl;
        this.stackKey = new NamespacedKey(pl, "cart_stack");
        this.infuseKey = new NamespacedKey(pl, "cart_infuse_at");
        Bukkit.getScheduler().runTaskTimer(pl, this::scan, 40L, 20L);
    }

    /** Once a second: count carts per rail block, remember the stack size on each cart, handle infusing. */
    private void scan() {
        FileConfiguration c = pl.getConfig();
        int threshold = c.getInt("tnt-minecart.infuse-threshold", 45);
        int minM = c.getInt("tnt-minecart.infuse-min-minutes", 7), maxM = Math.max(minM, c.getInt("tnt-minecart.infuse-max-minutes", 27));
        long now = System.currentTimeMillis();
        List<ExplosiveMinecart> boom = new ArrayList<>();

        for (World w : Bukkit.getWorlds()) {
            Map<String, List<ExplosiveMinecart>> groups = new HashMap<>();
            for (ExplosiveMinecart m : w.getEntitiesByClass(ExplosiveMinecart.class)) {
                Location l = m.getLocation();
                groups.computeIfAbsent(l.getBlockX() + ";" + l.getBlockY() + ";" + l.getBlockZ(), k -> new ArrayList<>()).add(m);
            }
            for (List<ExplosiveMinecart> g : groups.values()) {
                int n = g.size();
                Long at = null;
                for (ExplosiveMinecart m : g) {
                    PersistentDataContainer pdc = m.getPersistentDataContainer();
                    pdc.set(stackKey, PersistentDataType.INTEGER, n);
                    Long own = pdc.get(infuseKey, PersistentDataType.LONG);
                    if (own != null && (at == null || own < at)) at = own;
                }
                if (n > threshold) {
                    boolean fresh = at == null;
                    if (fresh) at = now + (minM + rnd.nextInt(maxM - minM + 1)) * 60_000L + rnd.nextInt(60_000);
                    for (ExplosiveMinecart m : g) m.getPersistentDataContainer().set(infuseKey, PersistentDataType.LONG, at);
                    Location loc = g.get(0).getLocation().add(0, 1, 0);
                    if (fresh) {
                        w.playSound(loc, Sound.ENTITY_TNT_PRIMED, 1f, 0.5f);
                        for (Player p : w.getPlayers())
                            if (p.getLocation().distance(loc) < 24) Msg.send(p, "<red>The stacked TNT minecarts begin to hiss...</red> <gray>They are unstable.");
                    }
                    w.spawnParticle(Particle.FLAME, loc, 8, 0.3, 0.3, 0.3, 0.01);
                }
                if (at != null && at <= now) boom.addAll(g);
            }
        }
        for (ExplosiveMinecart m : boom) if (m.isValid()) m.explode();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof ExplosiveMinecart m)) return;
        Integer st = m.getPersistentDataContainer().get(stackKey, PersistentDataType.INTEGER);
        int n = st == null ? 1 : st;
        FileConfiguration c = pl.getConfig();
        e.setDamage(e.getDamage() * multiplier(n, c));
    }

    /** n=1: +26%. n>=2: 100% minus 4% per extra cart down to a 71% floor, then +2% per further cart. */
    static double multiplier(int n, FileConfiguration c) {
        if (n <= 1) return 1.0 + c.getDouble("tnt-minecart.damage-buff-percent", 26) / 100.0;
        double step = c.getDouble("tnt-minecart.stack-step-down-percent", 4);
        double floor = c.getDouble("tnt-minecart.stack-floor-percent", 71);
        double rise = c.getDouble("tnt-minecart.stack-rise-per-cart-percent", 2);
        double down = 100.0 - step * (n - 1);
        if (down > floor) return down / 100.0;
        int nFloor = (int) Math.ceil((100.0 - floor) / step) + 1;     // first stack size that reaches the floor
        return (floor + rise * Math.max(0, n - nFloor)) / 100.0;
    }
}
