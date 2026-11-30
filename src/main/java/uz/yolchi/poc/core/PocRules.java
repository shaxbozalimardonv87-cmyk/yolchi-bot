package uz.yolchi.poc.core;

import java.text.Normalizer;
import java.util.Locale;

/** Deliberately small deterministic fixture classifier, NOT the Phase 4 production NLP engine. */
public final class PocRules {
    public enum Category { CUSTOMER_REQUEST, DRIVER_OFFER, ADVERTISEMENT, SPAM, OTHER, UNCERTAIN }
    public record Result(Category category, String fingerprint, String route, long destination) {}

    public Result classify(String text, String sourceRoute) {
        String n = normalize(text);
        Category category;
        if (n.contains("kerak emas") || n.contains("mashina topdim")) category = Category.OTHER;
        else if (n.contains("odam olaman") || n.contains("joy bor") || n.contains("odam kerak")) category = Category.DRIVER_OFFER;
        else if (n.contains("reklama")) category = Category.ADVERTISEMENT;
        else if (n.contains("spam")) category = Category.SPAM;
        else if (n.contains("mashina kerak") || n.contains("taksi kerak")) category = Category.CUSTOMER_REQUEST;
        else if (n.equals("salom")) category = Category.OTHER;
        else category = Category.UNCERTAIN;
        // Only the explicit fixture city pair is recognized in this PoC.
        String route = n.contains("toshkent") && n.contains("samarqand") ? "samarqand|toshkent" : sourceRoute;
        return new Result(category, n, route == null ? "unknown" : route, route == null ? -9002 : -9001);
    }
    public static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
            .replace('’', '\'').replace('‘', '\'').replaceAll("\\s+", " ").trim();
    }
}
