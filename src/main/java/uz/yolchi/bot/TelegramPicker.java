package uz.yolchi.bot;

import java.util.List;
import java.util.Map;

enum TelegramPicker {
  PERSON("person", "super", 1, "Odamni tanlash"),
  DESTINATION("destination", "destinations", 2, "Guruhni tanlash");

  final String key;
  final String permission;
  final int requestId;
  final String label;

  TelegramPicker(String key, String permission, int requestId, String label) {
    this.key = key;
    this.permission = permission;
    this.requestId = requestId;
    this.label = label;
  }

  String deliveryKind() { return "PICK_" + name(); }

  Map<String, Object> keyboard() {
    var button = this == PERSON
        ? Map.of("text", label, "request_users", Map.of(
            "request_id", requestId, "user_is_bot", false, "max_quantity", 1,
            "request_name", true, "request_username", true))
        : Map.of("text", label, "request_chat", Map.of(
            "request_id", requestId, "chat_is_channel", false, "bot_is_member", true,
            "request_title", true));
    return Map.of("keyboard", List.of(List.of(button)), "resize_keyboard", true, "one_time_keyboard", true);
  }
}
