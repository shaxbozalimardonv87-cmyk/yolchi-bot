package uz.yolchi.bot;

import java.util.*;

/** Structured header links only. Customer originals stay verbatim; no HTML/Markdown parsing. */
final class CustomerContact {
  private CustomerContact() {}
  static final String PROFILE_LABEL="Mijoz profilini ochish";
  static final String SOURCE_LABEL="Manba xabarini ochish";
  record Target(String url,String fallback) {}
  record Rendered(String text,List<Map<String,Object>> entities) {}

  static String source(Object value) {
    return value instanceof String text && text.matches("https://t\\.me/[A-Za-z0-9_/?=&.\\-]+") ? text : null;
  }

  static Target target(Map<String,Object> message) {
    String fallback=source(message.get("source_link"));
    String username=message.get("username") instanceof String text ? text.strip().replaceFirst("^@","") : "";
    if(username.matches("[A-Za-z0-9_]{1,32}")) return new Target("https://t.me/"+username,fallback);
    if(message.get("sender_id") instanceof Number id && id.longValue()>0)
      return new Target("tg://user?id="+id.longValue(),fallback);
    return new Target(fallback,fallback);
  }

  static String label(String url) {
    if(url!=null && url.matches("https://t\\.me/[A-Za-z0-9_]{1,32}")) return "@"+url.substring("https://t.me/".length());
    if(isProfile(url)) return PROFILE_LABEL;
    if(source(url)!=null) return SOURCE_LABEL;
    return "Profil ko‘rsatilmagan";
  }

  static boolean isProfile(String url) { return url!=null && url.matches("tg://user\\?id=[1-9][0-9]*"); }

  static boolean profileRejected(BotApi.Response response) {
    if(response.code()!=400 || response.description()==null) return false;
    String reason=response.description().toLowerCase(Locale.ROOT);
    return reason.contains("user_id_invalid") || reason.contains("user not found")
        || reason.contains("mention_user_invalid") || reason.contains("button_user_invalid") || reason.contains("can't parse entities");
  }

  static boolean linkPreserved(com.fasterxml.jackson.databind.JsonNode message,String url) {
    if(message==null) return false;
    for(var entity:message.path("entities")) {
      if(entity.path("type").asText().equals("text_link") && entity.path("url").asText().equals(url)) return true;
      if(isProfile(url) && entity.path("type").asText().equals("text_mention")
          && entity.path("user").path("id").asText().equals(url.substring("tg://user?id=".length()))) return true;
    }
    return false;
  }

  static Map<String,Object> sourceKeyboard(String url) {
    return source(url)==null ? Map.of() : Map.of("inline_keyboard",List.of(List.of(
        Map.of("text","Mijoz yozgan xabarni ochish","url",url))));
  }

  static Rendered render(String body,String url) {
    String prefix="\nMijoz: ";
    int at=body.indexOf(prefix), original=body.indexOf("\n\nAsl xabar:\n");
    if(at<0 || original<0 || at>=original) return new Rendered(body,List.of());
    int start=at+prefix.length(),end=body.indexOf('\n',start);
    if(end<0) return new Rendered(body,List.of());
    String label=label(url), text=body.substring(0,start)+label+body.substring(end);
    // Java string offsets are UTF-16, as required by Telegram's MessageEntity API.
    if(!isProfile(url) && source(url)==null) return new Rendered(text,List.of());
    return new Rendered(text,List.of(Map.of("type","text_link","offset",start,"length",label.length(),"url",url)));
  }
}
