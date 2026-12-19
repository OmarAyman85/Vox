package com.vox.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LocalStorageService {

  @Value("${app.storage.local-path}")
  private String localPath;

  public String save(byte[] bytes, String folder, String ext) throws IOException {
    String filename = UUID.randomUUID() + "." + ext;
    Path root = Path.of(localPath).toAbsolutePath().normalize();
    Path dir = root.resolve(folder).normalize();
    if (!dir.startsWith(root)) throw new IllegalArgumentException("Invalid folder");
    Files.createDirectories(dir);
    Files.write(dir.resolve(filename), bytes);
    return "/storage/" + folder + "/" + filename;
  }
}
