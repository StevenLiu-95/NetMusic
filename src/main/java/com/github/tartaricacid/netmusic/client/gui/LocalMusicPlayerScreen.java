package com.github.tartaricacid.netmusic.client.gui;

import com.github.tartaricacid.netmusic.client.audio.LocalMusicPlayback;
import com.github.tartaricacid.netmusic.client.library.LocalMusicIndex;
import com.github.tartaricacid.netmusic.client.library.LocalTrack;
import com.github.tartaricacid.netmusic.network.NetworkHandler;
import com.github.tartaricacid.netmusic.network.message.LocalMusicControlMessage;
import com.github.tartaricacid.netmusic.tileentity.TileEntityLocalMusicPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.List;

public class LocalMusicPlayerScreen extends Screen {
    private static final int GUI_W = 448;
    private static final int GUI_H = 268;
    private static final int ROW_H = 32;
    private static final int[] PRESETS = {
            0xFFF4EFE6, 0xFFE2A45A, 0xFFF0D090, 0xFF8FCBB4, 0xFF8EB4E8, 0xFFE7A0B0
    };

    private static final int INK = 0xF014110E;
    private static final int INK_DEEP = 0xFF100E0C;
    private static final int PANEL = 0xFF1C1814;
    private static final int LINE = 0xFF3A3128;
    private static final int ACCENT = 0xFFE2A45A;
    private static final int ACCENT_DIM = 0xFF8C6234;
    private static final int TEXT = 0xFFF4EFE6;
    private static final int MUTED = 0xFF9C9186;
    private static final int ROW = 0xFF221C17;
    private static final int ROW_HOT = 0xFF2C241C;
    private static final int ROW_ON = 0xFF34281C;

    private final BlockPos pos;
    private int left;
    private int top;
    private int scroll;
    private String selectedPath = "";
    private EditBox pathBox;
    private Component folderError;

    private int pressRow = -1;
    private double pressX;
    private double pressY;
    private boolean rowDragging;
    private boolean scrubbing;
    private boolean rangeDragging;
    private boolean hueDragging;
    private boolean brightDragging;
    private boolean scrollDragging;
    private int scrubMs;
    private int rangePreview = -1;
    private boolean pickerOpen;
    private int pickerColor = TileEntityLocalMusicPlayer.DEFAULT_COLOR;
    private float hue;
    private float brightness = 1.0F;
    private double scrollGrabY;
    private int scrollGrab;
    private int lastClickRow = -1;
    private long lastClickTime;

    public LocalMusicPlayerScreen(BlockPos pos) {
        super(Component.translatable("gui.netmusic.local_player.title"));
        this.pos = pos;
        LocalMusicIndex.rescan();
    }

    public static void open(BlockPos pos) {
        Minecraft.getInstance().setScreen(new LocalMusicPlayerScreen(pos));
    }

    @Override
    protected void init() {
        String previous = this.pathBox == null ? LocalMusicIndex.folderText() : this.pathBox.getValue();
        super.init();
        this.left = (this.width - GUI_W) / 2;
        this.top = (this.height - GUI_H) / 2;
        this.pathBox = new EditBox(this.font, this.fieldX(), this.fieldY(), this.fieldW(), 12, Component.translatable("gui.netmusic.local_player.folder"));
        this.pathBox.setMaxLength(512);
        this.pathBox.setBordered(false);
        this.pathBox.setTextColor(TEXT);
        this.pathBox.setHint(Component.translatable("gui.netmusic.local_player.folder_hint"));
        this.pathBox.setValue(previous);
        this.addRenderableWidget(this.pathBox);
    }

    @Override
    public void tick() {
        if (this.player() == null) {
            this.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 先模糊背后的世界。若先画界面再调用 super.render()，
        // Screen.render 里的背景模糊会把已经画好的界面一起糊掉。
        this.renderBlurredBackground(partialTick);
        this.scroll = Mth.clamp(this.scroll, 0, this.maxScroll());
        graphics.fill(0, 0, this.width, this.height, 0x99080605);
        graphics.fill(this.left + 3, this.top + 4, this.left + GUI_W + 3, this.top + GUI_H + 4, 0x50000000);
        graphics.fill(this.left - 1, this.top - 1, this.left + GUI_W + 1, this.top + GUI_H + 1, LINE);
        graphics.fill(this.left, this.top, this.left + GUI_W, this.top + GUI_H, INK);
        graphics.fill(this.left, this.top, this.left + GUI_W, this.top + 2, ACCENT);

        graphics.drawString(this.font, this.title, this.left + 14, this.top + 8, TEXT, false);
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.folder"), this.left + 14, this.fieldY() + 2, MUTED, false);
        graphics.fill(this.fieldX() - 4, this.fieldY() - 3, this.fieldX() + this.fieldW() + 4, this.fieldY() + 15, INK_DEEP);
        graphics.fill(this.fieldX() - 4, this.fieldY() + 14, this.fieldX() + this.fieldW() + 4, this.fieldY() + 15, this.pathBox.isFocused() ? ACCENT : LINE);

        Box apply = this.applyBox();
        boolean applyHot = apply.contains(mouseX, mouseY);
        graphics.fill(apply.x, apply.y, apply.x + apply.w, apply.y + apply.h, applyHot ? ACCENT : ACCENT_DIM);
        this.centered(graphics, Component.translatable("gui.netmusic.local_player.apply"), apply, applyHot ? 0xFF2A1C10 : TEXT);

        this.drawList(graphics, mouseX, mouseY);
        this.drawPlayer(graphics, mouseX, mouseY);
        for (var renderable : this.renderables) {
            renderable.render(graphics, mouseX, mouseY, partialTick);
        }
        if (this.pickerOpen) {
            this.drawPicker(graphics, mouseX, mouseY);
        }
    }

    private void drawList(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.listX();
        int y = this.listY();
        graphics.fill(x, y, x + this.listW(), y + this.listH(), INK_DEEP);
        List<LocalTrack> tracks = LocalMusicIndex.tracks();
        String count = LocalMusicIndex.scanning()
                ? Component.translatable("gui.netmusic.local_player.scanning").getString()
                : Integer.toString(tracks.size());
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.list"), x + 10, y + 8, TEXT, false);
        String countText = count;
        graphics.drawString(this.font, countText, x + this.listW() - 10 - this.font.width(countText), y + 8, MUTED, false);
        Component subtitle = this.folderError != null ? this.folderError : Component.literal(LocalMusicIndex.displayRoot());
        graphics.drawString(this.font, this.ellipsis(subtitle.getString(), this.listW() - 20), x + 10, y + 18, this.folderError != null ? 0xFFE07A62 : MUTED, false);

        int viewY = this.rowTop();
        int viewH = this.rowViewH();
        graphics.enableScissor(x, viewY, x + this.listW() - 6, viewY + viewH);
        TileEntityLocalMusicPlayer player = this.player();
        String playing = player == null ? "" : player.getTrackPath();
        if (tracks.isEmpty()) {
            Component empty = Component.translatable(LocalMusicIndex.scanning()
                    ? "gui.netmusic.local_player.scanning"
                    : "gui.netmusic.local_player.empty");
            graphics.drawWordWrap(this.font, empty, x + 12, viewY + 18, this.listW() - 28, MUTED);
        }
        for (int i = 0; i < tracks.size(); i++) {
            int rowY = viewY + i * ROW_H - this.scroll;
            if (rowY + ROW_H < viewY || rowY > viewY + viewH) {
                continue;
            }
            LocalTrack track = tracks.get(i);
            boolean on = track.relativePath().equals(playing);
            boolean selected = track.relativePath().equals(this.selectedPath);
            boolean hot = !this.rowDragging && mouseX >= x && mouseX < x + this.listW() - 8 && mouseY >= rowY && mouseY < rowY + ROW_H;
            int background = on ? ROW_ON : (selected || hot ? ROW_HOT : ROW);
            graphics.fill(x + 6, rowY + 2, x + this.listW() - 12, rowY + ROW_H - 2, background);
            if (on || selected) {
                graphics.fill(x + 6, rowY + 2, x + 8, rowY + ROW_H - 2, ACCENT);
            }
            this.drawGrip(graphics, x + 12, rowY + 12, hot || this.rowDragging && this.pressRow == i);
            int textX = x + 24;
            int textW = this.listW() - 70;
            graphics.drawString(this.font, this.ellipsis(track.title(), textW), textX, rowY + 6, on ? ACCENT : TEXT, false);
            graphics.drawString(this.font, this.ellipsis(this.detail(track), textW), textX, rowY + 17, MUTED, false);
            if (on && player != null && !player.isPaused()) {
                this.drawMeter(graphics, x + this.listW() - 28, rowY + 12);
            }
        }
        if (this.rowDragging && !tracks.isEmpty()) {
            int drop = this.rowAt(mouseX, mouseY);
            if (drop < 0) {
                drop = mouseY < viewY ? 0 : tracks.size() - 1;
            }
            int lineY = viewY + drop * ROW_H - this.scroll;
            graphics.fill(x + 8, lineY, x + this.listW() - 14, lineY + 2, ACCENT);
        }
        graphics.disableScissor();
        if (this.hasScroll()) {
            Box thumb = this.scrollThumb();
            graphics.fill(thumb.x, viewY, thumb.x + 2, viewY + viewH, 0xFF2A241C);
            graphics.fill(thumb.x, thumb.y, thumb.x + 2, thumb.y + thumb.h, ACCENT_DIM);
        }
    }

    private void drawPlayer(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.playX();
        int y = this.playY();
        graphics.fill(x, y, x + this.playW(), y + this.playH(), PANEL);
        TileEntityLocalMusicPlayer player = this.player();
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.now_playing"), x + 14, y + 10, MUTED, false);

        String title = player == null || player.getTrackName().isEmpty()
                ? Component.translatable("gui.netmusic.local_player.none").getString()
                : player.getTrackName();
        graphics.drawString(this.font, this.ellipsis(title, this.playW() - 28), x + 14, y + 24, TEXT, false);

        LocalTrack track = player == null ? null : LocalMusicIndex.find(player.getTrackPath());
        String meta = track == null ? "" : this.detail(track);
        if (player != null && !player.getTrackPath().isEmpty() && track == null) {
            meta = Component.translatable("gui.netmusic.local_player.missing").getString();
        }
        graphics.drawString(this.font, this.ellipsis(meta, this.playW() - 28), x + 14, y + 36, MUTED, false);

        graphics.fill(x + 14, y + 52, x + this.playW() - 14, y + 74, INK_DEEP);
        String lyric = this.lyricLine(player);
        graphics.drawString(this.font, this.ellipsis(lyric, this.playW() - 36), x + 20, y + 59, player != null && player.isShowLyrics() ? player.getLyricColor() : MUTED, false);

        int position = this.shownPosition(player);
        int duration = player == null ? 0 : player.getDurationMs();
        Box bar = this.progressBox();
        this.drawSlider(graphics, bar, duration <= 0 ? 0.0F : Mth.clamp(position / (float) duration, 0.0F, 1.0F), bar.contains(mouseX, mouseY) || this.scrubbing);
        String time = this.formatTime(position) + (duration > 0 ? " / " + this.formatTime(duration) : "");
        if (LocalMusicPlayback.isBuffering(this.pos)) {
            time = time + "  " + Component.translatable("gui.netmusic.local_player.buffering").getString();
        }
        graphics.drawString(this.font, time, x + 14, bar.y + 10, MUTED, false);

        this.drawTransport(graphics, mouseX, mouseY, player);
        graphics.fill(x + 14, y + 136, x + this.playW() - 14, y + 137, LINE);

        boolean lyrics = player == null || player.isShowLyrics();
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.lyrics"), x + 14, y + 146, TEXT, false);
        this.drawPill(graphics, this.lyricToggle(), lyrics, mouseX, mouseY);

        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.color"), x + 14, y + 168, TEXT, false);
        Box swatch = this.colorSwatch();
        int color = this.pickerOpen ? this.pickerColor : (player == null ? TileEntityLocalMusicPlayer.DEFAULT_COLOR : player.getLyricColor());
        graphics.fill(swatch.x - 1, swatch.y - 1, swatch.x + swatch.w + 1, swatch.y + swatch.h + 1, LINE);
        graphics.fill(swatch.x, swatch.y, swatch.x + swatch.w, swatch.y + swatch.h, color);

        int range = this.rangePreview >= 0 ? this.rangePreview : (player == null ? 48 : player.getRange());
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.range", range), x + 14, y + 190, TEXT, false);
        float rangeT = (range - TileEntityLocalMusicPlayer.RANGE_MIN) / (float) (TileEntityLocalMusicPlayer.RANGE_MAX - TileEntityLocalMusicPlayer.RANGE_MIN);
        this.drawSlider(graphics, this.rangeBox(), rangeT, this.rangeBox().contains(mouseX, mouseY) || this.rangeDragging);
    }

    private void drawTransport(GuiGraphics graphics, int mouseX, int mouseY, TileEntityLocalMusicPlayer player) {
        Box previous = this.transportBox(0);
        Box play = this.transportBox(1);
        Box next = this.transportBox(2);
        Box mode = this.transportBox(3);
        this.drawRoundButton(graphics, previous, previous.contains(mouseX, mouseY), false);
        this.drawRoundButton(graphics, play, play.contains(mouseX, mouseY), true);
        this.drawRoundButton(graphics, next, next.contains(mouseX, mouseY), false);
        boolean modeHot = mode.contains(mouseX, mouseY);
        graphics.fill(mode.x, mode.y, mode.x + mode.w, mode.y + mode.h, modeHot ? 0xFF3A2E22 : INK_DEEP);
        graphics.fill(mode.x, mode.y, mode.x + mode.w, mode.y + 1, ACCENT_DIM);
        this.centered(graphics, Component.translatable(this.modeKey(player == null ? 0 : player.getMode())), mode, ACCENT);

        int icon = 0xFF1A140F;
        this.drawSkip(graphics, previous, icon, true);
        boolean showPause = player != null && player.isPlaying() && !player.isPaused()
                && (this.selectedPath.isEmpty() || this.selectedPath.equals(player.getTrackPath()));
        if (showPause) {
            int px = play.x + play.w / 2;
            int py = play.y + play.h / 2;
            graphics.fill(px - 4, py - 5, px - 1, py + 5, icon);
            graphics.fill(px + 1, py - 5, px + 4, py + 5, icon);
        } else {
            this.drawPlayIcon(graphics, play, icon);
        }
        this.drawSkip(graphics, next, icon, false);
    }

    private void drawPicker(GuiGraphics graphics, int mouseX, int mouseY) {
        Box picker = this.pickerBox();
        graphics.fill(picker.x - 1, picker.y - 1, picker.x + picker.w + 1, picker.y + picker.h + 1, LINE);
        graphics.fill(picker.x, picker.y, picker.x + picker.w, picker.y + picker.h, 0xFF221C17);
        graphics.drawString(this.font, Component.translatable("gui.netmusic.local_player.color"), picker.x + 8, picker.y + 6, TEXT, false);
        this.drawHueBar(graphics, this.hueBox());
        this.drawBrightBar(graphics, this.brightBox());
        Box hue = this.hueBox();
        int hueX = hue.x + Math.round(this.hue * (hue.w - 1));
        graphics.fill(hueX, hue.y - 1, hueX + 2, hue.y + hue.h + 1, TEXT);
        Box bright = this.brightBox();
        int brightX = bright.x + Math.round(Mth.clamp((this.brightness - 0.25F) / 0.75F, 0.0F, 1.0F) * (bright.w - 1));
        graphics.fill(brightX, bright.y - 1, brightX + 2, bright.y + bright.h + 1, TEXT);
        for (int i = 0; i < PRESETS.length; i++) {
            Box chip = this.presetBox(i);
            boolean hot = chip.contains(mouseX, mouseY);
            if (hot) {
                graphics.fill(chip.x - 2, chip.y - 2, chip.x + chip.w + 2, chip.y + chip.h + 2, TEXT);
            }
            graphics.fill(chip.x, chip.y, chip.x + chip.w, chip.y + chip.h, PRESETS[i]);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (this.pathBox != null && !this.pathBox.isMouseOver(mouseX, mouseY)) {
            this.pathBox.setFocused(false);
        }
        if (this.pickerOpen) {
            if (this.hueBox().contains(mouseX, mouseY)) {
                this.hueDragging = true;
                this.updateHue(mouseX);
                return true;
            }
            if (this.brightBox().contains(mouseX, mouseY)) {
                this.brightDragging = true;
                this.updateBrightness(mouseX);
                return true;
            }
            for (int i = 0; i < PRESETS.length; i++) {
                if (this.presetBox(i).contains(mouseX, mouseY)) {
                    this.pickerColor = PRESETS[i];
                    this.send(LocalMusicControlMessage.Action.SET_COLOR, "", "", this.pickerColor, 0);
                    this.pickerOpen = false;
                    return true;
                }
            }
            if (!this.pickerBox().contains(mouseX, mouseY) && !this.colorSwatch().contains(mouseX, mouseY)) {
                this.pickerOpen = false;
            } else if (this.pickerBox().contains(mouseX, mouseY)) {
                return true;
            }
        }
        if (this.applyBox().contains(mouseX, mouseY)) {
            String error = LocalMusicIndex.applyFolder(this.pathBox.getValue());
            this.folderError = error == null ? null : Component.translatable(error);
            this.pathBox.setFocused(false);
            return true;
        }
        if (this.progressBox().contains(mouseX, mouseY)) {
            TileEntityLocalMusicPlayer player = this.player();
            if (player != null && player.isPlaying() && player.getDurationMs() > 0) {
                this.scrubbing = true;
                this.scrubMs = this.positionOn(this.progressBox(), mouseX, player.getDurationMs());
            }
            return true;
        }
        if (this.rangeBox().contains(mouseX, mouseY)) {
            this.rangeDragging = true;
            this.rangePreview = this.rangeOn(mouseX);
            return true;
        }
        if (this.lyricToggle().contains(mouseX, mouseY)) {
            TileEntityLocalMusicPlayer player = this.player();
            boolean enabled = player == null || player.isShowLyrics();
            this.send(LocalMusicControlMessage.Action.SET_LYRICS, "", "", enabled ? 0 : 1, 0);
            return true;
        }
        if (this.colorSwatch().contains(mouseX, mouseY)) {
            TileEntityLocalMusicPlayer player = this.player();
            int color = player == null ? TileEntityLocalMusicPlayer.DEFAULT_COLOR : player.getLyricColor();
            if (this.pickerOpen) {
                this.pickerOpen = false;
            } else {
                this.pickerOpen = true;
                this.pickerColor = color;
                this.hue = hueOf(color);
                this.brightness = Math.max(0.25F, brightnessOf(color));
            }
            return true;
        }
        for (int i = 0; i < 4; i++) {
            if (this.transportBox(i).contains(mouseX, mouseY)) {
                this.onTransport(i);
                return true;
            }
        }
        if (this.scrollThumb().contains(mouseX, mouseY)) {
            this.scrollDragging = true;
            this.scrollGrabY = mouseY;
            this.scrollGrab = this.scroll;
            return true;
        }
        int row = this.rowAt(mouseX, mouseY);
        if (row >= 0) {
            this.pressRow = row;
            this.pressX = mouseX;
            this.pressY = mouseY;
            this.rowDragging = false;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        }
        if (this.hueDragging) {
            this.updateHue(mouseX);
            return true;
        }
        if (this.brightDragging) {
            this.updateBrightness(mouseX);
            return true;
        }
        if (this.scrubbing) {
            TileEntityLocalMusicPlayer player = this.player();
            if (player != null) {
                this.scrubMs = this.positionOn(this.progressBox(), mouseX, player.getDurationMs());
            }
            return true;
        }
        if (this.rangeDragging) {
            this.rangePreview = this.rangeOn(mouseX);
            return true;
        }
        if (this.scrollDragging) {
            int view = this.rowViewH();
            int content = Math.max(view + 1, LocalMusicIndex.tracks().size() * ROW_H);
            double scale = (double) (content - view) / Math.max(1, view - this.scrollThumb().h);
            this.scroll = Mth.clamp(this.scrollGrab + (int) ((mouseY - this.scrollGrabY) * scale), 0, this.maxScroll());
            return true;
        }
        if (this.pressRow >= 0 && !this.rowDragging) {
            if (Math.abs(mouseY - this.pressY) > 4 || Math.abs(mouseX - this.pressX) > 4) {
                this.rowDragging = true;
            }
        }
        return this.rowDragging || super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return super.mouseReleased(mouseX, mouseY, button);
        }
        if (this.hueDragging || this.brightDragging) {
            this.hueDragging = false;
            this.brightDragging = false;
            this.send(LocalMusicControlMessage.Action.SET_COLOR, "", "", this.pickerColor, 0);
            return true;
        }
        if (this.scrubbing) {
            this.scrubbing = false;
            this.send(LocalMusicControlMessage.Action.SEEK, "", "", this.scrubMs, 0);
            return true;
        }
        if (this.rangeDragging) {
            int range = this.rangePreview;
            this.rangeDragging = false;
            this.rangePreview = -1;
            this.send(LocalMusicControlMessage.Action.SET_RANGE, "", "", range, 0);
            return true;
        }
        if (this.scrollDragging) {
            this.scrollDragging = false;
            return true;
        }
        if (this.pressRow >= 0) {
            int from = this.pressRow;
            if (this.rowDragging) {
                int to = this.rowAt(mouseX, mouseY);
                if (to < 0) {
                    to = mouseY < this.rowTop() ? 0 : LocalMusicIndex.tracks().size() - 1;
                }
                LocalMusicIndex.move(from, to);
            } else if (from < LocalMusicIndex.tracks().size()) {
                LocalTrack track = LocalMusicIndex.tracks().get(from);
                long now = System.currentTimeMillis();
                if (from == this.lastClickRow && now - this.lastClickTime < 300) {
                    this.selectedPath = track.relativePath();
                    this.send(LocalMusicControlMessage.Action.PLAY, track.relativePath(), track.title(), 0, track.durationMs());
                    this.lastClickRow = -1;
                } else {
                    this.selectedPath = track.relativePath();
                    this.lastClickRow = from;
                    this.lastClickTime = now;
                }
            }
            this.pressRow = -1;
            this.rowDragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        Box list = new Box(this.listX(), this.listY(), this.listW(), this.listH());
        if (list.contains(mouseX, mouseY)) {
            this.scroll = Mth.clamp(this.scroll - (int) Math.signum(scrollY) * ROW_H, 0, this.maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (this.pathBox.isFocused()) {
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && this.pickerOpen) {
            this.pickerOpen = false;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_SPACE) {
            this.onPlayPressed();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
            TileEntityLocalMusicPlayer player = this.player();
            if (player != null && player.isPlaying() && player.getDurationMs() > 0) {
                int delta = keyCode == GLFW.GLFW_KEY_LEFT ? -5000 : 5000;
                int position = Mth.clamp(this.shownPosition(player) + delta, 0, player.getDurationMs());
                this.send(LocalMusicControlMessage.Action.SEEK, "", "", position, 0);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void onTransport(int index) {
        switch (index) {
            case 0 -> this.onStep(-1);
            case 1 -> this.onPlayPressed();
            case 2 -> this.onStep(1);
            default -> {
                TileEntityLocalMusicPlayer player = this.player();
                int mode = player == null ? 0 : (player.getMode() + 1) % 3;
                this.send(LocalMusicControlMessage.Action.SET_MODE, "", "", mode, 0);
            }
        }
    }

    private void onPlayPressed() {
        TileEntityLocalMusicPlayer player = this.player();
        if (player == null) {
            return;
        }
        LocalTrack selected = LocalMusicIndex.find(this.selectedPath);
        boolean same = selected == null || selected.relativePath().equals(player.getTrackPath());
        if (player.isPlaying() && same) {
            this.send(player.isPaused() ? LocalMusicControlMessage.Action.RESUME : LocalMusicControlMessage.Action.PAUSE, "", "", 0, 0);
            return;
        }
        LocalTrack track = selected != null ? selected : LocalMusicIndex.first();
        if (track == null) {
            return;
        }
        this.selectedPath = track.relativePath();
        this.send(LocalMusicControlMessage.Action.PLAY, track.relativePath(), track.title(), 0, track.durationMs());
    }

    private void onStep(int delta) {
        TileEntityLocalMusicPlayer player = this.player();
        String current = player != null && !player.getTrackPath().isEmpty() ? player.getTrackPath() : this.selectedPath;
        LocalTrack track = LocalMusicIndex.step(current, delta);
        if (track == null) {
            return;
        }
        this.selectedPath = track.relativePath();
        this.send(LocalMusicControlMessage.Action.PLAY, track.relativePath(), track.title(), 0, track.durationMs());
    }

    private void send(LocalMusicControlMessage.Action action, String path, String name, int arg, int duration) {
        NetworkHandler.sendToServer(new LocalMusicControlMessage(this.pos, action, path, name, arg, duration));
    }

    private TileEntityLocalMusicPlayer player() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return null;
        }
        return minecraft.level.getBlockEntity(this.pos) instanceof TileEntityLocalMusicPlayer player ? player : null;
    }

    private int shownPosition(TileEntityLocalMusicPlayer player) {
        if (this.scrubbing) {
            return this.scrubMs;
        }
        return player == null ? 0 : LocalMusicPlayback.displayPositionMs(player);
    }

    private String lyricLine(TileEntityLocalMusicPlayer player) {
        if (player == null || !player.isPlaying()) {
            return Component.translatable("gui.netmusic.local_player.lyrics_empty").getString();
        }
        if (!player.isShowLyrics()) {
            return Component.translatable("gui.netmusic.local_player.lyrics_off").getString();
        }
        if (player.clientLyric == null || player.clientLyric.isBlank()) {
            return Component.translatable("gui.netmusic.local_player.lyrics_empty").getString();
        }
        return player.clientLyric;
    }

    private String detail(LocalTrack track) {
        StringBuilder builder = new StringBuilder();
        if (!track.artist().isEmpty()) {
            builder.append(track.artist()).append(" · ");
        }
        builder.append(track.format());
        if (track.durationMs() > 0) {
            builder.append(" · ").append(this.formatTime(track.durationMs()));
        }
        builder.append(" · ").append(this.formatSize(track.sizeBytes()));
        return builder.toString();
    }

    private String modeKey(int mode) {
        return switch (mode) {
            case TileEntityLocalMusicPlayer.MODE_REPEAT -> "gui.netmusic.local_player.mode.repeat";
            case TileEntityLocalMusicPlayer.MODE_SHUFFLE -> "gui.netmusic.local_player.mode.shuffle";
            default -> "gui.netmusic.local_player.mode.sequential";
        };
    }

    private void updateHue(double mouseX) {
        Box hue = this.hueBox();
        this.hue = Mth.clamp((float) ((mouseX - hue.x) / Math.max(1, hue.w - 1)), 0.0F, 0.999F);
        this.pickerColor = hsb(this.hue, 0.62F, this.brightness);
    }

    private void updateBrightness(double mouseX) {
        Box bright = this.brightBox();
        float t = Mth.clamp((float) ((mouseX - bright.x) / Math.max(1, bright.w - 1)), 0.0F, 1.0F);
        this.brightness = 0.25F + t * 0.75F;
        this.pickerColor = hsb(this.hue, 0.62F, this.brightness);
    }

    private int positionOn(Box bar, double mouseX, int duration) {
        float t = Mth.clamp((float) ((mouseX - bar.x) / Math.max(1, bar.w)), 0.0F, 1.0F);
        return Math.round(t * duration);
    }

    private int rangeOn(double mouseX) {
        Box bar = this.rangeBox();
        float t = Mth.clamp((float) ((mouseX - bar.x) / Math.max(1, bar.w)), 0.0F, 1.0F);
        int span = TileEntityLocalMusicPlayer.RANGE_MAX - TileEntityLocalMusicPlayer.RANGE_MIN;
        return TileEntityLocalMusicPlayer.RANGE_MIN + Math.round(t * span);
    }

    private int rowAt(double mouseX, double mouseY) {
        if (mouseX < this.listX() || mouseX >= this.listX() + this.listW() - 8) {
            return -1;
        }
        if (mouseY < this.rowTop() || mouseY >= this.rowTop() + this.rowViewH()) {
            return -1;
        }
        int index = (int) ((mouseY - this.rowTop() + this.scroll) / ROW_H);
        if (index < 0 || index >= LocalMusicIndex.tracks().size()) {
            return -1;
        }
        return index;
    }

    private int maxScroll() {
        return Math.max(0, LocalMusicIndex.tracks().size() * ROW_H - this.rowViewH());
    }

    private boolean hasScroll() {
        return this.maxScroll() > 0;
    }

    private Box scrollThumb() {
        int view = this.rowViewH();
        int content = Math.max(view, LocalMusicIndex.tracks().size() * ROW_H);
        int thumb = Math.max(16, view * view / content);
        int travel = Math.max(1, view - thumb);
        int y = this.rowTop() + (this.maxScroll() == 0 ? 0 : this.scroll * travel / this.maxScroll());
        return new Box(this.listX() + this.listW() - 6, y, 2, thumb);
    }

    private int fieldX() {
        return this.left + 14 + this.font.width(Component.translatable("gui.netmusic.local_player.folder")) + 8;
    }

    private int fieldY() {
        return this.top + 24;
    }

    private int fieldW() {
        return this.applyBox().x - 8 - this.fieldX();
    }

    private Box applyBox() {
        return new Box(this.left + GUI_W - 56, this.top + 21, 42, 16);
    }

    private int listX() {
        return this.left + 10;
    }

    private int listY() {
        return this.top + 46;
    }

    private int listW() {
        return 204;
    }

    private int listH() {
        return 212;
    }

    private int rowTop() {
        return this.listY() + 30;
    }

    private int rowViewH() {
        return this.listH() - 38;
    }

    private int playX() {
        return this.left + 222;
    }

    private int playY() {
        return this.top + 46;
    }

    private int playW() {
        return 216;
    }

    private int playH() {
        return 212;
    }

    private Box progressBox() {
        return new Box(this.playX() + 14, this.playY() + 82, this.playW() - 28, 8);
    }

    private Box rangeBox() {
        return new Box(this.playX() + 14, this.playY() + 202, this.playW() - 28, 8);
    }

    private Box lyricToggle() {
        return new Box(this.playX() + this.playW() - 36, this.playY() + 144, 22, 12);
    }

    private Box colorSwatch() {
        return new Box(this.playX() + this.playW() - 30, this.playY() + 166, 14, 14);
    }

    private Box transportBox(int index) {
        int previous = 20;
        int play = 28;
        int next = 20;
        int mode = 54;
        int width = previous + 6 + play + 6 + next + 14 + mode;
        int start = this.playX() + (this.playW() - width) / 2;
        int y = this.playY() + 102;
        return switch (index) {
            case 0 -> new Box(start, y + 4, previous, previous);
            case 1 -> new Box(start + previous + 6, y, play, play);
            case 2 -> new Box(start + previous + 6 + play + 6, y + 4, next, next);
            default -> new Box(start + previous + 6 + play + 6 + next + 14, y + 4, mode, 20);
        };
    }

    private Box pickerBox() {
        Box swatch = this.colorSwatch();
        int width = 168;
        int height = 78;
        int x = Math.max(this.left + 8, swatch.x + swatch.w - width);
        int y = swatch.y - height - 6;
        if (y < this.top + 4) {
            y = swatch.y + swatch.h + 6;
        }
        return new Box(x, y, width, height);
    }

    private Box hueBox() {
        Box picker = this.pickerBox();
        return new Box(picker.x + 8, picker.y + 20, picker.w - 16, 8);
    }

    private Box brightBox() {
        Box picker = this.pickerBox();
        return new Box(picker.x + 8, picker.y + 36, picker.w - 16, 8);
    }

    private Box presetBox(int index) {
        Box picker = this.pickerBox();
        return new Box(picker.x + 8 + index * 26, picker.y + 54, 16, 12);
    }

    private void drawSlider(GuiGraphics graphics, Box box, float amount, boolean hot) {
        int mid = box.y + box.h / 2;
        graphics.fill(box.x, mid - 1, box.x + box.w, mid + 2, 0xFF2E2822);
        int fill = box.x + Math.round(Mth.clamp(amount, 0.0F, 1.0F) * box.w);
        graphics.fill(box.x, mid - 1, fill, mid + 2, ACCENT);
        int knob = Math.max(box.x, fill - 2);
        int radius = hot ? 4 : 3;
        this.fillCircle(graphics, knob, mid, radius, hot ? TEXT : ACCENT);
    }

    private void drawPill(GuiGraphics graphics, Box box, boolean enabled, int mouseX, int mouseY) {
        graphics.fill(box.x, box.y, box.x + box.w, box.y + box.h, enabled ? ACCENT_DIM : 0xFF2A241C);
        int knob = enabled ? box.x + box.w - box.h + 2 : box.x + 2;
        graphics.fill(knob, box.y + 2, knob + box.h - 4, box.y + box.h - 2, enabled ? ACCENT : MUTED);
        if (box.contains(mouseX, mouseY)) {
            graphics.fill(box.x, box.y, box.x + box.w, box.y + 1, ACCENT);
        }
    }

    private void drawRoundButton(GuiGraphics graphics, Box box, boolean hot, boolean filled) {
        int color = filled ? (hot ? 0xFFF0C27A : ACCENT) : (hot ? 0xFF3A2E22 : INK_DEEP);
        this.fillCircle(graphics, box.x + box.w / 2, box.y + box.h / 2, box.w / 2, color);
    }

    private void drawPlayIcon(GuiGraphics graphics, Box box, int color) {
        int size = 9;
        int x = box.x + (box.w - size) / 2 + 1;
        int y = box.y + (box.h - size) / 2;
        for (int row = 0; row < size; row++) {
            int span = row < size / 2 ? row + 1 : size - row;
            graphics.fill(x, y + row, x + Math.max(1, span), y + row + 1, color);
        }
    }

    private void drawSkip(GuiGraphics graphics, Box box, int color, boolean previous) {
        int x = box.x + (box.w - 10) / 2;
        int y = box.y + (box.h - 8) / 2;
        if (previous) {
            graphics.fill(x, y, x + 2, y + 8, color);
            for (int row = 0; row < 8; row++) {
                int span = row < 4 ? row + 1 : 8 - row;
                graphics.fill(x + 3 + 6 - span, y + row, x + 9, y + row + 1, color);
            }
        } else {
            graphics.fill(x + 8, y, x + 10, y + 8, color);
            for (int row = 0; row < 8; row++) {
                int span = row < 4 ? row + 1 : 8 - row;
                graphics.fill(x, y + row, x + Math.max(1, span), y + row + 1, color);
            }
        }
    }

    private void drawGrip(GuiGraphics graphics, int x, int y, boolean hot) {
        int color = hot ? ACCENT : 0xFF5C534A;
        for (int row = 0; row < 3; row++) {
            graphics.fill(x, y + row * 3, x + 2, y + row * 3 + 2, color);
            graphics.fill(x + 4, y + row * 3, x + 6, y + row * 3 + 2, color);
        }
    }

    private void drawMeter(GuiGraphics graphics, int x, int y) {
        int tick = (int) (System.currentTimeMillis() / 140L);
        for (int i = 0; i < 3; i++) {
            int height = 3 + (tick + i * 2) % 4 * 2;
            graphics.fill(x + i * 4, y + 8 - height, x + i * 4 + 2, y + 8, ACCENT);
        }
    }

    private void drawHueBar(GuiGraphics graphics, Box box) {
        for (int i = 0; i < box.w; i++) {
            graphics.fill(box.x + i, box.y, box.x + i + 1, box.y + box.h, hsb(i / (float) box.w, 0.62F, 1.0F));
        }
    }

    private void drawBrightBar(GuiGraphics graphics, Box box) {
        for (int i = 0; i < box.w; i++) {
            graphics.fill(box.x + i, box.y, box.x + i + 1, box.y + box.h, hsb(this.hue, 0.62F, 0.25F + 0.75F * i / box.w));
        }
    }

    private void fillCircle(GuiGraphics graphics, int centerX, int centerY, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int span = (int) Math.round(Math.sqrt(radius * radius - dy * dy));
            graphics.fill(centerX - span, centerY + dy, centerX + span + 1, centerY + dy + 1, color);
        }
    }

    private void centered(GuiGraphics graphics, Component text, Box box, int color) {
        int textWidth = this.font.width(text);
        graphics.drawString(this.font, text, box.x + (box.w - textWidth) / 2, box.y + (box.h - 8) / 2, color, false);
    }

    private String ellipsis(String text, int maxWidth) {
        if (text == null || text.isEmpty() || this.font.width(text) <= maxWidth) {
            return text == null ? "" : text;
        }
        String dots = "...";
        int limit = maxWidth - this.font.width(dots);
        String cut = text;
        while (!cut.isEmpty() && this.font.width(cut) > limit) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + dots;
    }

    private String formatTime(int millis) {
        int seconds = Math.max(0, millis) / 1000;
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024) + " KB";
        }
        return String.format("%.1f MB", bytes / 1048576.0);
    }

    private static int hsb(float hue, float saturation, float value) {
        float wrapped = (hue % 1.0F + 1.0F) % 1.0F;
        float sector = wrapped * 6.0F;
        int index = (int) sector;
        float fraction = sector - index;
        float p = value * (1.0F - saturation);
        float q = value * (1.0F - saturation * fraction);
        float t = value * (1.0F - saturation * (1.0F - fraction));
        float red;
        float green;
        float blue;
        switch (index) {
            case 0 -> { red = value; green = t; blue = p; }
            case 1 -> { red = q; green = value; blue = p; }
            case 2 -> { red = p; green = value; blue = t; }
            case 3 -> { red = p; green = q; blue = value; }
            case 4 -> { red = t; green = p; blue = value; }
            default -> { red = value; green = p; blue = q; }
        }
        return 0xFF000000 | (Math.round(red * 255.0F) << 16) | (Math.round(green * 255.0F) << 8) | Math.round(blue * 255.0F);
    }

    private static float hueOf(int color) {
        float red = ((color >> 16) & 255) / 255.0F;
        float green = ((color >> 8) & 255) / 255.0F;
        float blue = (color & 255) / 255.0F;
        float max = Math.max(red, Math.max(green, blue));
        float min = Math.min(red, Math.min(green, blue));
        float delta = max - min;
        if (delta == 0.0F) {
            return 0.0F;
        }
        float hue;
        if (max == red) {
            hue = ((green - blue) / delta) % 6.0F;
        } else if (max == green) {
            hue = (blue - red) / delta + 2.0F;
        } else {
            hue = (red - green) / delta + 4.0F;
        }
        hue /= 6.0F;
        return hue < 0.0F ? hue + 1.0F : hue;
    }

    private static float brightnessOf(int color) {
        float red = ((color >> 16) & 255) / 255.0F;
        float green = ((color >> 8) & 255) / 255.0F;
        float blue = (color & 255) / 255.0F;
        return Math.max(red, Math.max(green, blue));
    }

    private record Box(int x, int y, int w, int h) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseY >= this.y && mouseX < this.x + this.w && mouseY < this.y + this.h;
        }
    }
}
