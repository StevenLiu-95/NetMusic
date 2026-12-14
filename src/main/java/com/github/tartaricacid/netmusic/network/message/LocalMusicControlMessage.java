package com.github.tartaricacid.netmusic.network.message;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.tileentity.TileEntityLocalMusicPlayer;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record LocalMusicControlMessage(BlockPos pos, Action action, String path, String name, int intArg,
                                       int durationMs) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<LocalMusicControlMessage> TYPE = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath(NetMusic.MOD_ID, "local_music_control"));
    public static final StreamCodec<ByteBuf, LocalMusicControlMessage> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LocalMusicControlMessage::pos,
            ByteBufCodecs.VAR_INT.map(Action::byIndex, Action::ordinal), LocalMusicControlMessage::action,
            ByteBufCodecs.STRING_UTF8, LocalMusicControlMessage::path,
            ByteBufCodecs.STRING_UTF8, LocalMusicControlMessage::name,
            ByteBufCodecs.VAR_INT, LocalMusicControlMessage::intArg,
            ByteBufCodecs.VAR_INT, LocalMusicControlMessage::durationMs,
            LocalMusicControlMessage::new
    );

    public static void handle(LocalMusicControlMessage message, IPayloadContext context) {
        if (context.flow().isServerbound()) {
            context.enqueueWork(() -> onHandle(message, context));
        }
    }

    private static void onHandle(LocalMusicControlMessage message, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sender)) {
            return;
        }
        if (sender.distanceToSqr(Vec3.atCenterOf(message.pos())) > 128.0 * 128.0) {
            return;
        }
        if (!(sender.level().getBlockEntity(message.pos()) instanceof TileEntityLocalMusicPlayer player)) {
            return;
        }
        long now = sender.level().getGameTime();
        switch (message.action()) {
            case PLAY -> player.playTrack(message.path(), message.name(), message.durationMs(), now);
            case PAUSE -> player.pause(now);
            case RESUME -> player.resume(now);
            case SEEK -> player.seek(message.intArg(), now);
            case SET_MODE -> player.setMode(message.intArg());
            case SET_LYRICS -> player.setShowLyrics(message.intArg() != 0);
            case SET_COLOR -> player.setLyricColor(message.intArg());
            case SET_RANGE -> player.setRange(message.intArg());
            case ADVANCE -> player.advanceTrack(message.intArg(), message.path(), message.name(), message.durationMs(), now);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public enum Action {
        PLAY,
        PAUSE,
        RESUME,
        SEEK,
        SET_MODE,
        SET_LYRICS,
        SET_COLOR,
        SET_RANGE,
        ADVANCE;

        public static Action byIndex(int index) {
            Action[] values = values();
            if (index < 0 || index >= values.length) {
                return PLAY;
            }
            return values[index];
        }
    }
}
