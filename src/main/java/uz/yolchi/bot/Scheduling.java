package uz.yolchi.bot;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@Configuration
@EnableScheduling
@ConditionalOnProperty(name="yolchi.scheduling.enabled",havingValue="true",matchIfMissing=true)
public class Scheduling {}
