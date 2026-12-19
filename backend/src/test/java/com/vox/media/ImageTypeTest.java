package com.vox.media;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ImageTypeTest {

  @Test
  void detectsPngAndRejectsPlainText() {
    byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
    assertThat(ImageType.detect(png)).contains(ImageType.PNG);
    assertThat(ImageType.detect("<html>not an image</html>".getBytes())).isEmpty();
  }
}
