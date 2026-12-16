// SPDX-FileCopyrightText: 2026 Jean-Fabian Wenisch and contributors <https://github.com/wenisch-tech/s3webui>
// SPDX-License-Identifier: AGPL-3.0-only
package tech.wenisch.s3webui;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class FrontendMigrationTest {

  @Test
  void templatesUseTheLocalTailwindAndAlpineFrontend() throws IOException {
    try (var files = Files.walk(Path.of("src/main/resources/templates"))) {
      for (Path file : files.filter(path -> path.toString().endsWith(".html")).toList()) {
        String html = Files.readString(file);
        assertThat(html).as(file.toString())
            .doesNotContain("/webjars/bootstrap", "data-bs-", "class=\"bi");
      }
    }
    assertThat(Files.readString(Path.of("pom.xml")))
        .doesNotContain("bootstrap-icons", "webjars-locator-lite");
    assertThat(Files.readString(Path.of("package.json")))
        .contains("esbuild src/main/frontend/s3webui.js")
        .doesNotContain("node ./node_modules/esbuild/bin/esbuild");
  }

  @Test
  void bucketTemplatesUseNativeDialogsAndPreserveTheInteractiveViews() throws IOException {
    String buckets = Files.readString(Path.of("src/main/resources/templates/buckets.html"));
    String bucket = Files.readString(Path.of("src/main/resources/templates/bucket.html"));
    String frontend = Files.readString(Path.of("src/main/frontend/s3webui.js"));
    String objectSort = Files.readString(Path.of("src/main/frontend/object-sort.mjs"));

    assertThat(buckets).contains("bucketCardsView", "bucketPieView", "bucketTableView",
        "createBucketModal", "fragments/delete-bucket :: deleteBucket", "fragments/bucket-menu :: menu");
    assertThat(Files.readString(Path.of("src/main/resources/templates/fragments/delete-bucket.html")))
        .contains("deleteBucketModal", "deleteBucketTyped", "deleteBucketForce");
    assertThat(bucket).contains("createFolderModal", "uploadModal", "renameModal",
        "deleteObjectModal", "folderNameError",
        "bucketPolicyModal", "bucketPolicyVisual", "createPolicyView", "bucketCorsModal", "bucketVersioningModal", "bucketLifecycleModal", "versionsModal",
        "json-editor",
        "data-object-sort-header=\"name\"", "data-object-sort-header=\"size\"",
        "data-object-sort-header=\"lastModified\"", "aria-sort=\"none\"",
        "id=\"objectTableBody\"", "data-object-name", "data-object-size",
        "data-object-modified", "data-object-directory", "id=\"objectSearch\"",
        "filterObjectTable(this.value)", "id=\"objectSearchStatus\"",
        "id=\"searchSubfolders\"", "Search subfolders", "id=\"objectSubfolderSearchStatus\"",
        "id=\"objectSearchEmpty\"", "syncObjectSelectAll()",
        "id=\"objectPagination\"", "id=\"objectPageSize\"", "value=\"all\"",
        "setObjectPageSize(this.value)", "id=\"objectPagePrevious\"",
        "id=\"objectPageNumbers\"", "id=\"objectPageNext\"",
        "id=\"objectPageRange\"", "id=\"objectPageSummary\"").doesNotContain("prompt(");
    assertThat(frontend).contains("data-theme", "openDialog", "closeDialog", "showToast",
        "createJsonEditor", "createPolicyView", "createObjectTableController", "setObjectPageSize", "goToObjectPage",
        "hidePageLoading", "initBucketSubfolderSearch", "bucketSearchApiPath",
        "data-subfolder-search-result");
    assertThat(objectSort).contains("nextSortDirection", "compareObjectItems",
        "sortObjectItems", "filterObjectItems", "matchesObjectSearch", "lastModified",
        "paginateObjectItems", "objectPaginationEntries", "DEFAULT_OBJECT_PAGE_SIZE",
        "directory", "aria-sort", "tr:not([hidden])", "syncRows");
    assertThat(Files.readString(Path.of("package.json")))
        .contains("@codemirror/lang-json", "node --test src/test/frontend/*.test.mjs");
  }

  @Test
  void theIamSectionLivesInItsOwnFragmentAndIsWiredIntoSettings() throws IOException {
    String settings = Files.readString(Path.of("src/main/resources/templates/admin/settings.html"));
    String iam = Files.readString(Path.of("src/main/resources/templates/admin/fragments/iam.html"));

    assertThat(settings).contains("tab-iam", "adminTabBtn-iam", "admin/fragments/iam :: panel",
        "admin/fragments/iam :: script");
    // The tab is rendered unconditionally; the panel disables itself when the backend cannot
    // do IAM. Gating it server-side is what made the feature look absent entirely.
    assertThat(settings).doesNotContain("${iamEnabled}");
    assertThat(iam)
        .contains("iamUserModal", "iamGroupModal", "iamPolicyModal", "iamAttachModal",
            "iamMembersModal", "iamKeysModal", "iamInlinePolicyModal", "is-disabled",
            "createPolicyView", "iamBucketAccess", "saveIamBucketAccess", "iamAdvancedSection",
            "refreshIcons();", "key.primary", "key.deletable === false",
            "protected", "Delete the IAM user to remove its primary key")
        .doesNotContain("prompt(", "confirm(");
  }

  @Test
  void administrationUsesTheRealSettingsRouteAndRefreshesDynamicIcons() throws IOException {
    String shell = Files.readString(Path.of("src/main/resources/templates/fragments/shell.html"));
    String settings = Files.readString(Path.of("src/main/resources/templates/admin/settings.html"));

    assertThat(shell)
        .contains("@{/admin/settings}")
        .doesNotContain("@{/admin}");
    assertThat(settings).contains("renderCredentials", "renderUsers", "refreshIcons();",
        "id=\"hideUnbrowsableBuckets\"", "hideUnbrowsableBuckets,");
  }

  @Test
  void frontendRequestsUseTheRuntimeContextPath() throws IOException {
    String shell = Files.readString(Path.of("src/main/resources/templates/fragments/shell.html"));
    String frontend = Files.readString(Path.of("src/main/frontend/s3webui.js"));
    String uploads = Files.readString(Path.of("src/main/frontend/upload.js"));
    String history = Files.readString(Path.of("src/main/resources/templates/history.html"));
    String bucket = Files.readString(Path.of("src/main/resources/templates/bucket.html"));
    String buckets = Files.readString(Path.of("src/main/resources/templates/buckets.html"));

    assertThat(shell)
        .contains("s3webui-base-path", "@{/img/logo.png}")
        .doesNotContain("href=\"/img/logo.png\"");
    assertThat(frontend)
        .contains("window.appUrl = appUrl", "fetch(appUrl(url),", "appUrl('/api/')");
    assertThat(uploads)
        .contains("import { appUrl } from './url.js'")
        .doesNotContain("xhr.open('POST', `/api/", "xhr.open('PUT', `/api/");
    assertThat(history)
        .contains("apiFetch('/api/history')")
        .doesNotContain("fetch('/api/history')");
    assertThat(bucket).containsIgnoringWhitespaces("location.href=appUrl('/')");
    assertThat(buckets).containsIgnoringWhitespaces("appUrl('/buckets/'+encodeURIComponent(i.name))");
  }

  @Test
  void globalSearchIsWiredToTheLandingBucketAndResultsViews() throws IOException {
    String buckets = Files.readString(Path.of("src/main/resources/templates/buckets.html"));
    String bucket = Files.readString(Path.of("src/main/resources/templates/bucket.html"));
    String search = Files.readString(Path.of("src/main/resources/templates/search.html"));
    String frontend = Files.readString(Path.of("src/main/frontend/s3webui.js"));

    assertThat(buckets).contains("data-global-search", "globalSearchInput", "globalSearchSuggestions");
    assertThat(bucket).contains("data-object-key", "object-search-highlight", "HIGHLIGHT_OBJECT_KEY");
    assertThat(search).contains("Refresh index", "searchResults.results", "pageCount",
        "highlight=${result.key}");
    assertThat(frontend).contains("initGlobalSearch", "globalSearchResultPath", "data-search-selectable",
        "setTimeout(() => search(query), 300)", "globalSearchPagePath(query)");
  }

  @Test
  void migrationIsReachableFromTheBucketMenuAndTheSelectionAndShowsItsProgressEverywhere() throws IOException {
    String buckets = Files.readString(Path.of("src/main/resources/templates/buckets.html"));
    String bucket = Files.readString(Path.of("src/main/resources/templates/bucket.html"));
    String shell = Files.readString(Path.of("src/main/resources/templates/fragments/shell.html"));
    String migration = Files.readString(Path.of("src/main/resources/templates/fragments/migration.html"));
    String frontend = Files.readString(Path.of("src/main/frontend/s3webui.js"));

    assertThat(buckets).contains("fragments/bucket-menu :: menu");
    assertThat(Files.readString(Path.of("src/main/resources/templates/fragments/bucket-menu.html")))
        .contains("openMigration(this.dataset.bucket)");
    assertThat(bucket).contains("id=\"migrateSelectedBtn\"", "openMigrationFromSelection()",
        "migrateSelectedBtn.classList.toggle");
    assertThat(shell).contains("fragments/migration :: migration");
    assertThat(migration).contains("id=\"migrationModal\"", "id=\"migrationSourceList\"",
        "id=\"migrationTargetKey\"", "id=\"migrationTargetBucket\"", "id=\"migrationConflict\"",
        "id=\"migrationDeleteSource\"", "id=\"migrationStart\"", "id=\"migrationWidget\"",
        "id=\"migrationWidgetToggle\"", "id=\"migrationWidgetList\"");
    assertThat(frontend).contains("./migration.js");
    assertThat(Files.readString(Path.of("src/main/frontend/migration.js")))
        .contains("window.openMigration", "/api/migrations", "data-migration-action");
  }
}
