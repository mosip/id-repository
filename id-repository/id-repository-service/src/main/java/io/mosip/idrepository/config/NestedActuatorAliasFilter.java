package io.mosip.idrepository.config;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Rewrites legacy nested actuator URLs onto the root {@code /actuator/**} endpoints.
 * <p>
 * The consolidated service uses {@code server.servlet.path=/}, so Spring Boot maps
 * management endpoints only under {@code /actuator/*}. Helm probes and apitest still
 * call historical paths such as {@code /idrepository/v1/identity/actuator/health}.
 * </p>
 * <p>
 * Implementation notes:
 * </p>
 * <ul>
 *   <li>Uses a {@link HttpServletRequestWrapper} + filter-chain continue (not
 *       {@code RequestDispatcher.forward}). Forwarding {@code /actuator/health} from
 *       this filter was hitting {@code ResourceHttpRequestHandler} and throwing
 *       {@code NoResourceFoundException}; {@code IdRepoExceptionHandler} then returned
 *       HTTP 200 with an {@code INVALID_REQUEST} body (~189 bytes), so kube-probes
 *       stayed green while real health/prometheus never ran.</li>
 *   <li>When config-server still sets a nested {@code server.servlet.path}, the nested
 *       probe URL is already correct — rewriting would break it, so we pass through.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NestedActuatorAliasFilter extends OncePerRequestFilter {

	private static final Pattern NESTED_ACTUATOR = Pattern.compile(
			"^/(?:idrepository/v1(?:/identity)?|v1/credential(?:service|request))/actuator(/.*)?$");

	/**
	 * Effective servlet path. Root ({@code /} or blank) means actuator lives at
	 * {@code /actuator/*} and nested probe URLs need a rewrite. Any nested value means
	 * Spring already mounts actuator under that prefix — pass through unchanged.
	 */
	@Value("${server.servlet.path:/}")
	private String serverServletPath;

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		String path = request.getRequestURI();
		String contextPath = request.getContextPath();
		if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
			path = path.substring(contextPath.length());
		}
		if (path.isEmpty()) {
			path = "/";
		}

		Matcher matcher = NESTED_ACTUATOR.matcher(path);
		if (matcher.matches() && isRootServletPath()) {
			String suffix = matcher.group(1) == null ? "" : matcher.group(1);
			String actuatorPath = "/actuator" + suffix;
			String context = contextPath == null ? "" : contextPath;
			HttpServletRequest wrapped = new HttpServletRequestWrapper(request) {
				@Override
				public String getRequestURI() {
					return context + actuatorPath;
				}

				@Override
				public String getServletPath() {
					return actuatorPath;
				}

				@Override
				public String getPathInfo() {
					return null;
				}

				@Override
				public StringBuffer getRequestURL() {
					StringBuffer url = new StringBuffer();
					url.append(getScheme()).append("://").append(getServerName());
					int port = getServerPort();
					if (port > 0 && port != 80 && port != 443) {
						url.append(':').append(port);
					}
					url.append(context).append(actuatorPath);
					return url;
				}
			};
			filterChain.doFilter(wrapped, response);
			return;
		}
		filterChain.doFilter(request, response);
	}

	private boolean isRootServletPath() {
		if (serverServletPath == null) {
			return true;
		}
		String trimmed = serverServletPath.trim();
		return trimmed.isEmpty() || "/".equals(trimmed);
	}
}
