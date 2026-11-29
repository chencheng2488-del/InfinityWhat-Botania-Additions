package com.bandybus.infwhat.botania.topolib;

import com.bandybus.topolib.adapter.forge.v1_12_2.Forge1122Mod;
import com.bandybus.topolib.adapter.forge.v1_12_2.api.Forge1122Api;
import com.bandybus.topolib.adapter.forge.v1_12_2.api.Forge1122Discovery;
import com.bandybus.topolib.adapter.forge.v1_12_2.api.Forge1122NodeRegistration;
import com.bandybus.topolib.api.LinkRule;
import com.bandybus.topolib.api.LocalizedText;
import com.bandybus.topolib.api.NodeRole;
import com.bandybus.topolib.api.NodeSettings;
import com.bandybus.topolib.api.NodeType;
import com.bandybus.topolib.api.ResourceKey;
import com.bandybus.topolib.api.ResourceStorage;
import com.bandybus.topolib.api.TypeId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Loader;
import vazkii.botania.common.block.ModBlocks;
import vazkii.botania.common.block.tile.mana.TilePool;

/**
 * Botania 1.12.2 作为 Topolib 的真实消费者。
 *
 * <p>这里不是替换 Botania 自己的 mana network，而是把 Botania 的 mana pool 暴露成
 * Topolib 节点/资源容器，让 Topolib 能读到真实方块、真实存量。后续如果要让 Topolib
 * 承担传输，必须逐项验证并与原网络做互斥，不在这一步偷偷接管。</p>
 */
public final class TopolibBridge {

    public static final ResourceKey MANA = ResourceKey.of("botania", "mana");
    public static final TypeId MANA_POOL = TypeId.of("infwhat_botania", "mana_pool");

    private static boolean registered;

    private TopolibBridge() {
    }

    public static void register() {
        if (registered || !Loader.isModLoaded("bandybus_topolib")) {
            return;
        }
        registered = true;
        Forge1122NodeRegistration.of(MANA_POOL)
                .alias("Botania 魔力池")
                .displayName(LocalizedText.literal("Botania Mana Pool"))
                .rule(com.bandybus.topolib.api.NodeRules.STORAGE)
                .linkRule(LinkRule.both(MANA_POOL))
                .settings(NodeSettings.DEFAULT)
                .bindBlockEntity(TilePool.class)
                .register();
        Forge1122Api.addStorageResolver(TopolibBridge::storageAt);
        com.bandybus.infwhat.botania.InfinityWhatBotania.LOGGER.info(
                "Topolib bridge registered: Botania mana pool consumer");
    }

    /**
     * 真实消费者自测：在服务器世界放一个 Botania mana pool，并让 Topolib 立即登记。
     * 只在 {@code -Dtopolib.bridge.selftest=true} 时运行；会修改测试世界并关服。
     */
    public static void runServerSelfTest(MinecraftServer server) {
        if (!Boolean.getBoolean("topolib.bridge.selftest")) {
            return;
        }
        WorldServer world = server.getWorld(0);
        BlockPos origin = world.getSpawnPoint();
        BlockPos pos = null;
        for (int radius = 2; radius <= 16 && pos == null; radius++) {
            for (int dx = -radius; dx <= radius && pos == null; dx++) {
                for (int dz = -radius; dz <= radius && pos == null; dz++) {
                    for (int dy = -2; dy <= 8; dy++) {
                        BlockPos candidate = origin.add(dx, dy, dz);
                        if (world.isAirBlock(candidate)) {
                            pos = candidate;
                            break;
                        }
                    }
                }
            }
        }
        if (pos == null) {
            com.bandybus.infwhat.botania.InfinityWhatBotania.LOGGER.error(
                    "[BRIDGE-SELFTEST] no air position near spawn {}", origin);
            server.initiateShutdown();
            return;
        }
        world.setBlockState(pos, ModBlocks.pool.getDefaultState(), 3);
        Forge1122Discovery.registerNow(world, pos);
        int nodes = Forge1122Mod.instance().topology().nodeCount();
        boolean tile = world.getTileEntity(pos) instanceof TilePool;
        ResourceStorage storage = Forge1122Api.storageAt(world, pos);
        com.bandybus.infwhat.botania.InfinityWhatBotania.LOGGER.info(
                "[BRIDGE-SELFTEST] pool={} tile={} nodes={} storage={}/{}",
                pos, tile, nodes, storage == null ? -1 : storage.amount(),
                storage == null ? -1 : storage.capacity());
        if (!tile || nodes <= 0 || storage == null) {
            com.bandybus.infwhat.botania.InfinityWhatBotania.LOGGER.error(
                    "[BRIDGE-SELFTEST] FAILED");
        }
        server.initiateShutdown();
    }

    private static ResourceStorage storageAt(WorldServer world, BlockPos pos) {
        TileEntity tile = world.getTileEntity(pos);
        if (tile instanceof TilePool) {
            return new ManaPoolStorage((TilePool) tile);
        }
        return null;
    }

    private static final class ManaPoolStorage implements ResourceStorage {

        private final TilePool pool;

        private ManaPoolStorage(TilePool pool) {
            this.pool = pool;
        }

        @Override
        public ResourceKey key() {
            return MANA;
        }

        @Override
        public long amount() {
            return pool.getCurrentMana();
        }

        @Override
        public long capacity() {
            return pool.manaCap > 0 ? pool.manaCap : TilePool.MAX_MANA;
        }

        @Override
        public long space() {
            long space = pool.getAvailableSpaceForMana();
            return space > 0 ? space : 0L;
        }

        @Override
        public long insert(long requested, boolean simulate) {
            int accepted = (int) Math.min(Math.max(0L, requested), space());
            if (accepted <= 0) {
                return 0L;
            }
            if (!simulate) {
                pool.recieveMana(accepted);
            }
            return accepted;
        }

        @Override
        public long extract(long requested, boolean simulate) {
            // Botania's public mana-pool API has no extract method; do not fake it.
            return 0L;
        }

        @Override
        public boolean valid() {
            return true;
        }

        @Override
        public boolean creative() {
            return false;
        }

        @Override
        public LocalizedText label() {
            return LocalizedText.literal("Botania 魔力池");
        }
    }
}
