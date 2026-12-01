package uz.yolchi.bot;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(1)
public class HttpGuard implements Filter {
  static final int MAX_BODY_BYTES = 65536;
  private final org.springframework.data.redis.core.StringRedisTemplate redis;
  private final Set<String> trustedProxies;
  private final String clientHeader;
  private final ConcurrentHashMap<String, long[]> attempts = new ConcurrentHashMap<>();

  public HttpGuard(org.springframework.data.redis.core.StringRedisTemplate redis,
      @Value("${YOLCHI_TRUSTED_PROXY_IPS:}") String proxies,
      @Value("${YOLCHI_PROXY_CLIENT_IP_HEADER:X-Yolchi-Client-IP}") String header) {
    this.redis = redis;
    if (!Set.of("X-Yolchi-Client-IP", "CF-Connecting-IP").contains(header))
      throw new IllegalArgumentException("Unsupported proxy client IP header");
    clientHeader = header;
    var trusted = new HashSet<String>();
    for (String address : proxies.split(",")) if (!address.isBlank()) {
      String parsed = literalIp(address.strip());
      if (parsed == null) throw new IllegalArgumentException("Trusted proxy must be a literal IP");
      trusted.add(parsed);
    }
    trustedProxies = Set.copyOf(trusted);
  }

  // Reject names, ports, lists and zone IDs; this method must never perform a DNS lookup.
  static String literalIp(String value) {
    if (value == null || value.length() > 45) return null;
    try {
      if (value.contains(":")) {
        if (!value.matches("[0-9a-fA-F:.]+")) return null;
      } else {
        if (!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return null;
        for (String octet : value.split("\\.")) if (Integer.parseInt(octet) > 255) return null;
      }
      return InetAddress.getByName(value).getHostAddress();
    } catch (Exception invalid) { return null; }
  }

  String clientIp(HttpServletRequest request) {
    String peer = literalIp(request.getRemoteAddr());
    if (peer == null || !trustedProxies.contains(peer)) return request.getRemoteAddr();
    var headers = Collections.list(request.getHeaders(clientHeader));
    if (headers.size() != 1) return null;
    return literalIp(headers.getFirst().strip());
  }

  public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
      throws IOException, ServletException {
    var r = (HttpServletRequest) req;
    var s = (HttpServletResponse) res;
    s.setHeader("X-Content-Type-Options", "nosniff");
    s.setHeader("Referrer-Policy", "no-referrer");
    s.setHeader("Cache-Control", "no-store");
    // API routes use plain ASCII segments. Reject aliases before Spring decodes path segments
    // or strips matrix parameters, so alternate spellings cannot bypass the auth limiter.
    String uri=r.getRequestURI();
    if (uri.indexOf('%')>=0 || uri.indexOf(';')>=0 || uri.indexOf('\\')>=0 || uri.contains("//")
        || Arrays.stream(uri.split("/")).anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
      s.sendError(400); return;
    }
    if (r.getContentLengthLong() > MAX_BODY_BYTES) { s.sendError(413); return; }
    // Content-Length is absent for chunked HTTP/1 and streamed HTTP/2 requests.
    // Consume at most limit+1 bytes BEFORE any JSON/form parser or controller runs.
    byte[] body = r.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
    if (body.length > MAX_BODY_BYTES) { s.sendError(413); return; }
    if (r.getRequestURI().equals("/api/auth")) {
      String client = clientIp(r);
      if (client == null) { s.sendError(400); return; }
      long minute = System.currentTimeMillis() / 60000;
      if (attempts.size() >= 10000) {
        attempts.entrySet().removeIf(e -> e.getValue()[0] < minute);
        if (attempts.size() >= 10000 && !attempts.containsKey(client)) { s.sendError(429); return; }
      }
      long[] a = attempts.compute(client, (k,v) -> v == null || v[0] != minute
          ? new long[] {minute,1} : new long[] {minute,v[1]+1});
      if (a[1] > 15) { s.sendError(429); return; }
      try {
        var script = new org.springframework.data.redis.core.script.DefaultRedisScript<Long>(
            "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],70) end; return n", Long.class);
        Long shared = redis.execute(script, List.of("yolchi:auth:" + Auth.hash(client) + ":" + minute));
        if (shared != null && shared > 15) { s.sendError(429); return; }
      } catch (org.springframework.data.redis.RedisConnectionFailureException ignored) {
        /* The per-client local bound remains enforced. */
      }
    }
    chain.doFilter(new BufferedRequest(r,body),s);
  }

  private static final class BufferedRequest extends HttpServletRequestWrapper {
    private final byte[] body;
    BufferedRequest(HttpServletRequest request, byte[] body) { super(request); this.body=body; }
    @Override public int getContentLength() { return body.length; }
    @Override public long getContentLengthLong() { return body.length; }
    @Override public ServletInputStream getInputStream() {
      return new ServletInputStream() {
        private final ByteArrayInputStream input = new ByteArrayInputStream(body);
        public int read() { return input.read(); }
        public int read(byte[] bytes,int offset,int length) { return input.read(bytes,offset,length); }
        public boolean isFinished() { return input.available()==0; }
        public boolean isReady() { return true; }
        public void setReadListener(ReadListener listener) {
          try { if (!isFinished()) listener.onDataAvailable(); if (isFinished()) listener.onAllDataRead(); }
          catch (IOException error) { listener.onError(error); }
        }
      };
    }
    @Override public BufferedReader getReader() {
      return new BufferedReader(new InputStreamReader(getInputStream(),
          getCharacterEncoding()==null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(getCharacterEncoding())));
    }
  }
}
