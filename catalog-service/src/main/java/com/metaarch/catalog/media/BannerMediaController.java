package com.metaarch.catalog.media;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/banners/images")
public class BannerMediaController {
  private final BannerImageStorageService storage;
  public BannerMediaController(BannerImageStorageService storage) { this.storage = storage; }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  BannerImageStorageService.StoredImage upload(@RequestParam("file") MultipartFile file,
      @RequestParam(defaultValue = "desktop") String variant) {
    return storage.store(file, variant);
  }
}
