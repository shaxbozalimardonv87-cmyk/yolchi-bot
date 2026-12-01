package uz.yolchi.bot;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class HttpGuardTest {
  HttpGuard guard(String proxies,String header) { return new HttpGuard(mock(StringRedisTemplate.class),proxies,header); }
  MockHttpServletRequest request(String peer,String client) {
    var r=new MockHttpServletRequest("POST","/api/auth");r.setRemoteAddr(peer);
    if(client!=null) r.addHeader("CF-Connecting-IP",client);
    r.setContent("{\"initData\":\"test\"}".getBytes(StandardCharsets.UTF_8));return r;
  }
  @Test void unknownLengthOversizeIsRejectedWithoutReadingUnboundedBody() throws Exception {
    var count=new AtomicInteger();
    var r=new MockHttpServletRequest("POST","/api/auth") {
      @Override public long getContentLengthLong() { return -1; }
      @Override public ServletInputStream getInputStream() {
        return new ServletInputStream() {
          public int read() { count.incrementAndGet(); return 'x'; }
          public boolean isFinished(){return false;} public boolean isReady(){return true;}
          public void setReadListener(ReadListener listener) {throw new UnsupportedOperationException();}
        };
      }
    };
    var response=new MockHttpServletResponse();var called=new AtomicBoolean();
    guard("","CF-Connecting-IP").doFilter(r,response,(a,b)->called.set(true));
    assertThat(response.getStatus()).isEqualTo(413);assertThat(called).isFalse();
    assertThat(count.get()).isEqualTo(HttpGuard.MAX_BODY_BYTES+1);
  }
  @Test void exactLimitUnknownLengthBodyRemainsReadableForParser() throws Exception {
    byte[] body="x".repeat(HttpGuard.MAX_BODY_BYTES).getBytes(StandardCharsets.UTF_8);
    var r=new MockHttpServletRequest("POST","/api/rules") {@Override public long getContentLengthLong(){return -1;}};
    r.setContent(body);var response=new MockHttpServletResponse();var called=new AtomicBoolean();
    guard("","CF-Connecting-IP").doFilter(r,response,(a,b)->{
      called.set(true);assertThat(a.getContentLengthLong()).isEqualTo(body.length);
      assertThat(a.getInputStream().readAllBytes()).isEqualTo(body);
    });
    assertThat(called).isTrue();assertThat(response.getStatus()).isEqualTo(200);
  }
  @Test void knownOversizeIsRejectedAndOrdinaryUtf8JsonIsUnchanged() throws Exception {
    var g=guard("","CF-Connecting-IP");var r=request("192.0.2.5",null);
    r.setContent(new byte[HttpGuard.MAX_BODY_BYTES+1]);var response=new MockHttpServletResponse();
    g.doFilter(r,response,(a,b)->{throw new AssertionError("must reject");});assertThat(response.getStatus()).isEqualTo(413);
    byte[] body="{\"matn\":\"Yo‘lovchi 🚕\"}".getBytes(StandardCharsets.UTF_8);r.setContent(body);
    g.doFilter(r,new MockHttpServletResponse(),(a,b)->assertThat(a.getInputStream().readAllBytes()).isEqualTo(body));
  }
  @Test void trustedProxyClientsHaveSeparateLimits() throws Exception {
    var g=guard("172.22.0.6","CF-Connecting-IP");
    for(int i=0;i<16;i++) {
      var s=new MockHttpServletResponse();g.doFilter(request("172.22.0.6","198.51.100.4"),s,(a,b)->{});
      assertThat(s.getStatus()).isEqualTo(i==15?429:200);
    }
    var other=new MockHttpServletResponse();g.doFilter(request("172.22.0.6","198.51.100.5"),other,(a,b)->{});
    assertThat(other.getStatus()).isEqualTo(200);
  }
  @Test void untrustedCallerCannotResetLimitWithSpoofedProxyHeaders() throws Exception {
    var g=guard("172.22.0.6","CF-Connecting-IP");
    for(int i=0;i<16;i++) {
      var s=new MockHttpServletResponse();g.doFilter(request("192.0.2.7","198.51.100."+i),s,(a,b)->{});
      assertThat(s.getStatus()).isEqualTo(i==15?429:200);
    }
  }
  @Test void trustedProxyRejectsMissingAmbiguousAndNonIpIdentity() throws Exception {
    var g=guard("172.22.0.6","CF-Connecting-IP");
    for(String invalid:new String[]{"", "hostname.example", "1.2.3.4, 5.6.7.8", "999.2.3.4", "1.2.3.4:123", "fe80::1%eth0"}) {
      var s=new MockHttpServletResponse();g.doFilter(request("172.22.0.6",invalid),s,(a,b)->{throw new AssertionError("invalid proxy identity");});
      assertThat(s.getStatus()).isEqualTo(400);
    }
    var duplicate=request("172.22.0.6","198.51.100.1");duplicate.addHeader("CF-Connecting-IP","198.51.100.2");
    var s=new MockHttpServletResponse();g.doFilter(duplicate,s,(a,b)->{throw new AssertionError("duplicate identity");});
    assertThat(s.getStatus()).isEqualTo(400);
    var missing=new MockHttpServletResponse();g.doFilter(request("172.22.0.6",null),missing,(a,b)->{throw new AssertionError("missing identity");});
    assertThat(missing.getStatus()).isEqualTo(400);
  }
  @Test void routeAliasesCannotSkipAuthenticationLimiter() throws Exception {
    var g=guard("","CF-Connecting-IP");
    for(String path:new String[]{"/api/auth;x=1","/api;x=1/auth","/api/%61uth","/api//auth","/api/./auth","/api/../api/auth"}) {
      var r=request("192.0.2.7",null);r.setRequestURI(path);var s=new MockHttpServletResponse();
      g.doFilter(r,s,(a,b)->{throw new AssertionError("noncanonical path reached application");});
      assertThat(s.getStatus()).as(path).isEqualTo(400);
    }
  }
  @Test void ipv6AddressesAreCanonicalizedAndInvalidConfigurationFailsClosed() {
    assertThat(HttpGuard.literalIp("2001:db8::1")).isEqualTo(HttpGuard.literalIp("2001:0db8:0:0:0:0:0:1"));
    assertThatThrownBy(()->guard("example.com","CF-Connecting-IP")).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(()->guard("172.22.0.6","X-Forwarded-For")).isInstanceOf(IllegalArgumentException.class);
  }
}
