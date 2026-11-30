package uz.yolchi.bot;

import java.util.regex.Pattern;

/** Contact redaction before any message can be sent to a classification service. */
final class AiMessagePrivacy {
  private AiMessagePrivacy() {}
  private static final Pattern PHONE = Pattern.compile("(?<![\\p{L}\\d])(?:\\+?998[ .()\\-]*)?(?:\\(\\d{2}\\)|\\d{2})[ .()\\-]*\\d{3}[ .()\\-]*\\d{2}[ .()\\-]*\\d{2}(?![\\p{L}\\d])");
  private static final Pattern USERNAME = Pattern.compile("(?<![\\p{L}\\d_])@[A-Za-z0-9_]{1,32}");
  private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|t\\.me/|www\\.)[^\\s<>]+ ".strip());
  private static final Pattern TELEGRAM_ID = Pattern.compile("(?i)\\b(?:telegram\\s*)?id\\s*[:=]\\s*[0-9]{5,20}\\b");
  private static final Pattern EMAIL = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
  static String redact(String text) {
    if(text==null) return "";
    String withoutId=TELEGRAM_ID.matcher(text).replaceAll("[id]");
    return URL.matcher(USERNAME.matcher(EMAIL.matcher(PHONE.matcher(withoutId).replaceAll("[telefon]")).replaceAll("[email]")).replaceAll("[username]")).replaceAll("[havola]");
  }
}
