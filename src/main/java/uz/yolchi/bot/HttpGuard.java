package uz.yolchi.bot;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

@Component
@Order(1)
public class HttpGuard implements Filter {
  private final org.springframework.data.redis.core.StringRedisTemplate redis;

  public HttpGuard(org.springframework.data.redis.core.StringRedisTemplate redis) {
    this.redis = redis;
  }

  private final ConcurrentHashMap<String, long[]> attempts = new ConcurrentHashMap<>();

  public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
      throws IOException, ServletException {
    var r = (HttpServletRequest) req;
    var s = (HttpServletResponse) res;
    s.setHeader("X-Content-Type-Options", "nosniff");
    s.setHeader("Referrer-Policy", "no-referrer");
    s.setHeader("Cache-Control", "no-store");
    if (r.getContentLengthLong() > 65536) {
      s.sendError(413);
      return;
    }
    if (r.getRequestURI().equals("/api/auth")) {
      long minute = System.currentTimeMillis() / 60000;
      if (attempts.size() > 10000) attempts.entrySet().removeIf(e -> e.getValue()[0] < minute);
      long[] a =
          attempts.compute(
              r.getRemoteAddr(),
              (k, v) ->
                  v == null || v[0] != minute
                      ? new long[] {minute, 1}
                      : new long[] {minute, v[1] + 1});
      if (a[1] > 15) {
        s.sendError(429);
        return;
      }
      try {
        var script =
            new org.springframework.data.redis.core.script.DefaultRedisScript<Long>(
                "local n=redis.call('INCR',KEYS[1]); if n==1 then redis.call('EXPIRE',KEYS[1],70)"
                    + " end; return n",
                Long.class);
        Long shared =
            redis.execute(
                script,
                java.util.List.of("yolchi:auth:" + Auth.hash(r.getRemoteAddr()) + ":" + minute));
        if (shared != null && shared > 15) {
          s.sendError(429);
          return;
        }
      } catch (org.springframework.data.redis.RedisConnectionFailureException ignored) {
        /* Local bound still enforced; no session data or message text is cached. */
      }
    }
    chain.doFilter(req, res);
  }
}
