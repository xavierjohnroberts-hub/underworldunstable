package smp.underworld;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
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
        // Build anything that is missing, including after the world has been reset.
        for (int i = 0; i < SITES.length; i++)
            if (under.getBlockAt(SITES[i][0], 76, SITES[i][1]).getType() != Material.LODESTONE) build(i);
        if (under.getBlockAt(0, 71, -260).getType() != Material.REINFORCED_DEEPSLATE) landmarks();
        getServer().getScheduler().runTaskTimer(this, this::ambush, 400, 400);
        getServer().getScheduler().runTaskTimer(this, this::keepSmith, 100, 100);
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
        if (p.getWorld() != under) return false;
        ItemStack off = p.getInventory().getItemInOffHand();
        if (!off.hasItemMeta()) return true;
        String owner = off.getItemMeta().getPersistentDataContainer().get(soulKey, PersistentDataType.STRING);
        return !p.getUniqueId().toString().equals(owner);
    }

    @EventHandler public void onBreak(BlockBreakEvent e) { if (locked(e.getPlayer()) || guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { if (locked(e.getPlayer()) || guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onEmpty(PlayerBucketEmptyEvent e) { if (locked(e.getPlayer()) || guarded(e.getBlock(), e.getPlayer())) e.setCancelled(true); }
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
            case "fake" -> spawnFake(p);
            case "sites" -> s.sendMessage("Castle 0 -260 | Gate 0 -120 | Green court 250 0 | Forge 0 0 | Helmet -600 -600 | Chestplate 600 -600 | Leggings -600 600 | Boots 600 600 (all y 76)");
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
        TrimPattern pattern = type == Material.NETHERITE_HELMET || type == Material.NETHERITE_BOOTS
                ? TrimPattern.DUNE : TrimPattern.TIDE;
        TrimMaterial colour = type == Material.NETHERITE_HELMET || type == Material.NETHERITE_CHESTPLATE
                ? TrimMaterial.EMERALD : TrimMaterial.NETHERITE;
        m.setTrim(new ArmorTrim(colour, pattern));
        // Custom textures from SoulKeeperPack.zip
        m.setItemModel(new NamespacedKey("underworld", "soul_keeper_" + piece));
        EquippableComponent worn = m.getEquippable();
        worn.setSlot(type.getEquipmentSlot());
        worn.setModel(new NamespacedKey("underworld", "soul_keeper"));
        m.setEquippable(worn);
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

    private static final String PACK = "https://github.com/xavierjohnroberts-hub/underworldunstable/raw/main/SoulKeeperPack.zip";

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().addResourcePack(UUID.nameUUIDFromBytes(PACK.getBytes()), PACK, null, "Soul Keeper armor textures", false);
    }

    @EventHandler
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity().getWorld() == under) e.setCancelled(true);
    }

    // Other ways of changing blocks also need a Soul.
    @EventHandler public void onIgnite(BlockIgniteEvent e) { if (e.getPlayer() != null && locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onEntityPlace(EntityPlaceEvent e) { if (e.getPlayer() != null && locked(e.getPlayer())) e.setCancelled(true); }
    @EventHandler public void onChange(EntityChangeBlockEvent e) { if (e.getEntity() instanceof Player p && locked(p)) e.setCancelled(true); }

    private void fill(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) set(x, y, z, m);
    }

    private void base(int cx, int cz, int half, Material m) {
        for (int k = 0; k <= 10; k++) fill(cx - half - k, 70 - k, cz - half - k, cx + half + k, 70 - k, cz + half + k, m);
        fill(cx - half, 71, cz - half, cx + half, 100, cz + half, Material.AIR);
    }

    private void hangingLantern(int x, int y, int z) {
        fill(x, y + 1, z, x, y + 22, z, Material.IRON_CHAIN);
        Lantern lantern = (Lantern) Material.SOUL_LANTERN.createBlockData();
        lantern.setHanging(true);
        under.getBlockAt(x, y, z).setBlockData(lantern, false);
    }

    private void spire(int x, int y, int z, int height) {
        fill(x - 1, y, z - 1, x + 1, y + height / 2, z + 1, Material.DEEPSLATE_BRICKS);
        fill(x, y, z, x, y + height, z, Material.POLISHED_DEEPSLATE);
    }

    private void landmarks() {
        // Castle with green-lit tiers and hanging lanterns
        base(0, -260, 20, Material.DEEPSLATE_TILES);
        int y = 71;
        for (int half : new int[] {14, 10, 6}) {
            fill(-half, y, -260 - half, half, y + 13, -260 + half, Material.DEEPSLATE_BRICKS);
            fill(1 - half, y, -259 - half, half - 1, y + 12, -261 + half, Material.AIR);
            for (int o = 3 - half; o <= half - 3; o += 4) {
                fill(o, y + 3, -260 + half, o, y + 10, -260 + half, Material.VERDANT_FROGLIGHT);
                fill(o, y + 3, -260 - half, o, y + 10, -260 - half, Material.VERDANT_FROGLIGHT);
                fill(half, y + 3, -260 + o, half, y + 10, -260 + o, Material.VERDANT_FROGLIGHT);
                fill(-half, y + 3, -260 + o, -half, y + 10, -260 + o, Material.VERDANT_FROGLIGHT);
            }
            for (int x : new int[] {-half, half}) for (int z : new int[] {-half, half}) spire(x, y + 14, -260 + z, 12);
            y += 14;
        }
        spire(0, y, -260, 30);
        fill(-2, 71, -246, 2, 77, -246, Material.AIR); // door
        for (int x : new int[] {-19, 19}) for (int z = -274; z <= -246; z += 14) hangingLantern(x, 86, z);
        set(0, 71, -260, Material.REINFORCED_DEEPSLATE);

        // Great gate with a crowned round tower
        base(-6, -120, 22, Material.BLACKSTONE);
        for (int x : new int[] {-11, 8}) {
            fill(x, 71, -122, x + 3, 98, -118, Material.DEEPSLATE_TILES);
            fill(x + 1, 74, -118, x + 1, 95, -118, Material.SEA_LANTERN);
        }
        fill(-11, 94, -122, 11, 99, -118, Material.DEEPSLATE_BRICKS);
        fill(-9, 97, -118, 9, 97, -118, Material.SEA_LANTERN);
        for (int k = 0; k <= 10; k += 2) fill(-10 + k, 100 + k, -121, 10 - k, 101 + k, -119, Material.DEEPSLATE_TILES);
        for (int x : new int[] {-10, -5, 5, 10}) spire(x, 100, -120, 12);
        for (int x = -7; x <= 7; x++) for (int z = -7; z <= 7; z++) {
            double r = Math.sqrt(x * x + z * z);
            if (r > 7.4 || r < 5.8) continue;
            boolean strip = x == 0 || z == 0 || Math.abs(x) == Math.abs(z);
            fill(x - 19, 71, z - 120, x - 19, 104, z - 120, strip ? Material.SEA_LANTERN : Material.DEEPSLATE_TILES);
            fill(x - 19, 105, z - 120, x - 19, 105, z - 120, Material.SEA_LANTERN);
            fill(x - 19, 106, z - 120, x - 19, strip ? 116 : 108, z - 120, Material.POLISHED_BLACKSTONE);
        }

        // Mossy court with a glowing green heart
        base(250, 0, 15, Material.MOSSY_STONE_BRICKS);
        fill(246, 70, -4, 254, 70, 4, Material.VERDANT_FROGLIGHT);
        fill(247, 70, -3, 253, 70, 3, Material.MOSSY_COBBLESTONE);
        fill(249, 70, -1, 251, 70, 1, Material.SEA_LANTERN);
        set(250, 71, 0, Material.VERDANT_FROGLIGHT);
        for (int x = 238; x <= 262; x += 8) for (int z = -12; z <= 12; z += 8) {
            if (Math.abs(x - 250) < 6 && Math.abs(z) < 6) continue;
            int top = 73 + Math.floorMod(x + z, 4);
            fill(x, 71, z, x, top, z, Material.COBBLED_DEEPSLATE);
            set(x, top + 1, z, Material.SOUL_LANTERN);
        }
    }

    // The Forge, then one monument per armor piece at the four corners.
    private static final int[][] SITES = {{0, 0}, {-600, -600}, {600, -600}, {-600, 600}, {600, 600}};
    private static final Material[] PIECES = {null, Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
            Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS};

    private void set(int x, int y, int z, Material m) {
        under.getBlockAt(x, y, z).setType(m, false);
    }

    private void build(int i) {
        int cx = SITES[i][0], cz = SITES[i][1];
        // Stepped pyramid base, so players can walk up without placing blocks.
        for (int k = 0; k <= 15; k++)
            for (int x = -8 - k; x <= 8 + k; x++) for (int z = -8 - k; z <= 8 + k; z++)
                set(cx + x, 75 - k, cz + z, Material.POLISHED_BLACKSTONE_BRICKS);
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++)
            for (int y = 76; y <= 92; y++) set(cx + x, y, cz + z, Material.AIR);
        int top = i == 0 ? 83 : 88;
        for (int x : new int[] {-5, 5}) for (int z : new int[] {-5, 5}) {
            for (int y = 76; y <= top; y++) set(cx + x, y, cz + z, i == 0 ? Material.NETHER_BRICKS : Material.CRYING_OBSIDIAN);
            set(cx + x, top + 1, cz + z, Material.SOUL_LANTERN);
        }
        if (i == 0) {
            for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) set(cx + x, 84, cz + z, Material.BLACKSTONE);
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) set(cx + x, 75, cz + z, Material.MAGMA_BLOCK);
            set(cx - 3, 76, cz, Material.ANVIL);
            set(cx + 3, 76, cz, Material.BLAST_FURNACE);
        }
        set(cx, 76, cz, Material.LODESTONE);
    }

    private boolean guarded(Block b, Player p) {
        if (b.getWorld() != under || p.getGameMode() == GameMode.CREATIVE) return false;
        for (int[] s : SITES)
            if (Math.abs(b.getX() - s[0]) <= 23 && Math.abs(b.getZ() - s[1]) <= 23 && b.getY() >= 60 && b.getY() <= 93)
                return true;
        return false;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND || b == null
                || b.getWorld() != under || b.getType() != Material.LODESTONE || b.getY() != 76) return;
        for (int i = 0; i < SITES.length; i++) {
            if (b.getX() != SITES[i][0] || b.getZ() != SITES[i][1]) continue;
            e.setCancelled(true);
            Player p = e.getPlayer();
            if (i == 0) {
                p.sendMessage("Speak to the Smith.");
                return;
            }
            String path = "claimed." + p.getUniqueId() + "." + i;
            if (getConfig().getBoolean(path)) {
                p.sendMessage("You have already claimed this piece.");
                return;
            }
            p.getInventory().addItem(keeper(PIECES[i])).values()
                    .forEach(left -> p.getWorld().dropItem(p.getLocation(), left));
            getConfig().set(path, true);
            saveConfig();
        }
    }

    // The Smith's quests, in order. A null item means "defeat fake players".
    private static final Material[] ITEMS = {Material.NETHER_STAR, null, Material.ECHO_SHARD, Material.HEAVY_CORE, Material.NETHERITE_SWORD};
    private static final int[] AMOUNTS = {1, 10, 16, 1, 1};
    private static final String[] TASKS = {"Bring me a Nether Star.", "Defeat 10 of the fake players.",
            "Bring me 16 Echo Shards.", "Bring me a Heavy Core.", "Hold a netherite sword out to me."};
    private Villager smith;

    private void keepSmith() {
        if (!under.isChunkLoaded(0, -1) || (smith != null && smith.isValid())) return;
        smith = under.spawn(new Location(under, 0.5, 76, -2.5), Villager.class, v -> {
            v.setProfession(Villager.Profession.WEAPONSMITH);
            v.setAI(false);
            v.setInvulnerable(true);
            v.setPersistent(false);
            v.addScoreboardTag("uw_smith");
            v.customName(Component.text("Halastair, the Smith"));
            v.setCustomNameVisible(true);
        });
    }

    @EventHandler
    public void onTalk(PlayerInteractEntityEvent e) {
        if (!e.getRightClicked().getScoreboardTags().contains("uw_smith")) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        String path = "quest." + p.getUniqueId(), kills = "kills." + p.getUniqueId();
        int stage = getConfig().getInt(path);
        if (stage >= TASKS.length) {
            p.sendMessage("Smith: I have nothing more for you.");
            return;
        }
        Material item = ITEMS[stage];
        boolean done;
        if (item == null) done = getConfig().getInt(kills) >= AMOUNTS[stage];
        else if (item == Material.NETHERITE_SWORD) done = forge(p);
        else done = p.getInventory().containsAtLeast(new ItemStack(item), AMOUNTS[stage]);
        if (!done) {
            String progress = item == null ? " (" + getConfig().getInt(kills) + "/" + AMOUNTS[stage] + ")" : "";
            p.sendMessage("Smith: " + TASKS[stage] + progress);
            return;
        }
        if (item != null && item != Material.NETHERITE_SWORD)
            p.getInventory().removeItem(new ItemStack(item, AMOUNTS[stage]));
        getConfig().set(path, stage + 1);
        saveConfig();
        p.sendMessage(stage + 1 < TASKS.length ? "Smith: Good. " + TASKS[stage + 1] : "Smith: Your blade is forged.");
    }

    private boolean forge(Player p) {
        ItemStack sword = p.getInventory().getItemInMainHand();
        NamespacedKey key = new NamespacedKey(this, "forged");
        if (sword.getType() != Material.NETHERITE_SWORD
                || sword.getItemMeta().getPersistentDataContainer().has(key)) return false;
        ItemMeta m = sword.getItemMeta();
        m.displayName(Component.text("Forged Blade"));
        m.addEnchant(Enchantment.SHARPNESS, 7, true);
        m.addEnchant(Enchantment.FIRE_ASPECT, 2, true);
        m.addEnchant(Enchantment.LOOTING, 3, true);
        m.addEnchant(Enchantment.UNBREAKING, 3, true);
        m.addEnchant(Enchantment.MENDING, 1, true);
        m.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
        sword.setItemMeta(m);
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 1f, 0.6f);
        return true;
    }

    @EventHandler
    public void onFakeDeath(EntityDeathEvent e) {
        if (!e.getEntity().getScoreboardTags().contains("uw_fake")) return;
        e.getDrops().clear();
        Player killer = e.getEntity().getKiller();
        if (killer == null || getConfig().getInt("quest." + killer.getUniqueId()) != 1) return;
        String path = "kills." + killer.getUniqueId();
        getConfig().set(path, getConfig().getInt(path) + 1);
        saveConfig();
    }

    // Fake players: zombies wearing a real player's head and name.
    private void ambush() {
        for (Player p : under.getPlayers()) {
            if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) continue;
            long near = p.getNearbyEntities(40, 20, 40).stream()
                    .filter(x -> x.getScoreboardTags().contains("uw_fake")).count();
            if (near < 3 && Math.random() < 0.5) spawnFake(p);
        }
    }

    private void spawnFake(Player target) {
        Random r = new Random();
        List<UUID> faces = new ArrayList<>();
        getConfig().getStringList("dead").forEach(id -> faces.add(UUID.fromString(id)));
        Bukkit.getOnlinePlayers().forEach(o -> faces.add(o.getUniqueId()));
        OfflinePlayer face = faces.isEmpty() ? target : Bukkit.getOfflinePlayer(faces.get(r.nextInt(faces.size())));
        for (int attempt = 0; attempt < 20; attempt++) {
            Location l = target.getLocation().add(r.nextInt(17) - 8, r.nextInt(7) - 3, r.nextInt(17) - 8);
            Block feet = l.getBlock();
            if (!feet.isPassable() || !feet.getRelative(0, 1, 0).isPassable()
                    || !feet.getRelative(0, -1, 0).getType().isSolid()) continue;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(face);
            head.setItemMeta(meta);
            target.getWorld().spawn(feet.getLocation().add(0.5, 0, 0.5), Zombie.class, z -> {
                z.setAdult();
                z.setPersistent(false);
                z.addScoreboardTag("uw_fake");
                z.customName(Component.text(Objects.requireNonNullElse(face.getName(), "???")));
                z.setCustomNameVisible(true);
                var gear = z.getEquipment();
                gear.setHelmet(head);
                gear.setChestplate(new ItemStack(Material.IRON_CHESTPLATE));
                gear.setLeggings(new ItemStack(Material.IRON_LEGGINGS));
                gear.setBoots(new ItemStack(Material.IRON_BOOTS));
                gear.setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                gear.setHelmetDropChance(0);
                gear.setChestplateDropChance(0);
                gear.setLeggingsDropChance(0);
                gear.setBootsDropChance(0);
                gear.setItemInMainHandDropChance(0);
                z.setTarget(target);
            });
            return;
        }
    }

    // A Soul grants building rights; it is not spent to save its owner.
    @EventHandler
    public void onResurrect(EntityResurrectEvent e) {
        if (e.getHand() == null || e.getEntity().getEquipment() == null) return;
        ItemStack i = e.getEntity().getEquipment().getItem(e.getHand());
        if (i.hasItemMeta() && i.getItemMeta().getPersistentDataContainer().has(soulKey)) e.setCancelled(true);
    }
}
