// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tech.wenisch.s3webui.entity.AppSetting;
import tech.wenisch.s3webui.repository.AppSettingRepository;

/**
 * Runtime settings an administrator can change from the settings panel.
 */
@Service
@RequiredArgsConstructor
public class AppSettingsService {

    private final AppSettingRepository settingRepository;

    @Transactional(readOnly = true)
    public boolean isUserSuppliedCredentialsAllowed() {
        return getBoolean(AppSetting.ALLOW_USER_SUPPLIED_CREDENTIALS, true);
    }

    @Transactional
    public void setUserSuppliedCredentialsAllowed(boolean allowed) {
        setValue(AppSetting.ALLOW_USER_SUPPLIED_CREDENTIALS, Boolean.toString(allowed));
    }

    @Transactional(readOnly = true)
    public boolean areUsersAllowedToRevealKeys() {
        return getBoolean(AppSetting.ALLOW_USERS_TO_REVEAL_KEYS, false);
    }

    @Transactional
    public void setUsersAllowedToRevealKeys(boolean allowed) {
        setValue(AppSetting.ALLOW_USERS_TO_REVEAL_KEYS, Boolean.toString(allowed));
    }

    @Transactional(readOnly = true)
    public boolean areUnbrowsableBucketsHidden() {
        return getBoolean(AppSetting.HIDE_UNBROWSABLE_BUCKETS, false);
    }

    @Transactional
    public void setUnbrowsableBucketsHidden(boolean hidden) {
        setValue(AppSetting.HIDE_UNBROWSABLE_BUCKETS, Boolean.toString(hidden));
    }

    @Transactional(readOnly = true)
    public boolean areImageThumbnailsShown() {
        return getBoolean(AppSetting.SHOW_IMAGE_THUMBNAILS, true);
    }

    @Transactional
    public void setImageThumbnailsShown(boolean shown) {
        setValue(AppSetting.SHOW_IMAGE_THUMBNAILS, Boolean.toString(shown));
    }

    @Transactional(readOnly = true)
    public boolean areSitesShownToUsersWithAccess() {
        return getBoolean(AppSetting.SHOW_SITES_TO_USERS_WITH_ACCESS, false);
    }

    @Transactional
    public void setSitesShownToUsersWithAccess(boolean shown) {
        setValue(AppSetting.SHOW_SITES_TO_USERS_WITH_ACCESS, Boolean.toString(shown));
    }

    @Transactional(readOnly = true)
    public boolean areAllSitesShownToAllUsers() {
        return getBoolean(AppSetting.SHOW_ALL_SITES_TO_ALL_USERS, false);
    }

    @Transactional
    public void setAllSitesShownToAllUsers(boolean shown) {
        setValue(AppSetting.SHOW_ALL_SITES_TO_ALL_USERS, Boolean.toString(shown));
    }

    @Transactional(readOnly = true)
    public boolean getBoolean(String key, boolean defaultValue) {
        return settingRepository.findById(key)
                .map(AppSetting::getSettingValue)
                .map(Boolean::parseBoolean)
                .orElse(defaultValue);
    }

    @Transactional
    public void setValue(String key, String value) {
        settingRepository.save(AppSetting.builder().settingKey(key).settingValue(value).build());
    }

    /** Writes a value only when the key is absent, so restarts do not clobber admin changes. */
    @Transactional
    public void seedDefault(String key, String value) {
        if (!settingRepository.existsById(key)) {
            setValue(key, value);
        }
    }
}
