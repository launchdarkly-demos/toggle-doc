package com.toggledoc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ToggleDocApplication {
  public static void main(String[] args) {
    SpringApplication.run(ToggleDocApplication.class, args);
  }
}
