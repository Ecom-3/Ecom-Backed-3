package com.metaarch.catalog.media;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class BannerImageStorageService {
  public static final int MAX_UPLOAD_BYTES = 8 * 1024 * 1024;
  private static final long MAX_PIXELS = 20_000_000L;
  private static final Variant DESKTOP = new Variant("desktop", 1920, 800);
  private static final Variant MOBILE = new Variant("mobile", 960, 1200);

  private final Path storageDirectory;

  public BannerImageStorageService(@Value("${app.banners.storage-dir:.local/banner-uploads}") String storageDirectory) {
    this.storageDirectory = Path.of(storageDirectory).toAbsolutePath().normalize();
  }

  public StoredImage store(MultipartFile file, String variantName) {
    Variant variant = switch (variantName == null ? "desktop" : variantName.trim().toLowerCase()) {
      case "desktop" -> DESKTOP;
      case "mobile" -> MOBILE;
      default -> throw new IllegalArgumentException("Image variant must be desktop or mobile.");
    };
    if (file == null || file.isEmpty()) throw new IllegalArgumentException("Choose an image to upload.");
    if (file.getSize() > MAX_UPLOAD_BYTES) throw new IllegalArgumentException("Banner image must be 8 MB or smaller.");

    try {
      byte[] bytes = file.getBytes();
      String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 24);
      String filename = digest + "-" + variant.name + ".webp";
      Files.createDirectories(storageDirectory);
      Path target = storageDirectory.resolve(filename).normalize();
      if (!target.getParent().equals(storageDirectory)) throw new IllegalArgumentException("Invalid image path.");
      if (Files.exists(target)) {
        int[] dimensions = readDimensions(target);
        String path = "/uploads/banners/" + filename;
        return new StoredImage(path, path, dimensions[0], dimensions[1], Files.size(target));
      }
      ImageReader reader = findReader(bytes);
      BufferedImage source;
      int width;
      int height;
      try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
        reader.setInput(input, false, true);
        width = reader.getWidth(0);
        height = reader.getHeight(0);
        if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) throw new IllegalArgumentException("Image dimensions exceed the 20 megapixel limit.");
        if (reader.getNumImages(true) > 1) throw new IllegalArgumentException("Animated images are not supported for banners.");
        source = reader.read(0);
      } finally {
        reader.dispose();
      }

      double scale = Math.min(1d, Math.min((double) variant.maxWidth / width, (double) variant.maxHeight / height));
      int outputWidth = Math.max(1, (int) Math.round(width * scale));
      int outputHeight = Math.max(1, (int) Math.round(height * scale));
      BufferedImage resized = new BufferedImage(outputWidth, outputHeight, BufferedImage.TYPE_INT_ARGB);
      Graphics2D graphics = resized.createGraphics();
      try {
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        graphics.drawImage(source, 0, 0, outputWidth, outputHeight, null);
      } finally { graphics.dispose(); source.flush(); }

      if (!Files.exists(target)) writeWebp(resized, target);
      resized.flush();
      String relativeUrl = "/uploads/banners/" + filename;
      return new StoredImage(relativeUrl, relativeUrl, outputWidth, outputHeight, Files.size(target));
    } catch (IllegalArgumentException error) {
      throw error;
    } catch (Exception error) {
      throw new IllegalStateException("Unable to process banner image.", error);
    }
  }

  private static ImageReader findReader(byte[] bytes) throws IOException {
    try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
      if (input == null) throw new IllegalArgumentException("The uploaded file is not a supported image.");
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) throw new IllegalArgumentException("Only JPEG, PNG, and WebP banner images are supported.");
      ImageReader reader = readers.next();
      String format = reader.getFormatName().toLowerCase();
      if (!format.equals("jpeg") && !format.equals("jpg") && !format.equals("png") && !format.equals("webp")) {
        reader.dispose();
        throw new IllegalArgumentException("Only JPEG, PNG, and WebP banner images are supported.");
      }
      return reader;
    }
  }

  private static int[] readDimensions(Path image) throws IOException {
    try (ImageInputStream input = ImageIO.createImageInputStream(image.toFile())) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) throw new IOException("Stored WebP is unreadable.");
      ImageReader reader = readers.next();
      try {
        reader.setInput(input, true, true);
        return new int[]{reader.getWidth(0), reader.getHeight(0)};
      } finally { reader.dispose(); }
    }
  }

  private static void writeWebp(BufferedImage image, Path target) throws IOException {
    var writers = ImageIO.getImageWritersByMIMEType("image/webp");
    if (!writers.hasNext()) throw new IllegalStateException("WebP image encoder is unavailable.");
    ImageWriter writer = writers.next();
    Path temporary = Files.createTempFile(target.getParent(), "banner-", ".tmp");
    try {
      try (ImageOutputStream output = ImageIO.createImageOutputStream(temporary.toFile())) {
        writer.setOutput(output);
        ImageWriteParam parameters = writer.getDefaultWriteParam();
        if (!(parameters instanceof com.luciad.imageio.webp.WebPWriteParam webp)) throw new IllegalStateException("WebP encoder returned an unsupported parameter type.");
        webp.setCompressionType(com.luciad.imageio.webp.CompressionType.Lossy);
        webp.setCompressionQuality(0.82f);
        writer.write(null, new IIOImage(image, null, null), parameters);
      }
      try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE); }
      catch (java.nio.file.FileAlreadyExistsException ignored) { Files.deleteIfExists(temporary); }
      catch (java.nio.file.AtomicMoveNotSupportedException ignored) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
    } finally {
      writer.dispose();
      Files.deleteIfExists(temporary);
    }
  }

  public Path storageDirectory() { return storageDirectory; }
  public record StoredImage(String imageUrl, String path, int width, int height, long sizeBytes) {}
  private record Variant(String name, int maxWidth, int maxHeight) {}
}
