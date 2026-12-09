package dev.netherking.build;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public final class Loot {

    public static final class Pool {
        private final List<Supplier<ItemStack>> items = new ArrayList<>();

        Pool add(Supplier<ItemStack> s) {
            items.add(s);
            return this;
        }

        Pool addAll(Pool other) {
            items.addAll(other.items);
            return this;
        }

        ItemStack at(int i) {
            return items.get(Math.floorMod(i, items.size())).get();
        }

        int size() {
            return items.size();
        }
    }

    private Loot() {
    }

    public static void fill(Inventory inv, Pool pool, int offset) {
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pool.at(offset + i));
    }

    private static Supplier<ItemStack> stack(Material m, int amount) {
        return () -> new ItemStack(m, Math.min(amount, m.getMaxStackSize()));
    }

    private static Supplier<ItemStack> gear(Material m, Object... ench) {
        return () -> {
            ItemStack it = new ItemStack(m);
            ItemMeta meta = it.getItemMeta();
            for (int i = 0; i < ench.length; i += 2) meta.addEnchant((Enchantment) ench[i], (Integer) ench[i + 1], true);
            it.setItemMeta(meta);
            return it;
        };
    }

    private static Supplier<ItemStack> potion(Material form, PotionType type) {
        return () -> {
            ItemStack it = new ItemStack(form);
            PotionMeta meta = (PotionMeta) it.getItemMeta();
            meta.setBasePotionType(type);
            it.setItemMeta(meta);
            return it;
        };
    }

    private static Pool armor() {
        Pool p = new Pool();
        Enchantment[] prot = {Enchantment.PROTECTION, Enchantment.BLAST_PROTECTION, Enchantment.FIRE_PROTECTION, Enchantment.PROJECTILE_PROTECTION};
        for (Enchantment pr : prot) {
            p.add(gear(Material.NETHERITE_HELMET, pr, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1, Enchantment.RESPIRATION, 3, Enchantment.AQUA_AFFINITY, 1));
            p.add(gear(Material.NETHERITE_CHESTPLATE, pr, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1, Enchantment.THORNS, 3));
            p.add(gear(Material.NETHERITE_LEGGINGS, pr, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1, Enchantment.SWIFT_SNEAK, 3));
            p.add(gear(Material.NETHERITE_BOOTS, pr, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1, Enchantment.FEATHER_FALLING, 4, Enchantment.DEPTH_STRIDER, 3, Enchantment.SOUL_SPEED, 3));
        }
        p.add(gear(Material.ELYTRA, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.SHIELD, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.TURTLE_HELMET, Enchantment.PROTECTION, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1, Enchantment.RESPIRATION, 3));
        return p;
    }

    private static Pool weapons() {
        Pool p = new Pool();
        p.add(gear(Material.NETHERITE_SWORD, Enchantment.SHARPNESS, 5, Enchantment.LOOTING, 3, Enchantment.FIRE_ASPECT, 2, Enchantment.SWEEPING_EDGE, 3, Enchantment.KNOCKBACK, 2, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_AXE, Enchantment.SHARPNESS, 5, Enchantment.EFFICIENCY, 5, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.MACE, Enchantment.DENSITY, 5, Enchantment.WIND_BURST, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.TRIDENT, Enchantment.LOYALTY, 3, Enchantment.IMPALING, 5, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.TRIDENT, Enchantment.RIPTIDE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.BOW, Enchantment.POWER, 5, Enchantment.PUNCH, 2, Enchantment.FLAME, 1, Enchantment.INFINITY, 1, Enchantment.UNBREAKING, 3));
        p.add(gear(Material.BOW, Enchantment.POWER, 5, Enchantment.PUNCH, 2, Enchantment.FLAME, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.CROSSBOW, Enchantment.QUICK_CHARGE, 3, Enchantment.PIERCING, 4, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.CROSSBOW, Enchantment.QUICK_CHARGE, 3, Enchantment.MULTISHOT, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        return p;
    }

    private static Pool tools() {
        Pool p = new Pool();
        p.add(gear(Material.NETHERITE_PICKAXE, Enchantment.EFFICIENCY, 5, Enchantment.FORTUNE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_PICKAXE, Enchantment.EFFICIENCY, 5, Enchantment.SILK_TOUCH, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_SHOVEL, Enchantment.EFFICIENCY, 5, Enchantment.FORTUNE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_SHOVEL, Enchantment.EFFICIENCY, 5, Enchantment.SILK_TOUCH, 1, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_HOE, Enchantment.EFFICIENCY, 5, Enchantment.FORTUNE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.NETHERITE_AXE, Enchantment.EFFICIENCY, 5, Enchantment.FORTUNE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.FISHING_ROD, Enchantment.LUCK_OF_THE_SEA, 3, Enchantment.LURE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.SHEARS, Enchantment.EFFICIENCY, 5, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        return p;
    }

    private static Pool potions() {
        Pool p = new Pool();
        PotionType[] types = {PotionType.STRONG_STRENGTH, PotionType.STRONG_SWIFTNESS, PotionType.STRONG_HEALING,
                PotionType.LONG_FIRE_RESISTANCE, PotionType.STRONG_REGENERATION, PotionType.LONG_NIGHT_VISION,
                PotionType.LONG_SLOW_FALLING, PotionType.LONG_WATER_BREATHING, PotionType.STRONG_TURTLE_MASTER,
                PotionType.LONG_INVISIBILITY, PotionType.STRONG_LEAPING};
        for (PotionType t : types) {
            p.add(potion(Material.POTION, t));
            p.add(potion(Material.SPLASH_POTION, t));
        }
        PotionType[] offense = {PotionType.STRONG_HARMING, PotionType.STRONG_POISON, PotionType.STRONG_SLOWNESS, PotionType.LONG_WEAKNESS};
        for (PotionType t : offense) {
            p.add(potion(Material.SPLASH_POTION, t));
            p.add(potion(Material.LINGERING_POTION, t));
        }
        return p;
    }

    private static Pool food() {
        Pool p = new Pool();
        p.add(stack(Material.ENCHANTED_GOLDEN_APPLE, 64));
        p.add(stack(Material.GOLDEN_APPLE, 64));
        p.add(stack(Material.GOLDEN_CARROT, 64));
        p.add(stack(Material.COOKED_BEEF, 64));
        p.add(stack(Material.COOKED_PORKCHOP, 64));
        p.add(stack(Material.COOKED_MUTTON, 64));
        p.add(stack(Material.BAKED_POTATO, 64));
        p.add(stack(Material.EXPERIENCE_BOTTLE, 64));
        p.add(stack(Material.EXPERIENCE_BOTTLE, 64));
        return p;
    }

    private static Pool materials() {
        Pool p = new Pool();
        Material[] mats = {Material.NETHERITE_INGOT, Material.NETHERITE_BLOCK, Material.DIAMOND, Material.DIAMOND_BLOCK,
                Material.ANCIENT_DEBRIS, Material.NETHERITE_SCRAP, Material.EMERALD_BLOCK, Material.GOLD_BLOCK,
                Material.IRON_BLOCK, Material.NETHER_STAR, Material.BLAZE_ROD, Material.OBSIDIAN, Material.BEACON,
                Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, Material.QUARTZ_BLOCK, Material.LAPIS_BLOCK, Material.REDSTONE_BLOCK};
        for (Material m : mats) p.add(stack(m, 64));
        return p;
    }

    private static Pool combat() {
        Pool p = new Pool();
        Material[] mats = {Material.ARROW, Material.SPECTRAL_ARROW, Material.FIREWORK_ROCKET, Material.END_CRYSTAL,
                Material.WIND_CHARGE, Material.TOTEM_OF_UNDYING, Material.RESPAWN_ANCHOR, Material.GLOWSTONE, Material.ENDER_PEARL};
        for (Material m : mats) p.add(stack(m, 64));
        for (Material m : mats) p.add(stack(m, 64));
        p.add(gear(Material.SHIELD, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        p.add(gear(Material.ELYTRA, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1));
        return p;
    }

    private static Pool trims() {
        Pool p = new Pool();
        for (Material m : Material.values()) {
            if (!m.isLegacy() && (m.name().endsWith("_ARMOR_TRIM_SMITHING_TEMPLATE")))
                p.add(stack(m, 64));
        }
        Material[] trimMats = {Material.AMETHYST_SHARD, Material.COPPER_INGOT, Material.QUARTZ, Material.REDSTONE,
                Material.LAPIS_LAZULI, Material.EMERALD, Material.DIAMOND, Material.GOLD_INGOT, Material.IRON_INGOT,
                Material.NETHERITE_INGOT};
        for (Material m : trimMats) p.add(stack(m, 64));
        Material resin = Material.matchMaterial("RESIN_BRICK");
        if (resin != null) p.add(stack(resin, 64));
        return p;
    }

    private static Pool building() {
        Pool p = new Pool();
        Material[] mats = {Material.COBWEB, Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.BLACKSTONE,
                Material.POLISHED_BLACKSTONE_BRICKS, Material.NETHERRACK, Material.CRIMSON_PLANKS, Material.WARPED_PLANKS,
                Material.CRIMSON_STEM, Material.WARPED_STEM, Material.SHROOMLIGHT, Material.GLOWSTONE, Material.NETHER_BRICKS,
                Material.RED_NETHER_BRICKS, Material.SCAFFOLDING, Material.DEEPSLATE_BRICKS, Material.BASALT, Material.TNT,
                Material.ENDER_PEARL, Material.COBWEB, Material.WATER_BUCKET, Material.LAVA_BUCKET};
        for (Material m : mats) p.add(stack(m, 64));
        return p;
    }

    public static Pool pool(int sector) {
        return switch (sector) {
            case 0 -> armor();
            case 1 -> new Pool().addAll(weapons()).addAll(tools());
            case 3 -> potions();
            case 4 -> food();
            case 5 -> materials();
            case 6 -> combat().addAll(trims());
            default -> building();
        };
    }
}
