package io.agentguard.app.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ApiGuardFilterTest {

  private static MockHttpServletResponse run(ApiGuardFilter f, MockHttpServletRequest req)
      throws Exception {
    MockHttpServletResponse res = new MockHttpServletResponse();
    f.doFilter(req, res, new MockFilterChain());
    return res;
  }

  @Test
  void noKeyConfigured_refusesWrites_allowsReads() throws Exception {
    ApiGuardFilter f = new ApiGuardFilter(" ");
    MockHttpServletResponse write = run(f, new MockHttpServletRequest("POST", "/api/v1/scans"));
    assertThat(write.getStatus()).isEqualTo(401);
    assertThat(write.getContentAsString()).contains("no AG_API_KEY configured");
    assertThat(run(f, new MockHttpServletRequest("GET", "/api/v1/scans/x")).getStatus())
        .isEqualTo(200);
  }

  @Test
  void nonApiPaths_areNotGuarded() throws Exception {
    ApiGuardFilter f = new ApiGuardFilter("k");
    assertThat(run(f, new MockHttpServletRequest("POST", "/actuator/health")).getStatus())
        .isEqualTo(200);
  }

  @Test
  void correctKey_withWhitespace_passes() throws Exception {
    MockHttpServletRequest req = new MockHttpServletRequest("DELETE", "/api/v1/x");
    req.addHeader(ApiGuardFilter.HEADER, " k ");
    assertThat(run(new ApiGuardFilter("k"), req).getStatus()).isEqualTo(200);
  }
}
