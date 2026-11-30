package uz.yolchi.bot;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class Db {
  final JdbcTemplate jdbc;

  public Db(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> rows(String sql, Object... args) {
    return jdbc.queryForList(sql, args);
  }

  public Map<String, Object> one(String sql, Object... args) {
    var rows = rows(sql, args);
    if (rows.isEmpty()) throw new ApiError(404, "Topilmadi");
    return rows.getFirst();
  }

  public int update(String sql, Object... args) {
    return jdbc.update(sql, args);
  }

  public long count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Long.class, args);
  }

  public String setting(String key) {
    return jdbc.queryForObject("select value from settings where key=?", String.class, key);
  }

  public void audit(long actor, String action, Object target) {
    update(
        "insert into audit(actor,action,target) values (?,?,?)",
        actor,
        action,
        String.valueOf(target));
  }

  public static long num(Object value) {
    return ((Number) value).longValue();
  }
}
