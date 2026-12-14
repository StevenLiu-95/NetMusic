package com.github.tartaricacid.netmusic.client.library;

import com.github.tartaricacid.netmusic.NetMusic;
import com.github.tartaricacid.netmusic.tileentity.TileEntityLocalMusicPlayer;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.minecraft.Util;
import net.neoforged.fml.loading.FMLPaths;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

public final class LocalMusicIndex {
    public static final String DEFAULT_FOLDER = "local_music";
    private static final int MAX_TRACKS = 500;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path CONFIG = Path.of("config", "net_music", "local_player.json");
    private static final Set<String> EXTENSIONS = Set.of(
            "mp3", "flac", "aac", "m4a", "mp4", "wav", "aiff", "aif", "aifc", "au", "snd"
    );
    private static final Object LOCK = new Object();

    private static String folderText = DEFAULT_FOLDER;
    private static List<String> order = new ArrayList<>();
    private static volatile List<LocalTrack> tracks = List.of();
    private static volatile boolean scanning;
    private static int generation;

    private LocalMusicIndex() {
    }

    public static void load() {
        synchronized (LOCK) {
            if (Files.isRegularFile(CONFIG)) {
                try (Reader reader = Files.newBufferedReader(CONFIG, StandardCharsets.UTF_8)) {
                    Store store = GSON.fromJson(reader, Store.class);
                    if (store != null) {
                        if (store.folder != null && !store.folder.isBlank()) {
                            folderText = store.folder.trim();
                        }
                        if (store.order != null) {
                            order = new ArrayList<>(store.order);
                        }
                    }
                } catch (Exception e) {
                    NetMusic.LOGGER.error("Failed to read local music folder config", e);
                }
            }
        }
        applyFolder(folderText);
    }

    public static String applyFolder(String typed) {
        String value = typed == null || typed.isBlank() ? DEFAULT_FOLDER : typed.trim();
        Path path = resolveRoot(value);
        if (Files.exists(path) && !Files.isDirectory(path)) {
            return "gui.netmusic.local_player.folder_not_dir";
        }
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            NetMusic.LOGGER.error("Failed to create local music folder {}", path, e);
            return "gui.netmusic.local_player.folder_missing";
        }
        synchronized (LOCK) {
            folderText = value;
            saveUnlocked();
        }
        rescan();
        return null;
    }

    public static void rescan() {
        final int token;
        final String folder;
        synchronized (LOCK) {
            token = ++generation;
            scanning = true;
            folder = folderText;
        }
        CompletableFuture.runAsync(() -> {
            List<LocalTrack> found;
            try {
                found = collect(resolveRoot(folder));
            } catch (Exception e) {
                NetMusic.LOGGER.error("Failed to scan local music folder", e);
                found = List.of();
            }
            synchronized (LOCK) {
                if (token != generation) {
                    return;
                }
                List<LocalTrack> sorted = sort(found, order);
                tracks = List.copyOf(sorted);
                order = new ArrayList<>(sorted.stream().map(LocalTrack::relativePath).toList());
                scanning = false;
                saveUnlocked();
            }
        }, Util.backgroundExecutor());
    }

    public static void move(int from, int to) {
        synchronized (LOCK) {
            List<LocalTrack> list = new ArrayList<>(tracks);
            if (from < 0 || from >= list.size() || to < 0 || to >= list.size() || from == to) {
                return;
            }
            LocalTrack track = list.remove(from);
            list.add(to, track);
            tracks = List.copyOf(list);
            order = new ArrayList<>(list.stream().map(LocalTrack::relativePath).toList());
            saveUnlocked();
        }
    }

    public static List<LocalTrack> tracks() {
        return tracks;
    }

    public static boolean scanning() {
        return scanning;
    }

    public static String folderText() {
        return folderText;
    }

    public static String displayRoot() {
        Path root = resolveRoot(folderText);
        Path game = FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
        if (root.startsWith(game)) {
            Path relative = game.relativize(root);
            String text = relative.toString();
            return text.isEmpty() ? "." : text;
        }
        return root.toString();
    }

    public static Path resolve(String relativePath) {
        String safe = TileEntityLocalMusicPlayer.sanitizePath(relativePath);
        if (safe.isEmpty()) {
            return null;
        }
        Path root = resolveRoot(folderText);
        Path file = root.resolve(safe.replace('/', java.io.File.separatorChar)).normalize();
        if (!file.startsWith(root)) {
            return null;
        }
        return file;
    }

    public static LocalTrack find(String relativePath) {
        if (relativePath == null || relativePath.isEmpty()) {
            return null;
        }
        for (LocalTrack track : tracks) {
            if (track.relativePath().equals(relativePath)) {
                return track;
            }
        }
        return null;
    }

    public static LocalTrack first() {
        List<LocalTrack> list = tracks;
        return list.isEmpty() ? null : list.get(0);
    }

    public static LocalTrack step(String relativePath, int delta) {
        List<LocalTrack> list = tracks;
        if (list.isEmpty()) {
            return null;
        }
        int index = indexOf(list, relativePath);
        if (index < 0) {
            return delta < 0 ? list.get(list.size() - 1) : list.get(0);
        }
        return list.get(Math.floorMod(index + delta, list.size()));
    }

    public static LocalTrack nextAfter(String relativePath, int mode) {
        List<LocalTrack> list = tracks;
        if (list.isEmpty()) {
            return null;
        }
        if (mode == TileEntityLocalMusicPlayer.MODE_REPEAT) {
            LocalTrack current = find(relativePath);
            return current != null ? current : list.get(0);
        }
        if (mode == TileEntityLocalMusicPlayer.MODE_SHUFFLE) {
            if (list.size() == 1) {
                return list.get(0);
            }
            int index = indexOf(list, relativePath);
            if (index < 0) {
                return list.get(ThreadLocalRandom.current().nextInt(list.size()));
            }
            int pick = ThreadLocalRandom.current().nextInt(list.size() - 1);
            if (pick >= index) {
                pick++;
            }
            return list.get(pick);
        }
        return step(relativePath, 1);
    }

    private static List<LocalTrack> collect(Path root) throws IOException {
        List<LocalTrack> found = new ArrayList<>();
        if (!Files.isDirectory(root)) {
            return found;
        }
        try (Stream<Path> walk = Files.walk(root, 8)) {
            Iterator<Path> iterator = walk.iterator();
            while (iterator.hasNext() && found.size() < MAX_TRACKS) {
                Path file = iterator.next();
                if (!Files.isRegularFile(file) || isHidden(file)) {
                    continue;
                }
                String extension = extension(file.getFileName().toString());
                if (!EXTENSIONS.contains(extension)) {
                    continue;
                }
                LocalTrack track = probe(root, file, extension);
                if (track != null) {
                    found.add(track);
                }
            }
        }
        return found;
    }

    private static LocalTrack probe(Path root, Path file, String extension) {
        try {
            Path relative = root.relativize(file).normalize();
            if (relative.isAbsolute() || relative.startsWith("..")) {
                return null;
            }
            String relativePath = relative.toString().replace('\\', '/');
            if (TileEntityLocalMusicPlayer.sanitizePath(relativePath).isEmpty()) {
                return null;
            }
            AudioFileFormat fileFormat = AudioSystem.getAudioFileFormat(file.toFile());
            String fileName = file.getFileName().toString();
            int dot = fileName.lastIndexOf('.');
            String fallbackTitle = dot > 0 ? fileName.substring(0, dot) : fileName;
            String title = property(fileFormat, "title");
            if (title.isEmpty()) {
                title = fallbackTitle;
            }
            String artist = property(fileFormat, "author");
            if (artist.isEmpty()) {
                artist = property(fileFormat, "artist");
            }
            if (artist.isEmpty()) {
                artist = property(fileFormat, "albumartist");
            }
            return new LocalTrack(relativePath, title, artist, extension.toUpperCase(Locale.ROOT), Files.size(file), duration(fileFormat));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int duration(AudioFileFormat fileFormat) {
        AudioFormat format = fileFormat.getFormat();
        long frames = fileFormat.getFrameLength();
        if (frames > 0 && format.getFrameRate() > 0) {
            return (int) Math.min(Integer.MAX_VALUE, Math.round(frames * 1000.0 / format.getFrameRate()));
        }
        Object value = fileFormat.properties().get("duration");
        if (value instanceof Number number && number.longValue() > 0) {
            return (int) Math.min(Integer.MAX_VALUE, number.longValue() / 1000L);
        }
        return 0;
    }

    private static String property(AudioFileFormat fileFormat, String key) {
        Object value = fileFormat.properties().get(key);
        if (value == null) {
            return "";
        }
        String text = value.toString().trim();
        return "null".equalsIgnoreCase(text) ? "" : text;
    }

    private static List<LocalTrack> sort(List<LocalTrack> found, List<String> savedOrder) {
        List<LocalTrack> sorted = new ArrayList<>();
        List<LocalTrack> remaining = new ArrayList<>(found);
        for (String path : savedOrder) {
            for (int i = 0; i < remaining.size(); i++) {
                if (remaining.get(i).relativePath().equals(path)) {
                    sorted.add(remaining.remove(i));
                    break;
                }
            }
        }
        remaining.sort(Comparator.comparing(LocalTrack::title, String.CASE_INSENSITIVE_ORDER));
        sorted.addAll(remaining);
        return sorted;
    }

    private static int indexOf(List<LocalTrack> list, String relativePath) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).relativePath().equals(relativePath)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isHidden(Path file) {
        try {
            return Files.isHidden(file) || file.getFileName().toString().startsWith(".");
        } catch (IOException ignored) {
            return false;
        }
    }

    private static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot < 0 || dot == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static Path resolveRoot(String folder) {
        Path path = Path.of(folder);
        if (!path.isAbsolute()) {
            path = FMLPaths.GAMEDIR.get().resolve(path);
        }
        return path.toAbsolutePath().normalize();
    }

    private static void saveUnlocked() {
        try {
            Files.createDirectories(CONFIG.getParent());
            Store store = new Store();
            store.folder = folderText;
            store.order = new ArrayList<>(order);
            try (Writer writer = Files.newBufferedWriter(CONFIG, StandardCharsets.UTF_8)) {
                GSON.toJson(store, writer);
            }
        } catch (IOException e) {
            NetMusic.LOGGER.error("Failed to save local music folder config", e);
        }
    }

    private static final class Store {
        private String folder = DEFAULT_FOLDER;
        private List<String> order = new ArrayList<>();
    }
}
