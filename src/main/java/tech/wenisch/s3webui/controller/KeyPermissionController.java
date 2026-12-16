// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.wenisch.s3webui.service.KeyPermissionService;

import java.util.Set;

/** What the session's S3 key may not do. */
@RestController
@RequiredArgsConstructor
public class KeyPermissionController {

    private final KeyPermissionService permissions;

    @GetMapping("/api/buckets/{bucket}/permissions")
    public Set<String> bucket(@PathVariable String bucket, @RequestParam(defaultValue = "") String prefix) {
        return permissions.denied(bucket, prefix);
    }

    @GetMapping("/api/permissions")
    public Set<String> account() {
        return permissions.deniedForAccount();
    }
}
