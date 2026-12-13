package com.cargosetu.i18n;

import com.cargosetu.config.dto.ApiResponseDto;
import com.cargosetu.utils.GenericDataDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Puts the message of every API response into the caller's language (Accept-Language: hi).
 * Controllers keep writing English; messages without a Hindi phrase stay English.
 */
@RestControllerAdvice
@RequiredArgsConstructor
public class ApiMessageLocalizer implements ResponseBodyAdvice<Object> {

    private final I18nService i18n;

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter returnType, MediaType contentType,
                                  Class<? extends HttpMessageConverter<?>> converterType,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        String lang = Lang.current();
        if (Lang.isEnglish(lang) || body == null) return body;
        if (body instanceof GenericDataDTO g) {
            g.setResponseMessege(i18n.message(g.getResponseMessege(), lang));
        } else if (body instanceof ApiResponseDto a) {
            a.setResponseMessage(i18n.message(a.getResponseMessage(), lang));
        }
        return body;
    }
}
