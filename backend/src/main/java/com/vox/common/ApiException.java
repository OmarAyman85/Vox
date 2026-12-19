package com.vox.common;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
  private final int status;

  public ApiException(int status, String message) {
    super(message);
    this.status = status;
  }

  public ApiException(HttpStatus status, String message) {
    this(status.value(), message);
  }

  public int getStatus() {
    return status;
  }
}
