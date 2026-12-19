package com.vox.media;

import java.util.Optional;

/** Detects real image types from magic bytes (never trusts filename or Content-Type). */
public enum ImageType {
  JPEG("jpg"),
  PNG("png"),
  GIF("gif"),
  WEBP("webp");

  private final String ext;

  ImageType(String ext) {
    this.ext = ext;
  }

  public String ext() {
    return ext;
  }

  public static Optional<ImageType> detect(byte[] b) {
    if (b == null || b.length < 12) return Optional.empty();
    if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return Optional.of(JPEG);
    if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return Optional.of(PNG);
    if (b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8' && (b[4] == '7' || b[4] == '9') && b[5] == 'a') {
      return Optional.of(GIF);
    }
    if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
        && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
      return Optional.of(WEBP);
    }
    return Optional.empty();
  }
}
