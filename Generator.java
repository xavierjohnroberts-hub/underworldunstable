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
