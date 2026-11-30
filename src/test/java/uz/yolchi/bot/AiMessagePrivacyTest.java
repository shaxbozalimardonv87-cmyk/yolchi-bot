package uz.yolchi.bot;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class AiMessagePrivacyTest {
  @Test void removesContactsButKeepsRouteAndTime() {
    String result=AiMessagePrivacy.redact("Toshkentdan Urgutga 2 kishi soat 17:00, +998 90 123 45 67 @driver https://t.me/example");
    assertThat(result).contains("Toshkentdan Urgutga 2 kishi soat 17:00", "[telefon]", "[username]", "[havola]")
        .doesNotContain("123 45 67", "@driver", "t.me/example");
  }
  @Test void handlesLocalAndCompactNumbers() {
    assertThat(AiMessagePrivacy.redact("901234567, 998901234567"))
        .doesNotContain("901234567").contains("[telefon]");
  }
}
