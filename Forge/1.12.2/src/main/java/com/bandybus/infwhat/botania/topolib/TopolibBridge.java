package com.bandybus.infwhat.botania.topolib;

import com.bandybus.topolib.adapter.forge.v1_12_2.api.Forge1122Api;
import com.bandybus.topolib.adapter.forge.v1_12_2.api.Forge1122NodeRegistration;
import com.bandybus.topolib.api.LinkRule;
import com.bandybus.topolib.api.LocalizedText;
import com.bandybus.topolib.api.NodeRole;
import com.bandybus.topolib.api.NodeSettings;
import com.bandybus.topolib.api.NodeType;
import com.bandybus.topolib.api.ResourceKey;
import com.bandybus.topolib.api.ResourceStorage;
import com.bandybus.topolib.api.TypeId;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.common.Loader;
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
            return pool.manaCap;
        }

        @Override
        public long space() {
            return pool.getAvailableSpaceForMana();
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
