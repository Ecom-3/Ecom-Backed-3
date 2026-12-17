package com.metaarch.catalog.banner;

import java.time.LocalDate;
import jakarta.validation.constraints.*;

public record BannerRequest(
    @NotBlank @Size(max = 180) String title,
    @Size(max = 1000) String description,
    @NotBlank @Size(max = 2048) @Pattern(regexp = "^(https?://.+|/uploads/banners/[a-f0-9]{24}-(desktop|mobile)\\.webp)$", message = "must be an HTTP(S) or uploaded banner image URL") String imageUrl,
    @Size(max = 2048) @Pattern(regexp = "^$|^(https?://.+|/uploads/banners/[a-f0-9]{24}-(desktop|mobile)\\.webp)$", message = "must be an HTTP(S) or uploaded banner image URL") String mobileImageUrl,
    @Size(max = 2048) @Pattern(regexp = "^$|^https?://.+", message = "must be an HTTP or HTTPS URL") String targetUrl,
    BannerScope scope,
    @Size(max = 100) String locationId,
    @Size(max = 100) String storeId,
    @PositiveOrZero Integer sortOrder,
    BannerStatus status,
    LocalDate startsOn,
    LocalDate endsOn) {

  public BannerScope scopeOrDefault() { return scope == null ? BannerScope.GLOBAL : scope; }
  public BannerStatus statusOrDefault() { return status == null ? BannerStatus.ACTIVE : status; }
  public int sortOrderOrZero() { return sortOrder == null ? 0 : sortOrder; }
}
