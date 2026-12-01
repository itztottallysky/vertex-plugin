package com.lifestealsmp.abilities;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.items.Items;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ability registry, cooldowns and input handling.
 * Each player can pick their own key for every ability (see the LifestealKeybinds plugin). The choice is stored on the
 * player as PDC "lifestealsmp:bind_<abilityId>" = a Trigger name. No choice = the ability's default trigger.
 */
public final class AbilityManager implements Listener {
    public static final Map<String, String> WEAPON_NAMES = Map.of(
        "emberfang", "Emberfang", "voidstalker", "Voidstalker", "aegis", "Aegis of the Deep", "gem", "Vertex Gem");

    public final List<Ability> all = List.of(
        new Ability("blaze_dash", "Blaze Dash", "emberfang", Trigger.SHIFT_RIGHT_CLICK, "abilities.emberfang.blaze-dash.cooldown-seconds",
            "Dash forward, hurting enemies and leaving a fire trail.", "NETHERITE_SWORD"),
        new Ability("phase_shift", "Phase Shift", "voidstalker", Trigger.SHIFT_RIGHT_CLICK, "abilities.voidstalker.phase-shift.cooldown-seconds",
            "Turn invisible and gain a big speed boost.", "NETHERITE_SWORD"),
        new Ability("void_lunge", "Void Lunge", "voidstalker", Trigger.DOUBLE_SNEAK, null,
            "Up to 3 quick lunges forward. No damage.", "NETHERITE_SWORD"),
        new Ability("riptide_slam", "Riptide Slam", "aegis", Trigger.SNEAK_JUMP, "abilities.aegis.riptide-slam.cooldown-seconds",
            "Slam the ground: damage and stun everyone nearby.", "SHIELD"));

    private final LifestealSMP pl;
    private final Map<UUID, Map<String, Long>> cd = new HashMap<>();
    private final Map<UUID, Long> lastFire = new HashMap<>(), lastSneak = new HashMap<>();
    private final Emberfang ember;
    private final Voidstalker voidstalker;
    private final Aegis aegis;

    public AbilityManager(LifestealSMP pl) {
        this.pl = pl;
        this.ember = new Emberfang(pl, this);
        this.voidstalker = new Voidstalker(pl, this);
        this.aegis = new Aegis(pl, this);
        Bukkit.getPluginManager().registerEvents(ember, pl);
        Bukkit.getPluginManager().registerEvents(voidstalker, pl);
        Bukkit.getPluginManager().registerEvents(aegis, pl);
        exportRegistry();
    }

    // ------------------------------------------------------------ helpers
    public boolean holds(Player p, String weapon, boolean offhandToo) {
        if (weapon.equals(Items.id(p.getInventory().getItemInMainHand()))) return true;
        return offhandToo && weapon.equals(Items.id(p.getInventory().getItemInOffHand()));
    }

    /** Enemies = other players (survival/adventure) and hostile mobs. */
    public static boolean enemy(Player self, LivingEntity e) {
        if (e.getUniqueId().equals(self.getUniqueId()) || !e.isValid() || e.isDead()) return false;
        if (e instanceof Player p) return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
        return e instanceof Enemy;
    }

    public long cdLeftMs(Player p, String key) {
        Map<String, Long> m = cd.get(p.getUniqueId());
        return m == null ? 0 : Math.max(0, m.getOrDefault(key, 0L) - System.currentTimeMillis());
    }

    public void startCd(Player p, String key, double seconds) {
        cd.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(key, System.currentTimeMillis() + (long) (seconds * 1000));
    }

    public Trigger bindOf(Player p, Ability a) {
        String v = p.getPersistentDataContainer().get(new NamespacedKey(pl, "bind_" + a.id()), PersistentDataType.STRING);
        return Trigger.parse(v, a.def());
    }

    /** Lets the separate keybinds plugin read the ability list (so new abilities, like the gem's, show up automatically). */
    private void exportRegistry() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("contract", 1);
        for (Trigger t : Trigger.values()) y.set("triggers." + t.name(), t.label);
        for (Ability a : all) {
            String b = "abilities." + a.id() + ".";
            y.set(b + "name", a.name());
            y.set(b + "weapon", a.weapon());
            y.set(b + "weapon-name", WEAPON_NAMES.getOrDefault(a.weapon(), a.weapon()));
            y.set(b + "default", a.def().name());
            y.set(b + "description", a.description());
            y.set(b + "icon", a.icon());
        }
        try {
            pl.getDataFolder().mkdirs();
            y.save(new File(pl.getDataFolder(), "abilities.yml"));
        } catch (IOException ex) {
            pl.getLogger().warning("Could not write abilities.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ firing
    private boolean tryFire(Player p, Trigger t) {
        if (t == Trigger.NONE) return false;
        ItemStack[] hands = {p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand()};
        for (int i = 0; i < 2; i++) {
            String id = Items.id(hands[i]);
            if (id == null || (i == 1 && !"aegis".equals(id))) continue;       // only the shield works from the off hand
            for (Ability a : all)
                if (a.weapon().equals(id) && bindOf(p, a) == t) { fire(p, a); return true; }
        }
        return false;
    }

    private void fire(Player p, Ability a) {
        long now = System.currentTimeMillis();
        if (now - lastFire.getOrDefault(p.getUniqueId(), 0L) < 120) return;     // the same click can arrive twice
        lastFire.put(p.getUniqueId(), now);
        long left = cdLeftMs(p, a.id());
        if (left > 0) {
            p.sendActionBar(Msg.raw("<red>" + a.name() + " <gray>ready in <yellow>" + (left / 1000 + 1) + "s"));
            return;
        }
        boolean ok = switch (a.id()) {
            case "blaze_dash" -> ember.blazeDash(p);
            case "phase_shift" -> voidstalker.phaseShift(p);
            case "void_lunge" -> voidstalker.voidLunge(p);
            case "riptide_slam" -> aegis.riptideSlam(p);
            default -> false;
        };
        if (!ok) return;
        if (a.cooldownPath() != null) startCd(p, a.id(), pl.getConfig().getDouble(a.cooldownPath(), 60));
        if (!a.id().equals("phase_shift") && !a.id().equals("void_lunge")) voidstalker.breakPhase(p);   // other combat actions break Phase Shift
        p.sendActionBar(Msg.raw("<gold>" + a.name() + "!"));
    }

    // ------------------------------------------------------------ inputs
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (e.getHand() == EquipmentSlot.OFF_HAND && !p.getInventory().getItemInMainHand().getType().isAir()) return;   // main-hand event covers both hands
        if (tryFire(p, p.isSneaking() ? Trigger.SHIFT_RIGHT_CLICK : Trigger.RIGHT_CLICK)) e.setCancelled(true);
    }

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        Long last = lastSneak.get(p.getUniqueId());
        if (last != null && now - last <= 350) {
            lastSneak.remove(p.getUniqueId());
            tryFire(p, Trigger.DOUBLE_SNEAK);
        } else {
            lastSneak.put(p.getUniqueId(), now);
        }
    }

    @EventHandler
    public void onJump(PlayerJumpEvent e) {
        if (e.getPlayer().isSneaking() && tryFire(e.getPlayer(), Trigger.SNEAK_JUMP)) e.setCancelled(true);
    }

    @EventHandler
    public void onScroll(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        if (!p.isSneaking()) return;
        int d = Math.floorMod(e.getNewSlot() - e.getPreviousSlot(), 9);
        Trigger t = d == 1 ? Trigger.SHIFT_SCROLL_DOWN : d == 8 ? Trigger.SHIFT_SCROLL_UP : null;
        if (t != null && tryFire(p, t)) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastSneak.remove(e.getPlayer().getUniqueId());
        lastFire.remove(e.getPlayer().getUniqueId());
    }
}
