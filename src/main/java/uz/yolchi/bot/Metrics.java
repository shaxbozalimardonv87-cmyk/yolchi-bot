package uz.yolchi.bot;

import io.micrometer.core.instrument.*;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Metrics {
  private final Db db;
  private final AtomicLong pending = new AtomicLong(),
      reviews = new AtomicLong(),
      sources = new AtomicLong(),
      unknown = new AtomicLong();

  public Metrics(Db db, MeterRegistry registry) {
    this.db = db;
    Gauge.builder("yolchi.queue.pending", pending, AtomicLong::get).register(registry);
    Gauge.builder("yolchi.reviews.pending", reviews, AtomicLong::get).register(registry);
    Gauge.builder("yolchi.sources.active", sources, AtomicLong::get).register(registry);
    Gauge.builder("yolchi.deliveries.unknown", unknown, AtomicLong::get).register(registry);
  }

  @Scheduled(fixedDelay = 15000)
  public void refresh() {
    pending.set(
        db.count(
            "select count(*) from deliveries where state in"
                + " ('PENDING','RETRY_WAIT','BLOCKED_PERMISSION')"));
    reviews.set(db.count("select count(*) from reviews where state='PENDING'"));
    sources.set(db.count("select count(*) from sources where enabled"));
    unknown.set(db.count("select count(*) from deliveries where state='UNKNOWN'"));
  }
}
