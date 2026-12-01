package com.lifestealsmp.dungeon;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.DataStore;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.core.PlayerStore;
import com.lifestealsmp.items.Items;
import com.lifestealsmp.world.Builder;
import com.lifestealsmp.world.Hunts;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.block.BlockFace;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/**
 * The four lairs (own void world). Flow: countdown -> 4 army waves -> boss -> final boss -> weapon (100%).
 */
public final class LairManager implements Listener {
    enum State { IDLE, COUNTDOWN, ACTIVE, ENDING }

    static final int LAST_STAGE = 5;

    static final class Lair {
        final Hunts.Hunt h;
        final int idx;
        State st = State.IDLE;
        final Set<UUID> party = new HashSet<>(), alive = new HashSet<>(), mobs = new HashSet<>();
        final Map<UUID, Double> dmg = new HashMap<>();
        UUID lastHitter, throneFrame;
        boolean claimed;
        int stage, timer, rest = -1, total = 1;
        long cooldownUntil;
        BossBar bar;
        boolean built;
        Location center, spawn, spectate;

        Lair(Hunts.Hunt h, int idx) { this.h = h; this.idx = idx; }
    }

    public static final class VoidGen extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World w, Random r) { return new Location(w, 0.5, 101, 0.5); }
    }

    private final LifestealSMP pl;
    private final Map<String, Lair> lairs = new LinkedHashMap<>();
    private final Random rnd = new Random();
    private final NamespacedKey lairKey, roleKey, throneKey;
    private World world;

    public LairManager(LifestealSMP pl) {
        this.pl = pl;
        this.lairKey = new NamespacedKey(pl, "lair");
        this.roleKey = new NamespacedKey(pl, "role");
        this.throneKey = new NamespacedKey(pl, "throne");
    }

    private FileConfiguration cfg() { return pl.getConfig(); }

    // ------------------------------------------------------------ setup
    public void init() {
        WorldCreator wc = new WorldCreator(cfg().getString("lair.world-name", "lifesteal_lairs"))
            .environment(World.Environment.NORMAL).generator(new VoidGen()).generateStructures(false);
        world = Bukkit.createWorld(wc);
        if (world == null) { pl.getLogger().severe("Could not create the lair world!"); return; }
        world.setSpawnLocation(0, 101, 0);
        for (int i = 0; i < Hunts.ALL.size(); i++) {
            Hunts.Hunt h = Hunts.ALL.get(i);
            Lair L = new Lair(h, i);
            L.built = pl.data.yaml().getBoolean("lairs." + h.id() + ".built");
            L.center = new Location(world, i * 1000 + 0.5, 101, 0.5);
            L.spawn = new Location(world, i * 1000 + 0.5, 101, 26.5, 180f, 0f);
            L.spectate = new Location(world, i * 1000 + 0.5, 112, 0.5);
            lairs.put(h.id(), L);
            if (pl.data.yaml().getBoolean("lairs." + h.id() + ".dirty")) rebuild(L);
        }
        Bukkit.getScheduler().runTaskTimer(pl, this::tick, 20L, 20L);
    }

    public void buildAll(Runnable done) {
        if (world == null) { if (done != null) done.run(); return; }
        List<Builder> bl = new ArrayList<>();
        List<Lair> targets = new ArrayList<>();
        for (Lair L : lairs.values()) if (!L.built) { bl.add(arena(L, false)); targets.add(L); }
        Builder.runAll(pl, bl, () -> {
            for (Lair L : targets) { L.built = true; pl.data.yaml().set("lairs." + L.h.id() + ".built", true); }
            pl.data.save();
            if (done != null) done.run();
        });
    }

    private Builder arena(Lair L, boolean clear) {
        Hunts.Hunt h = L.h;
        int R = 30;
        Builder b = new Builder(world, L.idx * 1000, 100, 0);
        if (clear) b.fill(-R - 3, 1, -R - 3, R + 3, 20, R + 3, Material.AIR);   // wipes player-placed blocks, water, cobwebs
        b.cyl(0, -3, 0, R + 2, 3, h.wall()).disc(0, 0, 0, R, h.floor()).disc(0, 0, 0, 6, h.accent());
        b.ring(0, 1, 0, R + 1, 17, h.wall()).disc(0, 18, 0, R + 1, h.wall());
        for (int k = 0; k < 8; k++) {
            int x = (int) Math.round(Math.cos(k * Math.PI / 4) * 20), z = (int) Math.round(Math.sin(k * Math.PI / 4) * 20);
            b.fill(x, 1, z, x + 1, 12, z + 1, h.wall()).set(x, 13, z, h.light());
        }
        for (int x = -24; x <= 24; x += 8) for (int z = -24; z <= 24; z += 8)
            if (Math.sqrt(x * x + z * z) < R - 2) b.set(x, 18, z, h.light()).set(x, 0, z, h.light());
        return b;
    }

    public Location spawnOf(String huntId) {
        Lair L = lairs.get(huntId);
        return L == null ? null : L.spawn.clone().subtract(0, 1, 0);
    }

    public boolean inLair(Player p) { return world != null && p.getWorld().equals(world); }

    private Lair lairOf(Player p) {
        for (Lair L : lairs.values()) if (L.party.contains(p.getUniqueId())) return L;
        return null;
    }

    public void reset(String huntId) {
        Lair L = lairs.get(huntId);
        if (L == null) return;
        L.cooldownUntil = 0;
        if (L.st != State.IDLE) finish(L, false);
    }

    public void shutdown() {
        for (Lair L : lairs.values()) {
            if (L.st == State.IDLE) continue;
            for (UUID id : new ArrayList<>(L.mobs)) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
            exit(L, false);
        }
    }

    // ------------------------------------------------------------ starting a run
    public boolean start(Player opener, Hunts.Hunt h, List<Player> partyIn) {
        Lair L = lairs.get(h.id());
        if (world == null || L == null) { Msg.send(opener, "<red>The lair world is unavailable."); return false; }
        if (!L.built) { Msg.send(opener, "<yellow>The lair is still being built. Try again in a moment."); buildAll(null); return false; }
        if (L.st == State.ENDING) { Msg.send(opener, "<yellow>The lair is resetting. Try again in a few seconds."); return false; }
        if (L.st != State.IDLE) { Msg.send(opener, "<red>Another party is inside this lair right now."); return false; }
        long now = System.currentTimeMillis();
        if (now < L.cooldownUntil) {
            Msg.send(opener, "<red>The lair is quiet. It stirs again in <yellow>" + ((L.cooldownUntil - now) / 60000 + 1) + " min</yellow>.");
            return false;
        }
        int max = cfg().getInt("lair.max-players", 6);
        List<Player> party = partyIn.size() > max ? new ArrayList<>(partyIn.subList(0, max)) : partyIn;
        L.party.clear(); L.alive.clear(); L.mobs.clear(); L.dmg.clear(); L.lastHitter = null;
        L.stage = 0; L.rest = -1;
        L.timer = cfg().getInt("lair.countdown-seconds", 25);
        L.st = State.COUNTDOWN;
        L.claimed = false;
        L.throneFrame = null;
        pl.data.yaml().set("lairs." + h.id() + ".dirty", true);
        pl.data.save();
        L.bar = BossBar.bossBar(Msg.raw("<" + h.color() + "><bold>" + h.name() + "</bold></" + h.color() + ">"), 1f, barColor(h), BossBar.Overlay.PROGRESS);
        for (Player p : party) {
            L.party.add(p.getUniqueId());
            L.alive.add(p.getUniqueId());
            p.teleport(L.spawn);
            p.setFallDistance(0);
            p.setFoodLevel(20);
            AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
            if (a != null) p.setHealth(a.getValue());
            p.showBossBar(L.bar);
            p.showTitle(Title.title(Msg.raw("<" + h.color() + ">" + h.name()), Msg.raw("<gray>Prepare yourselves...")));
            p.playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 0.8f);
        }
        msg(L, "<gray>The seal shatters. <red>4 waves</red>, a <red>boss</red> and a <dark_red>final boss</dark_red> stand between you and the weapon. Dying still costs hearts!");
        return true;
    }

    private static BossBar.Color barColor(Hunts.Hunt h) {
        return switch (h.id()) {
            case "ember" -> BossBar.Color.RED;
            case "void" -> BossBar.Color.PURPLE;
            case "tide" -> BossBar.Color.BLUE;
            default -> BossBar.Color.WHITE;
        };
    }

    private void msg(Lair L, String m) {
        for (UUID id : L.party) { Player p = Bukkit.getPlayer(id); if (p != null) Msg.send(p, m); }
    }

    // ------------------------------------------------------------ main loop (1/s)
    private void tick() {
        if (world != null) world.setTime(18000);
        for (Lair L : lairs.values()) {
            if (L.st == State.IDLE || L.st == State.ENDING) continue;
            try { tickLair(L); } catch (Exception ex) { pl.getLogger().warning("Lair tick error: " + ex); }
        }
    }

    private void tickLair(Lair L) {
        L.alive.removeIf(id -> {
            Player p = Bukkit.getPlayer(id);
            return p == null || !p.isOnline() || p.isDead() || !p.getWorld().equals(world) || p.getGameMode() == GameMode.SPECTATOR;
        });
        if (L.alive.isEmpty()) { finish(L, false); return; }

        if (L.st == State.COUNTDOWN) {
            L.timer--;
            L.bar.name(Msg.raw("<" + L.h.color() + "><bold>" + L.h.name() + "</bold></" + L.h.color() + "> <gray>begins in " + L.timer + "s"));
            if (L.timer <= 0) { L.st = State.ACTIVE; L.stage = 0; L.rest = -1; spawnStage(L); }
            return;
        }

        L.mobs.removeIf(id -> { Entity e = Bukkit.getEntity(id); return e == null || e.isDead() || !e.isValid(); });
        for (UUID id : L.mobs) {
            Entity e = Bukkit.getEntity(id);
            if (e == null) continue;
            Location c = L.center;
            if (Math.hypot(e.getLocation().getX() - c.getX(), e.getLocation().getZ() - c.getZ()) > 33 || e.getLocation().getY() > c.getY() + 17 || e.getLocation().getY() < c.getY() - 5)
                e.teleport(c.clone().add(rnd.nextInt(11) - 5, 0, rnd.nextInt(11) - 5));
            if (e instanceof Mob m && (m.getTarget() == null || m.getTarget().isDead())) m.setTarget(randomAlive(L));
        }
        L.bar.progress(Math.max(0f, Math.min(1f, L.mobs.size() / (float) Math.max(1, L.total))));

        if (L.mobs.isEmpty()) {
            if (L.rest < 0) {
                if (L.stage >= LAST_STAGE) { finish(L, true); return; }
                L.rest = cfg().getInt("lair.rest-seconds", 8);
                msg(L, "<green>Cleared!</green> <gray>Next wave in " + L.rest + "s...");
                if (cfg().getBoolean("lair.rest-regen", true))
                    for (UUID id : L.alive) {
                        Player p = Bukkit.getPlayer(id);
                        AttributeInstance a = p == null ? null : p.getAttribute(Attribute.MAX_HEALTH);
                        if (a != null) p.setHealth(Math.min(a.getValue(), p.getHealth() + 6));
                    }
            } else if (--L.rest <= 0) {
                L.stage++;
                L.rest = -1;
                spawnStage(L);
            }
        }
    }

    private Player randomAlive(Lair L) {
        List<Player> l = new ArrayList<>();
        for (UUID id : L.alive) { Player p = Bukkit.getPlayer(id); if (p != null) l.add(p); }
        return l.isEmpty() ? null : l.get(rnd.nextInt(l.size()));
    }

    // ------------------------------------------------------------ spawning
    private void spawnStage(Lair L) {
        Hunts.Hunt h = L.h;
        int n = Math.max(1, L.party.size());
        double scale = 1 + cfg().getDouble("lair.party-scaling", 0.4) * (n - 1);
        double mm = cfg().getDouble("lair.mob-health-multiplier", 1), md = cfg().getDouble("lair.mob-damage-multiplier", 1);
        double bm = cfg().getDouble("lair.boss-health-multiplier", 1), bd = cfg().getDouble("lair.boss-damage-multiplier", 1);
        int st = L.stage;
        String title, sub;
        if (st < 4) {
            int count = (int) Math.round((6 + st * 3) * scale);
            for (int i = 0; i < count; i++)
                spawnLairMob(L, h.army()[i % h.army().length], h.name() + " Soldier", (24 + 12 * st) * mm, (5 + 1.5 * st) * md, 1.0, st, 0);
            title = "<" + h.color() + ">Wave " + (st + 1) + " / 4";
            sub = "<gray>" + count + " enemies";
        } else {
            boolean fin = st == 5;
            int adds = (int) Math.round((fin ? 8 : 6) * scale);
            for (int i = 0; i < adds; i++)
                spawnLairMob(L, h.army()[i % h.army().length], h.name() + " Elite", (fin ? 60 : 48) * mm, (fin ? 11 : 9) * md, 1.0, 3, 0);
            spawnLairMob(L, fin ? h.finalBoss() : h.boss(), fin ? h.finalName() : h.bossName(),
                (fin ? 1000 : 450) * bm * scale, (fin ? 22 : 16) * bd, fin ? 2.4 : 1.8, 4, fin ? 2 : 1);
            title = fin ? "<dark_red><bold>FINAL BOSS" : "<red><bold>BOSS";
            sub = "<gray>" + (fin ? h.finalName() : h.bossName());
        }
        L.total = Math.max(1, L.mobs.size());
        L.bar.name(Msg.raw("<" + h.color() + "><bold>" + h.name() + "</bold></" + h.color() + "> <gray>- " + Msg.esc(sub.replaceAll("<[^>]+>", ""))));
        for (UUID id : L.party) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.showTitle(Title.title(Msg.raw(title), Msg.raw(sub)));
                p.playSound(p.getLocation(), st >= 4 ? Sound.ENTITY_WITHER_SPAWN : Sound.EVENT_RAID_HORN, 0.7f, 1f);
            }
        }
    }

    private void spawnLairMob(Lair L, EntityType t, String name, double hp, double dmg, double size, int tier, int role) {
        double ang = rnd.nextDouble() * Math.PI * 2, rad = 12 + rnd.nextDouble() * 8;
        Location l = L.center.clone().add(Math.cos(ang) * rad, (t == EntityType.BLAZE || t == EntityType.VEX || t == EntityType.PHANTOM) ? 3 : 0, Math.sin(ang) * rad);
        LivingEntity e = mob(l, t, name, hp, dmg, size, tier, role > 0);
        if (e == null) return;
        e.getPersistentDataContainer().set(lairKey, PersistentDataType.STRING, L.h.id());
        e.getPersistentDataContainer().set(roleKey, PersistentDataType.INTEGER, role);
        e.setPersistent(false);
        e.setRemoveWhenFarAway(false);
        Player target = randomAlive(L);
        if (target != null) {
            if (e instanceof Mob m) m.setTarget(target);
            if (e instanceof Warden w) w.setAnger(target, 150);
        }
        L.mobs.add(e.getUniqueId());
    }

    /** Spawns a strengthened mob. Also used for trial-shrine ambushes (not tagged to a lair). */
    private LivingEntity mob(Location l, EntityType t, String name, double hp, double dmg, double size, int tier, boolean boss) {
        Entity en = l.getWorld().spawnEntity(l, t);
        if (!(en instanceof LivingEntity e)) { en.remove(); return null; }
        attr(e, Attribute.MAX_HEALTH, hp);
        e.setHealth(hp);
        attr(e, Attribute.ATTACK_DAMAGE, dmg);
        attr(e, Attribute.SCALE, size);
        if (boss) { attr(e, Attribute.KNOCKBACK_RESISTANCE, 0.6); e.setGlowing(true); }
        e.customName(Msg.raw("<red>" + name));
        e.setCustomNameVisible(boss);
        e.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, PotionEffect.INFINITE_DURATION, 0, true, false));
        if (e instanceof PiglinAbstract pa) pa.setImmuneToZombification(true);
        gear(e, tier, t);
        return e;
    }

    private static void attr(LivingEntity e, Attribute a, double v) {
        AttributeInstance i = e.getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    private static void gear(LivingEntity e, int tier, EntityType t) {
        EntityEquipment q = e.getEquipment();
        if (q == null) return;
        String set = tier >= 4 ? "NETHERITE" : tier == 3 ? "DIAMOND" : tier == 2 ? "DIAMOND" : tier == 1 ? "IRON" : "CHAINMAIL";
        q.setHelmet(new ItemStack(Material.valueOf(set + "_HELMET")));
        q.setChestplate(new ItemStack(Material.valueOf(set + "_CHESTPLATE")));
        q.setLeggings(new ItemStack(Material.valueOf(set + "_LEGGINGS")));
        q.setBoots(new ItemStack(Material.valueOf(set + "_BOOTS")));
        Material wpn = switch (t) {
            case DROWNED -> Material.TRIDENT;
            case PILLAGER -> Material.CROSSBOW;
            case VINDICATOR -> tier >= 2 ? Material.DIAMOND_AXE : Material.IRON_AXE;
            case WITHER_SKELETON -> tier >= 2 ? Material.NETHERITE_SWORD : Material.IRON_SWORD;
            case ZOMBIE -> Material.DIAMOND_SWORD;
            default -> null;
        };
        if (wpn != null) q.setItemInMainHand(new ItemStack(wpn));
        q.setHelmetDropChance(0f); q.setChestplateDropChance(0f); q.setLeggingsDropChance(0f); q.setBootsDropChance(0f);
        q.setItemInMainHandDropChance(0f);
    }

    /** A few guards wake up when a trial shrine is activated. */
    public void spawnAmbush(Hunts.Hunt h, Location around, int power, Player target) {
        World w = around.getWorld();
        int count = 3 + power * 2;
        for (int i = 0; i < count; i++) {
            int x = around.getBlockX() + rnd.nextInt(11) - 5, z = around.getBlockZ() + rnd.nextInt(11) - 5;
            Location l = new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5);
            LivingEntity e = mob(l, h.army()[rnd.nextInt(h.army().length)], h.name() + " Guardian", 22 + power * 8, 4 + power, 1.0, Math.min(power + 1, 3), false);
            if (e != null && target != null && e instanceof Mob m) m.setTarget(target);
        }
    }

    // ------------------------------------------------------------ ending
    private void finish(Lair L, boolean win) {
        if (L.st == State.ENDING) return;
        L.st = State.ENDING;
        for (UUID id : L.mobs) { Entity e = Bukkit.getEntity(id); if (e != null) e.remove(); }
        L.mobs.clear();
        if (world != null)
            for (Entity e : world.getEntities())
                if (e instanceof LivingEntity && !(e instanceof Player) && e.getPersistentDataContainer().has(lairKey)) e.remove();
        if (L.bar != null) {
            for (UUID id : L.party) { Player p = Bukkit.getPlayer(id); if (p != null) p.hideBossBar(L.bar); }
            L.bar = null;
        }
        long now = System.currentTimeMillis();
        int delay;
        if (win) {
            L.cooldownUntil = now + cfg().getLong("lair.respawn-minutes", 120) * 60_000L;
            throne(L);
            long ready = now + cfg().getLong("hunt.map-cooldown-hours", 12) * 3_600_000L;
            for (UUID id : L.party) {
                PlayerStore.PData d = pl.players.get(id);
                d.huntStep.put(L.h.id(), -1);
                d.huntReadyAt.put(L.h.id(), ready);
            }
            pl.players.markDirty();
            delay = cfg().getInt("lair.exit-delay-seconds", 90) * 20;
            msg(L, "<green><bold>VICTORY!</bold></green> <gray>A throne has risen. <yellow>Right-click the item frame</yellow> to claim the weapon. Only ONE of you can. You are taken out in " + (delay / 20) + "s.");
        } else {
            L.cooldownUntil = now + cfg().getLong("lair.fail-cooldown-seconds", 60) * 1000L;
            msg(L, "<red><bold>Your party has fallen.</bold></red> <gray>The lair resets...");
            delay = 100;
        }
        Bukkit.getScheduler().runTaskLater(pl, () -> exit(L, true), delay);
    }

    /** After the final boss: a throne rises with an item frame holding the weapon. Only one player can take it. */
    private void throne(Lair L) {
        Hunts.Hunt h = L.h;
        if (cfg().getBoolean("lair.broadcast-victory", true)) {
            StringBuilder names = new StringBuilder();
            for (UUID id : L.party) { Player p = Bukkit.getPlayer(id); if (p != null) names.append(names.length() > 0 ? ", " : "").append(p.getName()); }
            Bukkit.broadcast(Msg.raw(Msg.PREFIX + "<gold>" + Msg.esc(names.toString()) + "</gold> <gray>defeated the final boss of the <" + h.color() + ">" + h.name() + "</" + h.color() + ">!"));
        }
        if (world == null) return;
        Material stairs = switch (h.id()) {
            case "ember" -> Material.NETHER_BRICK_STAIRS;
            case "void" -> Material.PURPUR_STAIRS;
            case "tide" -> Material.PRISMARINE_BRICK_STAIRS;
            default -> Material.STONE_BRICK_STAIRS;
        };
        Builder b = new Builder(world, L.idx * 1000, 100, 0);
        b.fill(-6, 1, -28, 6, 1, -22, h.accent()).fill(-4, 2, -28, 4, 2, -24, h.accent());
        b.face(0, 3, -26, stairs, BlockFace.SOUTH).set(-1, 3, -26, h.wall()).set(1, 3, -26, h.wall());
        b.fill(-1, 3, -27, 1, 7, -27, h.wall()).fill(-2, 8, -27, 2, 8, -27, h.accent());
        for (int sx : new int[]{-4, 4}) b.fill(sx, 3, -27, sx, 6, -27, h.wall()).set(sx, 7, -27, h.light());
        b.run(pl, () -> {
            ItemStack weapon = Items.create(pl.weaponFor(h));
            ItemFrame f = world.spawn(new Location(world, L.idx * 1000, 105, -26), ItemFrame.class, fr -> {
                fr.setFacingDirection(BlockFace.SOUTH, true);
                fr.setItem(weapon);
                fr.setInvulnerable(true);
                fr.setPersistent(false);
                fr.getPersistentDataContainer().set(throneKey, PersistentDataType.STRING, h.id());
            });
            L.throneFrame = f.getUniqueId();
            for (UUID id : L.party) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) {
                    p.showTitle(Title.title(Msg.raw("<gold><bold>THE THRONE AWAKENS"), Msg.raw("<gray>First to take the weapon keeps it")));
                    p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                }
            }
        });
    }

    private boolean isThrone(ItemFrame f) {
        return f.getPersistentDataContainer().has(throneKey, PersistentDataType.STRING);
    }

    private void claim(Player p, ItemFrame f) {
        String id = f.getPersistentDataContainer().get(throneKey, PersistentDataType.STRING);
        Lair L = id == null ? null : lairs.get(id);
        ItemStack it = f.getItem();
        if (L == null || L.claimed || it.getType() == Material.AIR || !inLair(p)) return;
        L.claimed = true;
        ItemStack given = it.clone();
        Items.give(p, given);
        f.setItem(null);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        Bukkit.broadcast(Msg.raw(Msg.PREFIX + "<gold>" + Msg.esc(p.getName()) + "</gold> <gray>claimed ")
            .append(given.displayName()).append(Msg.raw("<gray> from the <" + L.h.color() + ">" + L.h.name() + "</" + L.h.color() + "> throne!")));
    }

    /** If nobody grabbed the weapon before the lair closes, it goes to the player who dealt the most damage. */
    private void fallbackReward(Lair L) {
        if (L.throneFrame == null) return;
        Entity fe = Bukkit.getEntity(L.throneFrame);
        if (!L.claimed && fe instanceof ItemFrame f && f.getItem().getType() != Material.AIR) {
            UUID pick = null;
            double best = -1;
            for (Map.Entry<UUID, Double> en : L.dmg.entrySet()) {
                Player p = Bukkit.getPlayer(en.getKey());
                if (p != null && p.isOnline() && en.getValue() > best) { best = en.getValue(); pick = en.getKey(); }
            }
            if (pick == null) for (UUID id : L.party) if (Bukkit.getPlayer(id) != null) { pick = id; break; }
            if (pick != null) {
                Player p = Bukkit.getPlayer(pick);
                Items.give(p, f.getItem().clone());
                Bukkit.broadcast(Msg.raw(Msg.PREFIX + "<gray>Nobody claimed the throne in time, so the weapon went to the top damage dealer, <gold>" + Msg.esc(p.getName()) + "</gold>."));
            }
        }
        if (fe != null) fe.remove();
        L.throneFrame = null;
    }

    private void exit(Lair L, boolean rebuild) {
        fallbackReward(L);
        Location out = DataStore.dec(pl.data.yaml().getString("hunts." + L.h.id() + ".gate"));
        out = out != null ? out.add(0.5, 0, 4.5) : Bukkit.getWorlds().get(0).getSpawnLocation();
        for (UUID id : L.party) {
            Player p = Bukkit.getPlayer(id);
            if (p != null && p.isOnline() && !p.isDead() && p.getWorld().equals(world)) {
                p.setGameMode(GameMode.SURVIVAL);
                p.teleport(out);
            }
        }
        if (world != null)
            for (Entity en : world.getEntities())
                if (en instanceof Item && Math.abs(en.getLocation().getX() - L.center.getX()) < 45) en.remove();
        L.party.clear();
        L.alive.clear();
        L.mobs.clear();
        if (rebuild) rebuild(L);
        else L.st = State.IDLE;
    }

    /** Griefing is allowed during a run, so the whole arena is rebuilt (and cleared) after every run. */
    private void rebuild(Lair L) {
        L.st = State.ENDING;
        arena(L, true).run(pl, () -> {
            L.st = State.IDLE;
            pl.data.yaml().set("lairs." + L.h.id() + ".dirty", false);
            pl.data.save();
        });
    }

    // ------------------------------------------------------------ events
    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent e) {
        Lair L = lairOf(e.getEntity());
        if (L != null) L.alive.remove(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Lair L = lairOf(p);
        if (L != null && (L.st == State.ACTIVE || L.st == State.COUNTDOWN)) {
            e.setRespawnLocation(L.spectate);
            Bukkit.getScheduler().runTaskLater(pl, () -> { if (p.isOnline() && lairOf(p) != null) p.setGameMode(GameMode.SPECTATOR); }, 3L);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Lair L = lairOf(e.getPlayer());
        if (L != null) L.alive.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (inLair(p) && lairOf(p) == null) {
            p.setGameMode(GameMode.SURVIVAL);
            p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamageTrack(EntityDamageByEntityEvent e) {
        String id = e.getEntity().getPersistentDataContainer().get(lairKey, PersistentDataType.STRING);
        if (id == null) return;
        Lair L = lairs.get(id);
        Player p = attacker(e);
        if (L == null || p == null) return;
        L.dmg.merge(p.getUniqueId(), e.getFinalDamage(), Double::sum);
        Integer role = e.getEntity().getPersistentDataContainer().get(roleKey, PersistentDataType.INTEGER);
        if (role != null && role == 2) L.lastHitter = p.getUniqueId();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (world == null || !e.getEntity().getWorld().equals(world) || cfg().getBoolean("lair.pvp", true)) return;
        if (e.getEntity() instanceof Player && attacker(e) != null) e.setCancelled(true);
    }

    private Player attacker(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p) return p;
        if (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity().getPersistentDataContainer().has(lairKey)) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent e) {
        if (world != null && e.getLocation().getWorld().equals(world) && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM)
            e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onThroneUse(PlayerInteractEntityEvent e) {
        if (e.getRightClicked() instanceof ItemFrame f && isThrone(f)) { e.setCancelled(true); claim(e.getPlayer(), f); }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onThroneHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof ItemFrame f && isThrone(f)) {
            e.setCancelled(true);
            if (e.getDamager() instanceof Player p) claim(p, f);
        }
    }

    @EventHandler
    public void onThroneBreak(HangingBreakEvent e) {
        if (e.getEntity() instanceof ItemFrame f && isThrone(f)) e.setCancelled(true);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (!cfg().getBoolean("lair.allow-building", true) && inLair(e.getPlayer()) && !e.getPlayer().hasPermission("lifesteal.admin")) e.setCancelled(true);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent e) {
        if (!cfg().getBoolean("lair.allow-building", true) && inLair(e.getPlayer()) && !e.getPlayer().hasPermission("lifesteal.admin")) e.setCancelled(true);
    }
}
