package com.lifestealsmp.world;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;

import java.util.List;

/** The four main structures: each one = a map, a treasure hunt, a lair (army + boss + final boss) and a weapon. */
public final class Hunts {
    private Hunts() {}

    public record Hunt(String id, String name, String color, String weapon, int angle,
                       Material floor, Material wall, Material accent, Material light,
                       EntityType[] army, String bossName, EntityType boss,
                       String finalName, EntityType finalBoss, String[] riddles) {}

    public static final List<Hunt> ALL = List.of(
        new Hunt("ember", "Ember Citadel", "#ff6a00", "emberfang", 45,
            Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, Material.BLACKSTONE, Material.SHROOMLIGHT,
            new EntityType[]{EntityType.BLAZE, EntityType.WITHER_SKELETON, EntityType.PIGLIN_BRUTE, EntityType.ZOGLIN},
            "Warlord Kragg", EntityType.PIGLIN_BRUTE, "Emberlord Vorn", EntityType.WITHER_SKELETON,
            new String[]{
                "Follow the smoldering ash where no tree dares to grow. The first brazier waits.",
                "Embers climb, cinders fall. Seek the next shrine where the wind runs cold.",
                "Two flames have fallen silent. The last guardian watches the horizon.",
                "The citadel's gate burns dark. Gather your warband and break the seal."}),
        new Hunt("void", "Void Sanctum", "#b04bff", "voidstalker", 135,
            Material.END_STONE_BRICKS, Material.PURPUR_BLOCK, Material.OBSIDIAN, Material.SEA_LANTERN,
            new EntityType[]{EntityType.ENDERMAN, EntityType.VEX, EntityType.PHANTOM, EntityType.ENDERMAN},
            "Archmage Zhul", EntityType.EVOKER, "The Hollow King", EntityType.WARDEN,
            new String[]{
                "Where the sky forgets its colour, a pillar hums the first note.",
                "The second voice answers from stone that never saw the sun.",
                "Silence gathers at the third. Listen for the hollow place.",
                "The void gate opens only for those who are many. Bring your party."}),
        new Hunt("tide", "Sunken Temple", "#19b5ff", "aegis", 225,
            Material.PRISMARINE_BRICKS, Material.PRISMARINE, Material.DARK_PRISMARINE, Material.SEA_LANTERN,
            new EntityType[]{EntityType.DROWNED, EntityType.WITCH, EntityType.DROWNED, EntityType.STRAY},
            "Captain Nerith", EntityType.DROWNED, "The Leviathan", EntityType.DROWNED,
            new String[]{
                "The tide left a crown of stone behind. Find where the sea once knelt.",
                "Salt on the wind, a trident's shadow on the ground. The second shrine drinks the light.",
                "Deep calls to deep. The third shrine hides where the waves used to break.",
                "The tide gate waits to be opened. Bring your crew and call the Leviathan."}),
        new Hunt("bastion", "Bastion Keep", "#c9c9d4", "gem", 315,
            Material.STONE_BRICKS, Material.DEEPSLATE_BRICKS, Material.BLACKSTONE, Material.GLOWSTONE,
            new EntityType[]{EntityType.VINDICATOR, EntityType.PILLAGER, EntityType.ZOMBIE, EntityType.VINDICATOR},
            "Warlord Bresk", EntityType.VINDICATOR, "The Siege Colossus", EntityType.RAVAGER,
            new String[]{
                "Banners rot but walls remember. The first watchpost still stands guard.",
                "A broken road leads to the second post. Count your steps by the crows.",
                "The last post looks back at the keep it failed to save.",
                "The bastion gate is shut. Break the seal together, or not at all."})
    );

    public static Hunt get(String id) {
        for (Hunt h : ALL) if (h.id().equalsIgnoreCase(id)) return h;
        return null;
    }

    public static int indexOf(String id) {
        for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).id().equalsIgnoreCase(id)) return i;
        return -1;
    }
}
