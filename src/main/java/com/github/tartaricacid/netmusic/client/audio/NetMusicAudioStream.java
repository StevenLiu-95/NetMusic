package com.github.tartaricacid.netmusic.client.audio;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.client.api.AudioStreamHandlerManager;
import com.github.tartaricacid.netmusic.config.GeneralConfig;
import net.minecraft.client.sounds.AudioStream;
import org.lwjgl.BufferUtils;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * @author SQwatermark
 */
public class NetMusicAudioStream implements AudioStream {
    private static final ExecutorService AUDIO_STREAM_EXECUTOR = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("NetMusic-AudioStream-Downloader-", 0).factory()
    );

    private final AudioInputStream stream;
    private final int frameSize;
    private final byte[] frame;
    private final int streamingBufferSize;
    private final ConcurrentLinkedQueue<ByteBuffer> audioDataQueue = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean loading = new AtomicBoolean(false);

    private volatile Throwable failed;
    private volatile boolean endOfStream;

    public NetMusicAudioStream(URL url) throws UnsupportedAudioFileException, IOException {
        this(url, 0L);
    }

    public NetMusicAudioStream(URL url, long skipMs) throws UnsupportedAudioFileException, IOException {
        AudioInputStream originalInputStream = AudioStreamHandlerManager.handle(url);
        AudioFormat originalFormat = originalInputStream.getFormat();
        AudioFormat targetFormat = getTargetPCMAudioFormat(originalFormat);
        AudioInputStream targetInputStream = AudioSystem.getAudioInputStream(targetFormat, originalInputStream);

        if (GeneralConfig.ENABLE_STEREO.get()) {
            targetFormat = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, originalFormat.getSampleRate(), 16,
                    1, 2, originalFormat.getSampleRate(), false);
        } else {
            targetFormat = new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, originalFormat.getSampleRate(), 16,
                    2, 4, originalFormat.getSampleRate(), false);
        }

        this.stream = AudioSystem.getAudioInputStream(targetFormat, targetInputStream);
        int rawFrame = this.stream.getFormat().getFrameSize();
        this.frameSize = rawFrame > 0 ? rawFrame : 4;
        this.frame = new byte[this.frameSize];
        this.streamingBufferSize = Math.max(this.frameSize, calculateBufferSize(this.stream.getFormat(), 1));
        this.skipMilliseconds(skipMs);
        pumpBuffers(4);
    }

    private static int calculateBufferSize(AudioFormat format, int seconds) {
        float bytesPerSample = format.getSampleSizeInBits() / 8f;
        int channels = format.getChannels();
        float sampleRate = format.getSampleRate();

        return (int) (seconds * bytesPerSample * channels * sampleRate);
    }

    public void pumpBuffers(int readCount) {
        try {
            for (int i = 0; i < readCount; i++) {
                ByteBuffer byteBuffer = BufferUtils.createByteBuffer(streamingBufferSize);
                int count = 0, bytesRead = 0;
                do {
                    count = this.stream.read(frame);
                    if (count != -1) {
                        byteBuffer.put(frame, 0, count);
                    }
                } while (count != -1 && (bytesRead += frameSize) < streamingBufferSize);
                if (byteBuffer.position() > 0) {
                    byteBuffer.flip();
                    audioDataQueue.offer(byteBuffer);
                }
                if (count == -1) {
                    this.endOfStream = true;
                    break;
                }
            }
        } catch (Throwable e) {
            NetMusic.LOGGER.error("Failed to read audio stream", e);
            this.failed = e;
            try {
                this.stream.close();
            } catch (IOException ignore) {}
        }
    }

    private AudioFormat getTargetPCMAudioFormat(AudioFormat originalFormat) {
        int sampleSizeInBits = originalFormat.getSampleSizeInBits();
        if (sampleSizeInBits == AudioSystem.NOT_SPECIFIED) {
            // mp3 没有位深, 默认转换为 16 位深
            sampleSizeInBits = 16;
        }
        int frameSize = (sampleSizeInBits / 8) * originalFormat.getChannels();
        return new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, originalFormat.getSampleRate(), sampleSizeInBits,
                originalFormat.getChannels(), frameSize, originalFormat.getSampleRate(), false);
    }

    @Override
    public AudioFormat getFormat() {
        return stream.getFormat();
    }

    public boolean isExhausted() {
        return (this.endOfStream || this.failed != null) && this.audioDataQueue.isEmpty();
    }

    public boolean isBroken() {
        return this.failed != null;
    }

    private void skipMilliseconds(long milliseconds) throws IOException {
        if (milliseconds <= 0 || this.endOfStream) {
            return;
        }
        AudioFormat format = this.stream.getFormat();
        int bytesPerFrame = format.getFrameSize();
        if (bytesPerFrame <= 0) {
            bytesPerFrame = Math.max(1, format.getChannels()) * 2;
        }
        float rate = format.getFrameRate();
        if (!(rate > 0)) {
            return;
        }
        long remaining = (long) (milliseconds / 1000.0 * rate) * bytesPerFrame;
        byte[] buffer = new byte[8192];
        while (remaining > 0) {
            int read = this.stream.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                this.endOfStream = true;
                return;
            }
            if (read == 0) {
                return;
            }
            remaining -= read;
        }
    }

    private void loadAudioData() {
        if (failed == null && !endOfStream && audioDataQueue.size() < 4 && loading.compareAndSet(false, true)) {
            AUDIO_STREAM_EXECUTOR.submit(() -> {
                try {
                    pumpBuffers(2);
                } finally {
                    loading.set(false);
                }
            });
        }
    }

    /**
     * 从流中读取音频数据，并返回一个最多包含指定字节数的字节缓冲区。
     * 该方法从流中读取音频帧并将其添加到输出缓冲区，直到缓冲区至少
     * 包含指定数量的字节或到达流的末尾。
     *
     * @param size 要读取的最大字节数
     * @return 字节缓冲区，最多包含要读取的指定字节数
     * @throws IOException 如果在读取音频数据时发生I/O错误
     */
    @Override
    public ByteBuffer read(int size) {
        // 预载音频数据
        loadAudioData();
        if (size <= 0 || audioDataQueue.isEmpty()) {
            return null;
        }
        // 流还没读完时，队列里的数据不够一整块就先等下一次
        if (!endOfStream && (float) size / streamingBufferSize > audioDataQueue.size()) {
            return null;
        }

        int bytesToRead = size;
        ByteBuffer byteBuffer = BufferUtils.createByteBuffer(size);
        do {
            ByteBuffer buffer = audioDataQueue.peek();
            if (buffer == null) {
                break;
            }
            if (buffer.remaining() <= bytesToRead) {
                bytesToRead -= buffer.remaining();
                byteBuffer.put(buffer);
                audioDataQueue.poll();
            } else {
                int oldLimit = buffer.limit();
                buffer.limit(buffer.position() + bytesToRead);
                byteBuffer.put(buffer);
                buffer.limit(oldLimit);
                bytesToRead = 0;
            }
        } while (bytesToRead > 0);
        byteBuffer.flip();
        // 返回包含读取数据的 ByteBuffer
        return byteBuffer;
    }

    @Override
    public void close() throws IOException {
        stream.close();
    }
}
