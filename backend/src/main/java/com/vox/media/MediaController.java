package com.vox.media;

import com.vox.common.ApiException;
import com.vox.common.RateLimiter;
import java.io.IOException;
import java.security.Principal;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Uploads chat image attachments (/api/v1/media/upload). Images only, verified by magic bytes. */
@RestController
@RequestMapping("/api/v1/media")
public class MediaController {

  private static final int MAX_UPLOADS = 60;
  private static final Duration WINDOW = Duration.ofMinutes(15);

  private final LocalStorageService storage;
  private final RateLimiter rateLimiter;

  public MediaController(LocalStorageService storage, RateLimiter rateLimiter) {
    this.storage = storage;
    this.rateLimiter = rateLimiter;
  }

  @PostMapping(value = "/upload", consumes = "multipart/form-data")
  public Map<String, String> upload(@RequestParam("file") MultipartFile file, Principal principal) throws IOException {
    if (!rateLimiter.allow("vox-upload:" + principal.getName(), MAX_UPLOADS, WINDOW)) {
      throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many uploads. Please try again later.");
    }
    if (file.isEmpty()) throw new ApiException(422, "File is required");
    byte[] bytes = file.getBytes();
    ImageType type = ImageType.detect(bytes)
        .orElseThrow(() -> new ApiException(422, "Only JPEG, PNG, GIF, or WebP images are allowed"));
    String url = storage.save(bytes, "chat", type.ext());
    return Map.of("url", url);
  }
}
