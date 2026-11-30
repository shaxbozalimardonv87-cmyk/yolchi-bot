package uz.yolchi.bot;

import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootApplication
public class BotApplication {
  public static void main(String[] args) {
    var app = new SpringApplication(BotApplication.class);
    app.setAdditionalProfiles("bot");
    app.run(args);
  }

  @Bean
  TransactionTemplate transactions(PlatformTransactionManager manager) {
    return new TransactionTemplate(manager);
  }
}
