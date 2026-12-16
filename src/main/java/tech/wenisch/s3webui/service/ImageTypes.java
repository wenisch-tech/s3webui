// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Recognises the raster image formats that may be shown inline, by their first bytes. Object names and
 * stored content types are chosen by whoever uploaded the object and are not trusted. SVG is left out on
 * purpose because it can carry script.
 */
public final class ImageTypes {

    /** Bytes of an object needed to recognise any supported format. */
    public static final int HEADER_LENGTH = 12;

    private ImageTypes() {
    }

    public static Optional<String> detect(byte[] header) {
        // One char per byte, so signatures can be compared as strings.
        String start = new String(header, StandardCharsets.ISO_8859_1);
        if (start.startsWith("\u0089PNG\r\n\u001a\n")) {
            return Optional.of("image/png");
        }
        if (start.startsWith("\u00ff\u00d8\u00ff")) {
            return Optional.of("image/jpeg");
        }
        if (start.startsWith("GIF87a") || start.startsWith("GIF89a")) {
            return Optional.of("image/gif");
        }
        if (start.startsWith("RIFF") && start.startsWith("WEBP", 8)) {
            return Optional.of("image/webp");
        }
        if (start.startsWith("ftypavif", 4) || start.startsWith("ftypavis", 4)) {
            return Optional.of("image/avif");
        }
        if (start.startsWith("BM")) {
            return Optional.of("image/bmp");
        }
        return Optional.empty();
    }
}
