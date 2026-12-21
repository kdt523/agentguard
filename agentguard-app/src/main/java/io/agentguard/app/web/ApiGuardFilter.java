package io.agentguard.app.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Demo-grade API protection for {@code /api/**}: request bodies over 1 MB are refused (413), and
 * every non-GET request needs header {@code X-AgentGuard-Key} equal to {@code agentguard.api.key}
 * (env {@code AG_API_KEY}), compared in constant time. With no key configured, writes are refused
 * (401) rather than left open. Not a substitute for real authentication.
 */
@Component
public class ApiGuardFilter extends OncePerRequestFilter {

  public static final String HEADER = "X-AgentGuard-Key";
  static final long MAX_BODY = 1024 * 1024;
  private static final Set<String> READ = Set.of("GET", "HEAD", "OPTIONS");

  private final byte[] key;

  public ApiGuardFilter(@Value("${agentguard.api.key:}") String key) {
    this.key = key == null || key.isBlank() ? null : key.strip().getBytes(StandardCharsets.UTF_8);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    if (req.getContentLengthLong() > MAX_BODY) {
      problem(res, HttpStatus.CONTENT_TOO_LARGE, "Request body too large", "the limit is 1 MB");
      return;
    }
    if (!READ.contains(req.getMethod())) {
      if (key == null) {
        problem(
            res,
            HttpStatus.UNAUTHORIZED,
            "Writes disabled",
            "the server has no AG_API_KEY configured");
        return;
      }
      String given = req.getHeader(HEADER);
      if (given == null
          || !MessageDigest.isEqual(key, given.strip().getBytes(StandardCharsets.UTF_8))) {
        problem(res, HttpStatus.UNAUTHORIZED, "Missing or wrong API key", "send header " + HEADER);
        return;
      }
    }
    chain.doFilter(req, res);
  }

  private static void problem(
      HttpServletResponse res, HttpStatus status, String title, String detail) throws IOException {
    res.setStatus(status.value());
    res.setContentType("application/problem+json");
    res.setCharacterEncoding("UTF-8");
    res.getWriter()
        .write(
            "{\"type\":\"about:blank\",\"title\":\""
                + title
                + "\",\"status\":"
                + status.value()
                + ",\"detail\":\""
                + detail
                + "\"}");
  }
}
