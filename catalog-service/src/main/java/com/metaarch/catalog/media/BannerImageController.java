package com.metaarch.catalog.media;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BannerImageController {
  private final BannerImageStorageService storage;
  public BannerImageController(BannerImageStorageService storage) { this.storage = storage; }

  @RequestMapping(path = "/uploads/banners/{filename:[a-f0-9]{24}-(desktop|mobile)\\.webp}",
      method = {org.springframework.web.bind.annotation.RequestMethod.GET, org.springframework.web.bind.annotation.RequestMethod.HEAD})
  ResponseEntity<Resource> get(@PathVariable String filename,
      jakarta.servlet.http.HttpServletRequest request) throws java.io.IOException {
    Path image = storage.storageDirectory().resolve(filename).normalize();
    if (!image.getParent().equals(storage.storageDirectory()) || !Files.isRegularFile(image)) return ResponseEntity.notFound().build();
    String etag = "\"" + filename.substring(0, filename.length() - 5) + "\"";
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.valueOf("image/webp"));
    headers.setContentLength(Files.size(image));
    headers.setCacheControl(CacheControl.maxAge(java.time.Duration.ofDays(365)).cachePublic().immutable());
    headers.setETag(etag);
    headers.set("X-Content-Type-Options", "nosniff");
    if (etag.equals(request.getHeader(HttpHeaders.IF_NONE_MATCH))) return new ResponseEntity<>(null, headers, HttpStatus.NOT_MODIFIED);
    return new ResponseEntity<>(new FileSystemResource(image), headers, HttpStatus.OK);
  }
}
