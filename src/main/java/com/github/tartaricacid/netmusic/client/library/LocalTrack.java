package com.github.tartaricacid.netmusic.client.library;

public record LocalTrack(String relativePath, String title, String artist, String format, long sizeBytes, int durationMs) {
}
