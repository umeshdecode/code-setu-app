package com.cargosetu.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;

import static org.junit.jupiter.api.Assertions.*;

class RestAuthErrorHandlersTest {

    private final RestAuthErrorHandlers handlers = new RestAuthErrorHandlers();

    @Test
    void expiredTokenIs401WithTokenExpiredCode() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setAttribute(RestAuthErrorHandlers.JWT_ERROR_ATTR, RestAuthErrorHandlers.TOKEN_EXPIRED);
        MockHttpServletResponse res = new MockHttpServletResponse();
        handlers.commence(req, res, new InsufficientAuthenticationException("x"));
        assertEquals(401, res.getStatus());
        assertTrue(res.getContentType().startsWith("application/json"));
        assertTrue(res.getContentAsString().contains("\"errorCode\":\"TOKEN_EXPIRED\""));
    }

    @Test
    void missingTokenIs401() throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        handlers.commence(new MockHttpServletRequest(), res, new InsufficientAuthenticationException("x"));
        assertEquals(401, res.getStatus());
        assertTrue(res.getContentAsString().contains("\"errorCode\":\"UNAUTHORIZED\""));
    }

    @Test
    void permissionRefusalIs403() throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        handlers.handle(new MockHttpServletRequest(), res, new AccessDeniedException("no"));
        assertEquals(403, res.getStatus());
        assertTrue(res.getContentAsString().contains("\"errorCode\":\"ACCESS_DENIED\""));
    }
}
