package com.github.tartaricacid.netmusic.tileentity;

import com.github.tartaricacid.netmusic.init.InitBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;

public class TileEntityLocalMusicPlayer extends BlockEntity {
    public static final BlockEntityType<TileEntityLocalMusicPlayer> TYPE = BlockEntityType.Builder
            .of(TileEntityLocalMusicPlayer::new, InitBlocks.LOCAL_MUSIC_PLAYER.get())
            .build(null);

    public static final int MODE_SEQUENTIAL = 0;
    public static final int MODE_REPEAT = 1;
    public static final int MODE_SHUFFLE = 2;

    public static final int RANGE_MIN = 8;
    public static final int RANGE_MAX = 128;
    public static final int DEFAULT_COLOR = 0xFFF3E6C8;

    private static final int MAX_DURATION_MS = 12 * 60 * 60 * 1000;

    private String trackPath = "";
    private String trackName = "";
    private int durationMs;
    private int offsetMs;
    private long originGameTime;
    private boolean playing;
    private boolean paused;
    private int mode = MODE_SEQUENTIAL;
    private boolean showLyrics = true;
    private int lyricColor = DEFAULT_COLOR;
    private int range = 48;
    private int session;

    public float clientDiscAngle;
    public String clientLyric = "";

    public TileEntityLocalMusicPlayer(BlockPos pos, BlockState state) {
        super(TYPE, pos, state);
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, TileEntityLocalMusicPlayer player) {
        com.github.tartaricacid.netmusic.client.audio.LocalMusicPlayback.tick(player);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Track", this.trackPath);
        tag.putString("Name", this.trackName);
        tag.putInt("Duration", this.durationMs);
        tag.putInt("Offset", this.offsetMs);
        tag.putLong("Origin", this.originGameTime);
        tag.putBoolean("Playing", this.playing);
        tag.putBoolean("Paused", this.paused);
        tag.putInt("Mode", this.mode);
        tag.putBoolean("Lyrics", this.showLyrics);
        tag.putInt("Color", this.lyricColor);
        tag.putInt("Range", this.range);
        tag.putInt("Session", this.session);
    }

    @Override
    public void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.trackPath = sanitizePath(tag.getString("Track"));
        this.trackName = tag.getString("Name");
        this.durationMs = Math.max(0, tag.getInt("Duration"));
        this.offsetMs = Math.max(0, tag.getInt("Offset"));
        this.originGameTime = tag.getLong("Origin");
        this.playing = tag.getBoolean("Playing");
        this.paused = tag.getBoolean("Paused");
        this.mode = Math.floorMod(tag.getInt("Mode"), 3);
        this.showLyrics = !tag.contains("Lyrics", Tag.TAG_BYTE) || tag.getBoolean("Lyrics");
        int color = tag.getInt("Color");
        this.lyricColor = color == 0 ? DEFAULT_COLOR : (color | 0xFF000000);
        this.range = tag.contains("Range", Tag.TAG_INT) ? clampRange(tag.getInt("Range")) : 48;
        this.session = tag.getInt("Session");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return this.saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public void playTrack(String path, String name, int durationMs, long gameTime) {
        String safePath = sanitizePath(path);
        if (safePath.isEmpty()) {
            return;
        }
        this.trackPath = safePath;
        this.trackName = sanitizeName(name, safePath);
        this.durationMs = Math.max(0, Math.min(durationMs, MAX_DURATION_MS));
        this.offsetMs = 0;
        this.originGameTime = gameTime;
        this.playing = true;
        this.paused = false;
        this.session++;
        this.markDirty();
    }

    public void advanceTrack(int expectedSession, String path, String name, int durationMs, long gameTime) {
        if (expectedSession != this.session || !this.playing || this.paused) {
            return;
        }
        this.playTrack(path, name, durationMs, gameTime);
    }

    public void pause(long gameTime) {
        if (!this.playing || this.paused) {
            return;
        }
        this.offsetMs = this.playbackMs(gameTime);
        this.paused = true;
        this.markDirty();
    }

    public void resume(long gameTime) {
        if (!this.playing || !this.paused) {
            return;
        }
        this.originGameTime = gameTime;
        this.paused = false;
        this.session++;
        this.markDirty();
    }

    public void seek(int positionMs, long gameTime) {
        if (!this.playing) {
            return;
        }
        int clamped = Math.max(0, positionMs);
        if (this.durationMs > 0) {
            clamped = Math.min(clamped, this.durationMs);
        }
        this.offsetMs = clamped;
        this.originGameTime = gameTime;
        if (!this.paused) {
            this.session++;
        }
        this.markDirty();
    }

    public void setMode(int mode) {
        int next = Math.floorMod(mode, 3);
        if (this.mode == next) {
            return;
        }
        this.mode = next;
        this.markDirty();
    }

    public void setShowLyrics(boolean showLyrics) {
        if (this.showLyrics == showLyrics) {
            return;
        }
        this.showLyrics = showLyrics;
        this.markDirty();
    }

    public void setLyricColor(int color) {
        int opaque = color == 0 ? DEFAULT_COLOR : (color | 0xFF000000);
        if (this.lyricColor == opaque) {
            return;
        }
        this.lyricColor = opaque;
        this.markDirty();
    }

    public void setRange(int range) {
        int clamped = clampRange(range);
        if (this.range == clamped) {
            return;
        }
        this.range = clamped;
        this.markDirty();
    }

    public int playbackMs(long gameTime) {
        if (!this.playing) {
            return 0;
        }
        if (this.paused) {
            return this.offsetMs;
        }
        long delta = Math.max(0L, gameTime - this.originGameTime);
        long position = this.offsetMs + delta * 50L;
        if (this.durationMs > 0) {
            position = Math.min(position, this.durationMs);
        }
        return (int) Math.min(position, Integer.MAX_VALUE);
    }

    public void markDirty() {
        this.setChanged();
        if (this.level != null) {
            BlockState state = this.level.getBlockState(this.worldPosition);
            this.level.sendBlockUpdated(this.worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    public String getTrackPath() {
        return this.trackPath;
    }

    public String getTrackName() {
        return this.trackName;
    }

    public int getDurationMs() {
        return this.durationMs;
    }

    public boolean isPlaying() {
        return this.playing;
    }

    public boolean isPaused() {
        return this.paused;
    }

    public int getMode() {
        return this.mode;
    }

    public boolean isShowLyrics() {
        return this.showLyrics;
    }

    public int getLyricColor() {
        return this.lyricColor;
    }

    public int getRange() {
        return this.range;
    }

    public int getSession() {
        return this.session;
    }

    public static int clampRange(int range) {
        return Math.max(RANGE_MIN, Math.min(RANGE_MAX, range));
    }

    public static String sanitizePath(String path) {
        if (path == null) {
            return "";
        }
        String normalized = path.replace('\\', '/').trim();
        if (normalized.isEmpty() || normalized.length() > 512 || normalized.startsWith("/") || normalized.contains(":")) {
            return "";
        }
        String[] parts = normalized.split("/");
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return "";
            }
        }
        return normalized;
    }

    public static String sanitizeName(String name, String path) {
        String value = name == null ? "" : name.replace('\n', ' ').replace('\r', ' ').trim();
        if (value.isEmpty()) {
            int slash = path.lastIndexOf('/');
            value = slash >= 0 ? path.substring(slash + 1) : path;
        }
        if (value.length() > 180) {
            value = value.substring(0, 180);
        }
        return value;
    }
}
