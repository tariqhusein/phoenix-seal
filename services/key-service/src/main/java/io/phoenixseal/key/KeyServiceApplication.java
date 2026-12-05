package io.phoenixseal.key;

import jakarta.servlet.Filter;
import java.util.Map;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

/** Key-service entry point: public key material storage and retrieval. */
@SpringBootApplication
@ComponentScan(basePackages = {"io.phoenixseal.common", "io.phoenixseal.key"})
public class KeyServiceApplication {
  /** Starts the key service. */
  public static void main(String[] args) {
    SpringApplication.run(KeyServiceApplication.class, args);
  }

  @Bean
  CommandLineRunner filterDiagnostics(ApplicationContext context) {
    return args -> {
      Map<String, Filter> filters = context.getBeansOfType(Filter.class);
      System.out.println("REGISTERED FILTER BEANS: " + filters.keySet());
      String[] names = context.getBeanDefinitionNames();
      java.util.Arrays.sort(names);
      System.out.println("ALL BEAN DEFS (" + names.length + "): " + String.join(", ", names));
    };
  }
}
