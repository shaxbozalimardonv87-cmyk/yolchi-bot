package uz.yolchi.bot;

import java.util.Map;
import java.util.List;

public interface UserbotGateway {
  Map<String, Object> verify(long chat);

  default List<Map<String, Object>> groups() { return List.of(); }

  List<Map<String, Object>> searchGroups(String query);

  Map<String, Object> status();

  void reconnect();
}
