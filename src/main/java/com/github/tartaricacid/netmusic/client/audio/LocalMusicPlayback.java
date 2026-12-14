package com.github.tartaricacid.netmusic.client.audio;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.client.library.LocalLyric;
import com.github.tartaricacid.netmusic.client.library.LocalMusicIndex;
import com.github.tartaricacid.netmusic.client.library.LocalTrack;
import com.github.tartaricacid.netmusic.network.NetworkHandler;
import com.github.tartaricacid.netmusic.network.message.LocalMusicControlMessage;
import com.github.tartaricacid.netmusic.tileentity.TileEntityLocalMusicPlayer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

@EventBusSubscriber(modid = NetMusic.MOD_ID, value = Dist.CLIENT)
public final class LocalMusicPlayback {
    private static final Map<BlockPos, Active> ACTIVE = new ConcurrentHashMap<>();

    private LocalMusicPlayback() {
    }

    public static void tick(TileEntityLocalMusicPlayer player) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || player.isRemoved()) {
            return;
        }
        Active active = ACTIVE.computeIfAbsent(player.getBlockPos(), pos -> new Active());
        if (active.holdingSession != player.getSession()) {
            active.holdingSession = -1;
        }

        String path = player.getTrackPath();
        if (!path.equals(active.lyricPath)) {
            active.lyricPath = path;
            active.lyric = LocalLyric.NONE;
            Path lyricFile = LocalMusicIndex.resolve(path);
            if (lyricFile != null && Files.isRegularFile(lyricFile)) {
                CompletableFuture.runAsync(() -> {
                    LocalLyric lyric = LocalLyric.load(lyricFile);
                    minecraft.execute(() -> {
                        if (path.equals(active.lyricPath)) {
                            active.lyric = lyric;
                        }
                    });
                }, Util.backgroundExecutor());
            }
        }

        if (player.isShowLyrics() && player.isPlaying()) {
            player.clientLyric = active.lyric.lineAt(displayPositionMs(player));
        } else {
            player.clientLyric = "";
        }

        Path file = LocalMusicIndex.resolve(path);
        boolean fileReady = file != null && Files.isRegularFile(file);
        double distance = Math.sqrt(minecraft.player.distanceToSqr(Vec3.atCenterOf(player.getBlockPos())));
        double limit = player.getRange() + (active.hearing ? 2.0 : 0.0);
        boolean inside = distance <= limit;
        boolean blocked = active.blockedSession == player.getSession() || active.holdingSession == player.getSession();
        boolean wantSound = player.isPlaying() && !player.isPaused() && fileReady && inside && !blocked;

        boolean rangeChanged = active.sound != null && active.appliedRange != player.getRange();
        if (active.sound != null && (active.session != player.getSession() || !wantSound || rangeChanged)) {
            active.sound.halt();
            active.sound = null;
        }
        active.hearing = wantSound;
        if (!wantSound) {
            return;
        }

        if (active.sound == null) {
            try {
                URL url = file.toUri().toURL();
                LocalMusicSound sound = new LocalMusicSound(player.getBlockPos(), url, displayPositionMs(player), player.getDurationMs());
                sound.setAudibleRange(player.getRange());
                minecraft.getSoundManager().play(sound);
                active.sound = sound;
                active.session = player.getSession();
                active.appliedRange = player.getRange();
            } catch (Exception e) {
                active.blockedSession = player.getSession();
                NetMusic.LOGGER.error("Failed to start local music {}", path, e);
            }
            return;
        }

        active.sound.setAudibleRange(player.getRange());
        active.sound.moveTo(player.getBlockPos());
        if (active.sound.isBroken()) {
            active.blockedSession = player.getSession();
            active.sound.halt();
            active.sound = null;
            return;
        }
        if (active.sound.isFinished()) {
            active.sound.halt();
            active.sound = null;
            requestAdvance(player, active);
        }
    }

    public static int displayPositionMs(TileEntityLocalMusicPlayer player) {
        Active active = ACTIVE.get(player.getBlockPos());
        if (active != null && active.sound != null && !active.sound.isBroken() && active.session == player.getSession()) {
            return active.sound.playedMs();
        }
        long gameTime = player.getLevel() == null ? 0L : player.getLevel().getGameTime();
        return player.playbackMs(gameTime);
    }

    public static boolean isBuffering(BlockPos pos) {
        Active active = ACTIVE.get(pos);
        return active != null && active.sound != null && !active.sound.hasAudio() && !active.sound.isBroken();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            stopAll();
            return;
        }
        Iterator<Map.Entry<BlockPos, Active>> iterator = ACTIVE.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, Active> entry = iterator.next();
            BlockEntity blockEntity = minecraft.level.getBlockEntity(entry.getKey());
            if (!(blockEntity instanceof TileEntityLocalMusicPlayer)) {
                stop(entry.getValue());
                iterator.remove();
            }
        }
    }

    private static void requestAdvance(TileEntityLocalMusicPlayer player, Active active) {
        if (active.holdingSession == player.getSession()) {
            return;
        }
        active.holdingSession = player.getSession();
        LocalTrack next = LocalMusicIndex.nextAfter(player.getTrackPath(), player.getMode());
        if (next == null) {
            active.blockedSession = player.getSession();
            return;
        }
        NetworkHandler.sendToServer(new LocalMusicControlMessage(
                player.getBlockPos(),
                LocalMusicControlMessage.Action.ADVANCE,
                next.relativePath(),
                next.title(),
                player.getSession(),
                next.durationMs()
        ));
    }

    private static void stopAll() {
        for (Active active : ACTIVE.values()) {
            stop(active);
        }
        ACTIVE.clear();
    }

    private static void stop(Active active) {
        if (active.sound != null) {
            active.sound.halt();
            active.sound = null;
        }
    }

    private static final class Active {
        private LocalMusicSound sound;
        private int session = -1;
        private int holdingSession = -1;
        private int blockedSession = -1;
        private int appliedRange = -1;
        private boolean hearing;
        private String lyricPath = "";
        private LocalLyric lyric = LocalLyric.NONE;
    }
}
