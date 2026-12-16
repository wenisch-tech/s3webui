// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class ImageTypesTest {

    private static String detect(String start) {
        return ImageTypes.detect(start.getBytes(StandardCharsets.ISO_8859_1)).orElse(null);
    }

    @Test
    void recognisesSupportedFormatsByTheirFirstBytes() {
        assertThat(detect("\u0089PNG\r\n\u001a\n")).isEqualTo("image/png");
        assertThat(detect("\u00ff\u00d8\u00ff\u00e0")).isEqualTo("image/jpeg");
        assertThat(detect("GIF89a")).isEqualTo("image/gif");
        assertThat(detect("RIFF0000WEBP")).isEqualTo("image/webp");
        assertThat(detect("0000ftypavif")).isEqualTo("image/avif");
        assertThat(detect("BM0000")).isEqualTo("image/bmp");
    }

    @Test
    void rejectsEverythingElse() {
        assertThat(detect("<svg></svg>")).isNull();
        assertThat(detect("RIFF0000WAVE")).isNull();
        assertThat(detect("0000ftypmp42")).isNull();
        assertThat(detect("")).isNull();
    }
}
