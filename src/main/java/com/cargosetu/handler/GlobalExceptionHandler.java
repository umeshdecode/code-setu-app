package com.cargosetu.handler;

import com.cargosetu.config.dto.ApiResponseDto;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    /**
     * Bean-validation failures on {@code @Valid @RequestBody} DTOs. Returns 400 with a
     * readable first message plus every "field: message" pair in {@code errors}.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<GenericDataDTO> handleBeanValidation(MethodArgumentNotValidException ex) {
        Object[] errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .toArray();
        FieldError first = ex.getBindingResult().getFieldError();
        String message = first != null
                ? first.getField() + " " + first.getDefaultMessage()
                : CommonStatusCode.MSG_VALIDATION_FAILED;
        log.warn("Request validation failed: {}", (Object) errors);
        return ResponseEntity.badRequest()
                .contentType(MediaType.APPLICATION_JSON)
                .body(new GenericDataDTO(CommonStatusCode.FAIL, message, null, errors));
    }

    @ExceptionHandler(CustomValidationException.class)
    public ResponseEntity<ApiResponseDto> handleCustomValidation(
            CustomValidationException ex) {

        log.warn("Validation error: {}", ex.getMessage());

        ApiResponseDto responseDto =  new ApiResponseDto(ex.getErrorCode(), ex.getMessage(), null);

        return ResponseEntity
                .badRequest()
                .contentType(MediaType.APPLICATION_JSON)
                .body(responseDto);
    }
    @ExceptionHandler(ForbiddenAccessException.class)
    public ResponseEntity<ApiResponseDto> handleForbiddenAccess(
            ForbiddenAccessException ex) {

        log.warn("Access denied: {}", ex.getMessage());

        ApiResponseDto responseDto = new ApiResponseDto(CommonStatusCode.FORBIDDEN, ex.getMessage(), null);

        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body(responseDto);
    }

    /**
     * {@code @PreAuthorize} refusals reach here as AccessDeniedException; without this they fell
     * into the generic handler below and came back as 400.
     */
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<java.util.Map<String, Object>> handleSpringAccessDenied(
            org.springframework.security.access.AccessDeniedException ex) {
        log.warn("Permission denied: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body(com.cargosetu.config.RestAuthErrorHandlers.body(HttpStatus.FORBIDDEN,
                        com.cargosetu.config.RestAuthErrorHandlers.ACCESS_DENIED,
                        "You do not have permission to do this. Ask your company admin."));
    }

    @ExceptionHandler(org.springframework.security.core.AuthenticationException.class)
    public ResponseEntity<java.util.Map<String, Object>> handleSpringAuthentication(
            org.springframework.security.core.AuthenticationException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(com.cargosetu.config.RestAuthErrorHandlers.body(HttpStatus.UNAUTHORIZED,
                        com.cargosetu.config.RestAuthErrorHandlers.UNAUTHORIZED, "Please log in to continue."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponseDto> handleExceptionValidation(
            Exception ex) {

        ex.printStackTrace();
        log.warn("Exception occurred, error: {}", ex.getMessage());

        ApiResponseDto responseDto =  new ApiResponseDto(CommonStatusCode.INTERNAL_SERVER_ERROR, ex.getMessage(), null);
        return ResponseEntity
                .badRequest()
                .contentType(MediaType.APPLICATION_JSON)
                .body(responseDto);
    }
}
