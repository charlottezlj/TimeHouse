package com.restartday.fitness.app;

/** Immutable image payload with an optional caption to bind images to meals in batch AI calls. */
final class AiImage {
    final String caption;
    final byte[] bytes;
    final String mimeType;

    AiImage(String caption, byte[] bytes, String mimeType) {
        this.caption = caption == null ? "" : caption;
        this.bytes = bytes;
        this.mimeType = mimeType == null || mimeType.isEmpty() ? "image/jpeg" : mimeType;
    }
}
