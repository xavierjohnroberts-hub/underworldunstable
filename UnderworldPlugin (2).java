package smp.underworld;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

public class UnderworldPlugin extends JavaPlugin implements Listener {
    private World under;
    private NamespacedKey soulKey;
    private final Set<UUID> falling = new HashSet<>();

    @Override
    public void onEnable() {
        soulKey = new NamespacedKey(this, "soul");
        under = new WorldCreator("underworld").environment(World.Environment.NETHER)
                .generator(new Generator()).createWorld();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::hallucinate, 200, 200);
    }

    private void enter(Player p, double x, double z) {
        p.leaveVehicle();
        falling.add(p.getUniqueId());
        p.teleport(new Location(under, x, 200, z, p.getLocation().getYaw(), p.getLocation().getPitch()));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 400, 0));
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Location to = e.getTo();
        World w = to.getWorld();
        if (w != under && w.getEnvironment() == World.Environment.NETHER && to.getY() < -20)
            enter(e.getPlayer(), to.getX(), to.getZ());
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && falling.remove(e.getEntity().getUniqueId()))
            e.setCancelled(true);
    }

    private boolean locked(Player p) {
        if (p.getWorld() != under || p.getGameMode() == GameMode.CREATIVE) return false;
        ItemStack off = p.getInventory().getItemInOffHand();
        if (!off.hasItemMeta()) return true;
        String owner = off.getItemMeta().getPersistentDataContainer().get(soulKey, PersistentDataType.STRING);
        return !p.getUniqueId().toString().equals(owner);
    }

    @EventHandler public void onBreak(BlockBreakEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onEmpty(PlayerBucketEmptyEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onFill(PlayerBucketFillEvent e) { if (locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onBoom(EntityExplodeEvent e) { if (e.getEntity().getWorld() == under) e.blockList().clear(); }
    @EventHandler public void onBedBoom(BlockExplodeEvent e) { if (e.getBlock().getWorld() == under) e.blockList().clear(); }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getLocation().getWorld() == under && e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.NATURAL)
            e.setCancelled(true);
    }

    @EventHandler
    public void onPortal(PlayerPortalEvent e) {
        if (e.getFrom().getWorld() != under) return;
        e.setCancelled(true);
        e.getPlayer().teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        List<String> dead = getConfig().getStringList("dead");
        String id = e.getEntity().getUniqueId().toString();
        if (!dead.contains(id)) {
            dead.add(id);
            getConfig().set("dead", dead);
            saveConfig();
        }
    }

    // In the snow valley, players briefly see someone who has died. Only they can see it.
    private void hallucinate() {
        List<String> dead = getConfig().getStringList("dead");
        if (dead.isEmpty()) return;
        Random r = new Random();
        for (Player p : under.getPlayers()) {
            Location l = p.getLocation();
            if (Generator.region(under.getSeed(), l.getBlockX(), l.getBlockZ()) != Generator.Region.SNOW) continue;
            if (r.nextInt(3) != 0) continue;
            Location at = l.clone().add(l.getDirection().setY(0).multiply(12));
            OfflinePlayer ghost = Bukkit.getOfflinePlayer(UUID.fromString(dead.get(r.nextInt(dead.size()))));
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(ghost);
            head.setItemMeta(meta);
            ArmorStand stand = under.spawn(at, ArmorStand.class, a -> {
                a.setVisibleByDefault(false);
                a.setPersistent(false);
                a.setGravity(false);
                a.setInvulnerable(true);
                a.setArms(true);
                a.getEquipment().setHelmet(head);
                a.customName(Component.text(Objects.requireNonNullElse(ghost.getName(), "???")));
                a.setCustomNameVisible(true);
            });
            p.showEntity(this, stand);
            getServer().getScheduler().runTaskLater(this, stand::remove, 80);
        }
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (args.length == 0) return false;
        Player p = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : (s instanceof Player self ? self : null);
        if (p == null) { s.sendMessage("Player not found."); return true; }
        switch (args[0].toLowerCase()) {
            case "tp" -> enter(p, p.getLocation().getX(), p.getLocation().getZ());
            case "leave" -> p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
            case "hole" -> {
                if (p.getWorld() == under || p.getWorld().getEnvironment() != World.Environment.NETHER) {
                    s.sendMessage("Run this in the Nether.");
                    return true;
                }
                int x = p.getLocation().getBlockX(), z = p.getLocation().getBlockZ();
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                    for (int y = 0; y <= 5; y++) p.getWorld().getBlockAt(x + dx, y, z + dz).setType(Material.AIR);
            }
            case "soul" -> {
                ItemStack totem = new ItemStack(Material.TOTEM_OF_UNDYING);
                ItemMeta m = totem.getItemMeta();
                m.displayName(Component.text(p.getName() + "'s Soul"));
                m.getPersistentDataContainer().set(soulKey, PersistentDataType.STRING, p.getUniqueId().toString());
                totem.setItemMeta(m);
                p.getInventory().addItem(totem);
            }
            case "armor" -> {
                for (Material type : new Material[] {Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
                        Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS})
                    p.getInventory().addItem(keeper(type)).values()
                            .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            }
            default -> { return false; }
        }
        return true;
    }

    private ItemStack keeper(Material type) {
        ItemStack item = new ItemStack(type);
        ArmorMeta m = (ArmorMeta) item.getItemMeta();
        String piece = type.name().substring(type.name().indexOf('_') + 1).toLowerCase();
        m.displayName(Component.text("Soul Keeper " + piece));
        m.addEnchant(Enchantment.PROTECTION, 5, true);
        m.addEnchant(Enchantment.FIRE_PROTECTION, 4, true);
        m.addEnchant(Enchantment.PROJECTILE_PROTECTION, 4, true);
        m.addEnchant(Enchantment.UNBREAKING, 3, true);
        m.addEnchant(Enchantment.MENDING, 1, true);
        m.setTrim(new ArmorTrim(TrimMaterial.QUARTZ, TrimPattern.SILENCE));
        m.getPersistentDataContainer().set(new NamespacedKey(this, "keeper"), PersistentDataType.BOOLEAN, true);
        item.setItemMeta(m);
        return item;
    }

    // Soul Keeper armor can't be retrimmed or changed at a smithing table.
    @EventHandler
    public void onSmith(PrepareSmithingEvent e) {
        ItemStack base = e.getInventory().getItem(1);
        if (base != null && base.hasItemMeta() && base.getItemMeta().getPersistentDataContainer()
                .has(new NamespacedKey(this, "keeper"))) e.setResult(null);
    }

    // A Soul grants building rights; it is not spent to save its owner.
    @EventHandler
    public void onResurrect(EntityResurrectEvent e) {
        if (e.getHand() == null || e.getEntity().getEquipment() == null) return;
        ItemStack i = e.getEntity().getEquipment().getItem(e.getHand());
        if (i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(soulKey)) e.setCancelled(true);
    }
}
