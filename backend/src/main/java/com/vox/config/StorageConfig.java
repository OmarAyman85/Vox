package com.vox.config;

import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class StorageConfig implements WebMvcConfigurer {

  @Value("${app.storage.local-path}")
  private String localPath;

  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    String location = Path.of(localPath).toAbsolutePath().normalize().toUri().toString();
    registry.addResourceHandler("/storage/**")
        .addResourceLocations(location);
  }
}
