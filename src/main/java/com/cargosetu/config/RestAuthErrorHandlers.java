package com.cargosetu.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON replies for requests the security chain refuses.
 *
 * <p>Without an entry point, Spring Security answers a missing, invalid or expired token with
 * 403, which clients cannot tell apart from "you lack permission". A request with no valid
 * token now gets 401 (with {@code errorCode} TOKEN_EXPIRED, TOKEN_INVALID or UNAUTHORIZED),
 * so the app knows to refresh its token; a signed-in user without permission gets 403
 * ACCESS_DENIED, which the app must not treat as an expired session.
 */
@Component
public class RestAuthErrorHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Request attribute set by {@link JwtAuthenticationFilter} when a bearer token is rejected. */
    public static final String JWT_ERROR_ATTR = "cargosetu.jwtError";
    public static final String TOKEN_EXPIRED = "TOKEN_EXPIRED";
    public static final String TOKEN_INVALID = "TOKEN_INVALID";
    public static final String UNAUTHORIZED = "UNAUTHORIZED";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        Object jwtError = request.getAttribute(JWT_ERROR_ATTR);
        String code = jwtError != null ? jwtError.toString() : UNAUTHORIZED;
        String message = TOKEN_EXPIRED.equals(code)
                ? "Your session has expired. Please log in again."
                : "Please log in to continue.";
        write(response, HttpStatus.UNAUTHORIZED, code, inLanguage(request, message));
    }

    /** These replies skip the MVC advice, so they are put into the caller's language here. */
    private static String inLanguage(HttpServletRequest request, String message) {
        return com.cargosetu.i18n.I18nService.translate(message, com.cargosetu.i18n.Lang.of(request.getLocale()));
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        write(response, HttpStatus.FORBIDDEN, ACCESS_DENIED,
                inLanguage(request, "You do not have permission to do this. Ask your company admin."));
    }

    public static Map<String, Object> body(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("responseCode", status.value());
        body.put("errorCode", code);
        body.put("responseMessage", message);
        return body;
    }

    private void write(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        if (response.isCommitted()) return;
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getOutputStream(), body(status, code, message));
    }
}
