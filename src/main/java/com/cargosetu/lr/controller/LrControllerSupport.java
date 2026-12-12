package com.cargosetu.lr.controller;

import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.NoSuchElementException;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/** Response helpers shared by the LR and challan controllers. */
@Slf4j
public final class LrControllerSupport {

    private LrControllerSupport() {
    }

    public static GenericDataDTO data(String message, Supplier<Object> body) {
        return run(message, () -> {
            GenericDataDTO r = ok(message);
            r.setData(body.get());
            return r;
        });
    }

    public static GenericDataDTO page(String message, Supplier<Page<?>> body) {
        return run(message, () -> {
            Page<?> result = body.get();
            GenericDataDTO r = ok(message);
            r.setDataList(result.getContent());
            r.setTotalRecords(result.getTotalElements());
            r.setPageRecords(result.getNumberOfElements());
            r.setCurrentPageNumber(result.getNumber());
            r.setTotalPages(result.getTotalPages());
            return r;
        });
    }

    public static GenericDataDTO run(String what, Supplier<GenericDataDTO> body) {
        try {
            return body.get();
        } catch (NoSuchElementException e) {
            return fail(CommonStatusCode.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            return fail(CommonStatusCode.VALIDATION_ERROR, e.getMessage());
        } catch (IllegalStateException e) {
            log.warn("{}: {}", what, e.getMessage());
            return fail(CommonStatusCode.FAIL, e.getMessage());
        } catch (Exception e) {
            log.error("{} failed: {}", what, e.getMessage(), e);
            return fail(CommonStatusCode.INTERNAL_SERVER_ERROR, CommonStatusCode.MSG_INTERNAL_SERVER_ERROR);
        }
    }

    /** A file response, or a JSON error. */
    public static ResponseEntity<?> file(String what, MediaType type, String filename, Callable<byte[]> body) {
        try {
            byte[] bytes = body.call();
            ResponseEntity.BodyBuilder b = ResponseEntity.ok().contentType(type);
            if (filename != null) b.header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + filename + "\"");
            return b.body(bytes);
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.APPLICATION_JSON)
                    .body(fail(CommonStatusCode.NOT_FOUND, e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                    .body(fail(CommonStatusCode.VALIDATION_ERROR, e.getMessage()));
        } catch (Exception e) {
            log.error("{} failed: {}", what, e.getMessage(), e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.APPLICATION_JSON)
                    .body(fail(CommonStatusCode.INTERNAL_SERVER_ERROR, "Could not create the file."));
        }
    }

    public static GenericDataDTO ok(String message) {
        GenericDataDTO r = new GenericDataDTO();
        r.setResponseCode(CommonStatusCode.SUCCESS);
        r.setResponseMessege(message);
        return r;
    }

    public static GenericDataDTO fail(Integer code, String message) {
        GenericDataDTO r = new GenericDataDTO();
        r.setResponseCode(code);
        r.setResponseMessege(message);
        return r;
    }
}
