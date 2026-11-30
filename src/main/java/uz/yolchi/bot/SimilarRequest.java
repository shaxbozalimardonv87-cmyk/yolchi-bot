package uz.yolchi.bot;

/** Only explicit, meaning-preserving spelling variants are folded together. */
final class SimilarRequest {
  private SimilarRequest() {}

  static boolean matches(String first, String second) {
    String a = canonical(first), b = canonical(second);
    // Short, underspecified requests are never merged merely by similarity.
    return a.length() >= 20 && a.length() <= 1000 && a.equals(b);
  }

  private static String canonical(String value) {
    return Classifier.normalize(value)
        .replaceAll("[^\\p{L}\\p{N}]+", " ")
        .strip().replaceAll(" +", " ")
        .replaceAll("\\bmoshina\\b", "mashina")
        .replaceAll("\\btaxi\\b", "taksi");
  }
}
