package com.github.tartaricacid.netmusic.client;

import net.minecraft.core.BlockPos;

import java.util.function.Consumer;

/**
 * 通用代码打开本地播放器界面的钩子。具体界面由客户端模组入口注册。
 */
public final class LocalMusicClientAccess {
    public static Consumer<BlockPos> OPEN_SCREEN = pos -> {
    };

    private LocalMusicClientAccess() {
    }
}
