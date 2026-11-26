package com.vibesync.model;

/**
 * Represents a regional music track returned by the VibeSync playlist API.
 */
public record Song(
        String title,
        String artist,
        String artwork,
        String previewUrl,
        String spotifyUrl
) {}
