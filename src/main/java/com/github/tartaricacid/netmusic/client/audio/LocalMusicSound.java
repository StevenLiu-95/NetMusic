package com.github.tartaricacid.netmusic.client.audio;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.init.InitSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public class LocalMusicSound extends AbstractTickableSoundInstance {
    private final URL songUrl;
    private final int startMs;
    private final int durationMs;
    private int audibleTicks;
    private volatile NetMusicAudioStream decoded;
    private volatile boolean broken;
    private volatile boolean finished;

    public LocalMusicSound(BlockPos pos, URL songUrl, int startMs, int durationMs) {
        super(InitSounds.NET_MUSIC.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.songUrl = songUrl;
        this.startMs = Math.max(0, startMs);
        this.durationMs = Math.max(0, durationMs);
        this.x = pos.getX() + 0.5F;
        this.y = pos.getY() + 0.5F;
        this.z = pos.getZ() + 0.5F;
        this.volume = 1.0F;
    }

    public void moveTo(BlockPos pos) {
        this.x = pos.getX() + 0.5F;
        this.y = pos.getY() + 0.5F;
        this.z = pos.getZ() + 0.5F;
    }

    public void setAudibleRange(int range) {
        // 原版线性衰减距离约为 16 * volume
        this.volume = Math.max(1, range) / 16.0F;
    }

    public void halt() {
        this.stop();
    }

    public boolean hasAudio() {
        return this.decoded != null;
    }

    public boolean isBroken() {
        return this.broken;
    }

    public boolean isFinished() {
        return this.finished;
    }

    public int playedMs() {
        int position = this.startMs;
        if (this.decoded != null) {
            position += this.audibleTicks * 50;
        }
        if (this.durationMs > 0) {
            return Math.min(position, this.durationMs);
        }
        return position;
    }

    @Override
    public void tick() {
        if (this.broken || (this.decoded != null && this.decoded.isBroken())) {
            this.broken = true;
            this.stop();
            return;
        }
        if (this.decoded == null) {
            return;
        }
        this.audibleTicks++;
        boolean reachedEnd = this.durationMs > 0
                ? this.playedMs() >= this.durationMs
                : this.decoded.isExhausted() && this.audibleTicks > 10;
        if (reachedEnd) {
            this.finished = true;
            this.stop();
            return;
        }
        Level level = Minecraft.getInstance().level;
        if (level != null && this.audibleTicks % 10 == 0) {
            level.addParticle(ParticleTypes.NOTE,
                    this.x - 0.5 + level.random.nextDouble(),
                    this.y + 0.7 + level.random.nextDouble(),
                    this.z - 0.5 + level.random.nextDouble(),
                    level.random.nextInt(3), 0.0, 0.0);
        }
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound sound, boolean looping) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                NetMusicAudioStream stream = new NetMusicAudioStream(this.songUrl, this.startMs);
                this.decoded = stream;
                return stream;
            } catch (Exception exception) {
                this.broken = true;
                NetMusic.LOGGER.error("Failed to open local music {}", this.songUrl, exception);
                Minecraft.getInstance().execute(this::showError);
                try {
                    InputStream input = Minecraft.getInstance().getResourceManager().open(NetMusicSound.ERROR_SOUND);
                    return new JOrbisAudioStream(input);
                } catch (IOException ioException) {
                    throw new CompletionException(ioException);
                }
            }
        }, net.minecraft.Util.backgroundExecutor());
    }

    private void showError() {
        Minecraft.getInstance().gui.setOverlayMessage(Component.translatable("message.netmusic.local_music_player.play_error"), false);
    }
}
