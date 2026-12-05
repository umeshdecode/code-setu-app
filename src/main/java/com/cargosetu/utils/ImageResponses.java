package com.cargosetu.utils;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.concurrent.TimeUnit;

/**
 * Streams stored images (company logo/seal/signature, profile photos) through the API,
 * so apps don't depend on S3 presigned URLs that expire or that a device cannot reach.
 */
public final class ImageResponses {

    private ImageResponses() {
    }

    public static ResponseEntity<byte[]> image(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        return ResponseEntity.ok()
                .contentType(sniff(bytes))
                // Clients add ?v=<key> to the URL, so a replaced image gets a new URL.
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .body(bytes);
    }

    /** Detects the image type from the first bytes (stored keys don't always keep the extension). */
    static MediaType sniff(byte[] b) {
        if (b.length >= 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return MediaType.IMAGE_PNG;
        }
        if (b.length >= 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
            return MediaType.IMAGE_GIF;
        }
        if (b.length >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return MediaType.parseMediaType("image/webp");
        }
        return MediaType.IMAGE_JPEG;
    }
}
