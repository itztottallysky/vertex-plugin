package com.lifestealsmp.rules;

import com.lifestealsmp.LifestealSMP;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.RespawnAnchor;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** End crystal and respawn anchor explosions deal extra damage (46% by default). */
public final class ExplosiveBuffs implements Listener {
    private record Blast(Location loc, long at) {}

    private final LifestealSMP pl;
    private final List<Blast> anchorBlasts = new ArrayList<>();

    public ExplosiveBuffs(LifestealSMP pl) { this.pl = pl; }

    /** Remember when a charged anchor is about to explode (used outside the Nether). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnchorUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Block b = e.getClickedBlock();
        if (b.getType() != Material.RESPAWN_ANCHOR || !(b.getBlockData() instanceof RespawnAnchor ra)) return;
        ItemStack it = e.getItem();
        boolean charging = it != null && it.getType() == Material.GLOWSTONE && ra.getCharges() < ra.getMaximumCharges();
        if (charging || ra.getCharges() == 0 || b.getWorld().isRespawnAnchorWorks()) return;
        anchorBlasts.add(new Blast(b.getLocation().add(0.5, 0.5, 0.5), System.currentTimeMillis()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        double mult = 1.0;
        if (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
            && e instanceof EntityDamageByEntityEvent be && be.getDamager() instanceof EnderCrystal) {
            mult = 1.0 + pl.getConfig().getDouble("explosives.end-crystal-damage-buff-percent", 46) / 100.0;
        } else if (e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            long now = System.currentTimeMillis();
            anchorBlasts.removeIf(b -> now - b.at() > 1500);
            for (Blast b : anchorBlasts)
                if (b.loc().getWorld().equals(e.getEntity().getWorld()) && b.loc().distance(e.getEntity().getLocation()) <= 12) {
                    mult = 1.0 + pl.getConfig().getDouble("explosives.respawn-anchor-damage-buff-percent", 46) / 100.0;
                    break;
                }
        }
        if (mult != 1.0) e.setDamage(e.getDamage() * mult);
    }
}
