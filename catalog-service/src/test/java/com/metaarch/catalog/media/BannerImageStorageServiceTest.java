package com.metaarch.catalog.media;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class BannerImageStorageServiceTest {
  @TempDir java.nio.file.Path storage;

  @Test
  void storesBoundedVersionedWebpImageWithPublicRelativePath() throws Exception {
    BufferedImage source = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_RGB);
    var graphics = source.createGraphics();
    graphics.setColor(Color.ORANGE);
    graphics.fillRect(0, 0, 1200, 800);
    graphics.dispose();
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    assertTrue(ImageIO.write(source, "png", bytes));

    BannerImageStorageService service = new BannerImageStorageService(storage.toString());
    var stored = service.store(new MockMultipartFile("file", "banner.png", "image/png", bytes.toByteArray()), "desktop");

    assertEquals("/uploads/banners/" + stored.path().substring("/uploads/banners/".length()), stored.imageUrl());
    assertTrue(stored.path().matches("/uploads/banners/[a-f0-9]{24}-desktop\\.webp"));
    assertEquals(1200, stored.width());
    assertEquals(800, stored.height());
    byte[] encoded = Files.readAllBytes(storage.resolve(stored.path().substring("/uploads/banners/".length())));
    assertEquals("RIFF", new String(encoded, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
    assertEquals("WEBP", new String(encoded, 8, 4, java.nio.charset.StandardCharsets.US_ASCII));
    var controller = new BannerImageController(service);
    var request = new org.springframework.mock.web.MockHttpServletRequest();
    var imageResponse = controller.get(stored.path().substring("/uploads/banners/".length()), request);
    assertEquals("image/webp", imageResponse.getHeaders().getContentType().toString());
    assertTrue(imageResponse.getHeaders().getCacheControl().contains("immutable"));
    try (var responseBody = imageResponse.getBody().getInputStream()) {
      assertArrayEquals(encoded, responseBody.readAllBytes());
    }
    request.addHeader(org.springframework.http.HttpHeaders.IF_NONE_MATCH, imageResponse.getHeaders().getETag());
    assertEquals(304, controller.get(stored.path().substring("/uploads/banners/".length()), request).getStatusCode().value());
    var second = service.store(new MockMultipartFile("file", "banner.png", "image/png", bytes.toByteArray()), "desktop");
    assertEquals(stored.path(), second.path());
    var mobile = service.store(new MockMultipartFile("file", "banner.png", "image/png", bytes.toByteArray()), "mobile");
    assertTrue(mobile.path().endsWith("-mobile.webp"));
    assertEquals(960, mobile.width());
    assertEquals(640, mobile.height());
    var webpSource = service.store(new MockMultipartFile("file", "banner.webp", "image/webp", encoded), "mobile");
    assertEquals(960, webpSource.width());
    assertEquals(640, webpSource.height());
  }

  @Test
  void rejectsNonImageAndUnknownVariant() {
    BannerImageStorageService service = new BannerImageStorageService(storage.toString());
    assertThrows(IllegalArgumentException.class, () -> service.store(new MockMultipartFile("file", "bad.png", "image/png", "not an image".getBytes()), "desktop"));
    assertThrows(IllegalArgumentException.class, () -> service.store(new MockMultipartFile("file", "ok.png", "image/png", new byte[]{1}), "tablet"));
  }
}
