package smp.underworld;

import java.util.List;
import java.util.Random;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.util.noise.SimplexNoiseGenerator;

public class Generator extends ChunkGenerator {
    enum Region { LAVA, BARREN, SNOW, MAZE, ISLANDS }

    private static double noise(long seed, int x, int z, double scale) {
        return new SimplexNoiseGenerator(seed).noise(x / scale, z / scale);
    }

    static Region region(long seed, int x, int z) {
        double n = noise(seed, x, z, 600);
        if (n < -0.45) return Region.LAVA;
        if (n < -0.1) return Region.BARREN;
        if (n < 0.25) return Region.SNOW;
        if (n < 0.55) return Region.MAZE;
        return Region.ISLANDS;
    }

    private static long hash(long seed, int x, int z) {
        return new Random(seed ^ (x * 341873128712L + z * 132897987541L)).nextLong() >>> 1;
    }

    @Override
    public void generateNoise(WorldInfo w, Random r, int cx, int cz, ChunkData d) {
        long s = w.getSeed();
        SimplexNoiseGenerator hills = new SimplexNoiseGenerator(s + 1);
        SimplexNoiseGenerator chasm = new SimplexNoiseGenerator(s + 2);
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int wx = cx * 16 + x, wz = cz * 16 + z;
            if (Math.abs(chasm.noise(wx / 250.0, wz / 250.0)) < 0.05) continue; // bottomless chasm
            double h = hills.noise(wx / 70.0, wz / 70.0);
            int top = 64 + (int) (h * 8);
            switch (region(s, wx, wz)) {
                case LAVA -> {
                    int island = 55 + (int) (h * 30);
                    d.setRegion(x, 30, z, x + 1, 40, z + 1, Material.BLACKSTONE);
                    d.setRegion(x, 40, z, x + 1, 61, z + 1, Material.LAVA);
                    if (island > 55) d.setRegion(x, 40, z, x + 1, island + 8, z + 1, Material.BASALT);
                }
                case BARREN -> d.setRegion(x, 30, z, x + 1, top, z + 1, Material.NETHERRACK);
                case SNOW -> {
                    d.setRegion(x, 30, z, x + 1, top, z + 1, Material.STONE);
                    boolean trap = noise(s + 3, wx, wz, 9) > 0.7;
                    if (trap) d.setRegion(x, top - 4, z, x + 1, top, z + 1, Material.POWDER_SNOW);
                    else d.setBlock(x, top, z, Material.SNOW_BLOCK);
                }
                case MAZE -> {
                    d.setRegion(x, 30, z, x + 1, 64, z + 1, Material.DEEPSLATE);
                    if (wall(s, wx, wz)) d.setRegion(x, 64, z, x + 1, 76, z + 1, Material.MOSSY_COBBLESTONE);
                }
                case ISLANDS -> {
                    double i = noise(s + 4, wx, wz, 40);
                    if (i > 0.35) {
                        int depth = (int) ((i - 0.35) * 30) + 1;
                        d.setRegion(x, top - depth, z, x + 1, top, z + 1, Material.END_STONE);
                    }
                }
            }
        }
        trees(s, r, cx, cz, d, hills);
        structure(s, cx, cz, d, hills, chasm);
    }

    // Every 6x6 cell opens either its north or west side, so the maze is always solvable.
    private boolean wall(long s, int x, int z) {
        int lx = Math.floorMod(x, 6), lz = Math.floorMod(z, 6);
        if (lx != 0 && lz != 0) return false;
        if (lx == 0 && lz == 0) return true;
        boolean north = hash(s, Math.floorDiv(x, 6), Math.floorDiv(z, 6)) % 2 == 0;
        return north ? lz != 0 : lx != 0;
    }

    private void trees(long s, Random r, int cx, int cz, ChunkData d, SimplexNoiseGenerator hills) {
        for (int i = 0; i < 4; i++) {
            int x = 2 + r.nextInt(12), z = 2 + r.nextInt(12);
            int wx = cx * 16 + x, wz = cz * 16 + z;
            if (region(s, wx, wz) != Region.SNOW) continue;
            int y = 64 + (int) (hills.noise(wx / 70.0, wz / 70.0) * 8);
            if (d.getType(x, y, z) != Material.SNOW_BLOCK) continue;
            int height = 8 + r.nextInt(8);
            for (int ly = 3; ly <= height; ly++) {
                int size = ly == height ? 0 : 1 + (ly % 2);
                for (int dx = -size; dx <= size; dx++) for (int dz = -size; dz <= size; dz++)
                    d.setBlock(x + dx, y + ly, z + dz, Material.SNOW_BLOCK);
            }
            d.setRegion(x, y + 1, z, x + 1, y + height, z + 1, Material.SPRUCE_LOG);
        }
    }

    private static void box(ChunkData d, int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        d.setRegion(x1, y1, z1, x2 + 1, y2 + 1, z2 + 1, m);
    }

    // At most one structure per chunk, kept inside the chunk so nothing gets cut off.
    private void structure(long s, int cx, int cz, ChunkData d, SimplexNoiseGenerator hills, SimplexNoiseGenerator chasm) {
        long roll = hash(s + 5, cx, cz);
        if (roll % 8 != 0) return;
        int wx = cx * 16 + 8, wz = cz * 16 + 8;
        Region region = region(s, wx, wz);
        if (region == Region.MAZE || Math.abs(chasm.noise(wx / 250.0, wz / 250.0)) < 0.1) return;
        int pick = (int) ((roll / 8) % 4);
        int y = 64 + (int) (hills.noise(wx / 70.0, wz / 70.0) * 8);
        if (region == Region.LAVA) y = 64;
        if (region == Region.ISLANDS) y = 72;
        Material floor = switch (region) {
            case LAVA -> Material.OBSIDIAN;
            case ISLANDS -> Material.END_STONE_BRICKS;
            case SNOW -> Material.COARSE_DIRT;
            default -> Material.CRACKED_STONE_BRICKS;
        };
        box(d, 2, y - 4, 2, 13, y, 13, floor);
        box(d, 2, y + 1, 2, 13, y + 18, 13, Material.AIR);
        switch (region) {
            case BARREN -> {
                switch (pick) {
                    case 0 -> watchtower(d, y);
                    case 1 -> temple(d, y);
                    case 2 -> ribcage(d, y);
                    default -> camp(d, y);
                }
            }
            case SNOW -> {
                switch (pick) {
                    case 0 -> graveyard(d, y);
                    case 1 -> statues(d, y);
                    case 2 -> cabin(d, y);
                    default -> spikes(d, y, Material.PACKED_ICE, Material.BLUE_ICE);
                }
            }
            case LAVA -> {
                if (pick < 2) obelisk(d, y, Material.POLISHED_BLACKSTONE_BRICKS, Material.CRYING_OBSIDIAN);
                else keep(d, y);
            }
            case ISLANDS -> {
                if (pick < 2) obelisk(d, y, Material.PURPUR_PILLAR, Material.AMETHYST_BLOCK);
                else spikes(d, y, Material.AMETHYST_BLOCK, Material.PEARLESCENT_FROGLIGHT);
            }
            default -> { }
        }
    }

    private void ribcage(ChunkData d, int y) {
        box(d, 7, y + 1, 2, 8, y + 1, 13, Material.BONE_BLOCK);
        for (int z = 3; z <= 12; z += 3) {
            for (int x : new int[] {3, 12}) box(d, x, y + 1, z, x, y + 5, z, Material.BONE_BLOCK);
            box(d, 4, y + 6, z, 11, y + 6, z, Material.BONE_BLOCK);
        }
    }

    private void camp(ChunkData d, int y) {
        d.setBlock(7, y + 1, 7, Material.SOUL_CAMPFIRE);
        for (int x : new int[] {3, 10}) {
            box(d, x, y + 1, 4, x, y + 1, 7, Material.BROWN_WOOL);
            box(d, x + 2, y + 1, 4, x + 2, y + 1, 7, Material.BROWN_WOOL);
            box(d, x + 1, y + 2, 4, x + 1, y + 2, 7, Material.BROWN_WOOL);
        }
        d.setBlock(7, y + 1, 11, Material.CRAFTING_TABLE);
        d.setBlock(8, y + 1, 11, Material.BARREL);
    }

    private void cabin(ChunkData d, int y) {
        box(d, 4, y + 1, 4, 11, y + 4, 11, Material.SPRUCE_PLANKS);
        box(d, 5, y + 1, 5, 10, y + 4, 10, Material.AIR);
        for (int x : new int[] {4, 11}) for (int z : new int[] {4, 11})
            box(d, x, y + 1, z, x, y + 4, z, Material.SPRUCE_LOG);
        box(d, 7, y + 1, 4, 8, y + 2, 4, Material.AIR); // door
        box(d, 3, y + 5, 3, 12, y + 5, 12, Material.SPRUCE_PLANKS);
        box(d, 5, y + 6, 5, 10, y + 6, 10, Material.SNOW_BLOCK);
        d.setBlock(5, y + 1, 10, Material.FURNACE);
        d.setBlock(10, y + 1, 10, Material.BOOKSHELF);
        d.setBlock(10, y + 1, 5, Material.SOUL_LANTERN);
    }

    private void spikes(ChunkData d, int y, Material body, Material tip) {
        int[][] spots = {{7, 7, 14}, {3, 4, 7}, {11, 5, 9}, {5, 11, 6}, {11, 11, 8}};
        for (int[] p : spots) {
            box(d, p[0], y + 1, p[1], p[0] + 1, y + p[2] / 2, p[1] + 1, body);
            box(d, p[0], y + 1, p[1], p[0], y + p[2], p[1], body);
            d.setBlock(p[0], y + p[2] + 1, p[1], tip);
        }
    }

    private void keep(ChunkData d, int y) {
        box(d, 3, y + 1, 3, 12, y + 5, 12, Material.NETHER_BRICKS);
        box(d, 4, y + 1, 4, 11, y + 5, 11, Material.AIR);
        box(d, 7, y + 1, 3, 8, y + 3, 3, Material.AIR); // gate
        for (int x = 3; x <= 12; x += 3) for (int z : new int[] {3, 12}) {
            d.setBlock(x, y + 6, z, Material.NETHER_BRICKS);
            d.setBlock(z, y + 6, x, Material.NETHER_BRICKS);
        }
        box(d, 7, y + 1, 9, 8, y + 1, 10, Material.GILDED_BLACKSTONE);
        d.setBlock(7, y + 2, 10, Material.SOUL_LANTERN);
    }

    private void watchtower(ChunkData d, int y) {
        box(d, 5, y + 1, 5, 10, y + 12, 10, Material.STONE_BRICKS);
        box(d, 6, y + 1, 6, 9, y + 12, 9, Material.AIR);
        box(d, 7, y + 1, 5, 8, y + 3, 5, Material.AIR); // door
        box(d, 4, y + 13, 4, 11, y + 13, 11, Material.CRACKED_STONE_BRICKS);
        for (int x : new int[] {4, 11}) for (int z : new int[] {4, 11}) {
            d.setBlock(x, y + 14, z, Material.COBBLESTONE_WALL);
            d.setBlock(x, y + 15, z, Material.SOUL_LANTERN);
        }
    }

    private void temple(ChunkData d, int y) {
        for (int x = 3; x <= 12; x += 3) for (int z : new int[] {3, 12}) {
            int height = (x + z) % 2 == 0 ? 3 : 6; // broken pillars
            box(d, x, y + 1, z, x, y + height, z, Material.STONE_BRICKS);
        }
        box(d, 6, y + 1, 6, 9, y + 1, 9, Material.CHISELED_STONE_BRICKS);
        d.setBlock(7, y + 2, 7, Material.LECTERN);
        d.setBlock(9, y + 2, 9, Material.SOUL_LANTERN);
    }

    private void graveyard(ChunkData d, int y) {
        for (int x = 3; x <= 12; x += 3) for (int z = 4; z <= 11; z += 4) {
            d.setBlock(x, y + 1, z, Material.COBBLESTONE_WALL);
            d.setBlock(x, y, z + 1, Material.SOUL_SOIL);
        }
        d.setBlock(7, y + 1, 7, Material.SOUL_LANTERN);
    }

    private void statues(ChunkData d, int y) {
        int[][] spots = {{3, 7}, {12, 7}, {7, 3}, {7, 12}};
        for (int[] p : spots) {
            box(d, p[0], y + 1, p[1], p[0], y + 2, p[1], Material.POLISHED_BLACKSTONE_BRICKS);
            d.setBlock(p[0], y + 3, p[1], Material.SKELETON_SKULL);
        }
        d.setBlock(7, y, 7, Material.SOUL_SOIL);
        d.setBlock(7, y + 1, 7, Material.SOUL_FIRE);
    }

    private void obelisk(ChunkData d, int y, Material body, Material tip) {
        box(d, 6, y + 1, 6, 9, y + 2, 9, body);
        box(d, 7, y + 3, 7, 8, y + 11, 8, body);
        box(d, 7, y + 12, 7, 8, y + 13, 8, tip);
        for (int x : new int[] {3, 12}) for (int z : new int[] {3, 12}) {
            box(d, x, y + 1, z, x, y + 3, z, body);
            d.setBlock(x, y + 4, z, Material.SOUL_LANTERN);
        }
    }

    @Override
    public BiomeProvider getDefaultBiomeProvider(WorldInfo info) {
        return new BiomeProvider() {
            @Override
            public Biome getBiome(WorldInfo w, int x, int y, int z) {
                return switch (region(w.getSeed(), x, z)) {
                    case LAVA -> Biome.BASALT_DELTAS;
                    case BARREN -> Biome.NETHER_WASTES;
                    case SNOW -> Biome.SOUL_SAND_VALLEY;
                    case MAZE -> Biome.WARPED_FOREST;
                    case ISLANDS -> Biome.THE_VOID;
                };
            }
            @Override
            public List<Biome> getBiomes(WorldInfo w) {
                return List.of(Biome.BASALT_DELTAS, Biome.NETHER_WASTES, Biome.SOUL_SAND_VALLEY, Biome.WARPED_FOREST, Biome.THE_VOID);
            }
        };
    }
}
