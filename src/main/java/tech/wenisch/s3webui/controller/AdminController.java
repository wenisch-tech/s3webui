// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import tech.wenisch.s3webui.entity.GrantType;
import tech.wenisch.s3webui.entity.UserRole;

@Controller
@RequiredArgsConstructor
public class AdminController {

    @GetMapping("/admin/settings")
    public String settings(Model model) {
        model.addAttribute("grantTypes", GrantType.values());
        model.addAttribute("userRoles", UserRole.values());
        return "admin/settings";
    }
}
