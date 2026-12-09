package ir.riton.radpa.web;

import java.util.Map;
import org.slf4j.*;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrors {
  private static final Logger log = LoggerFactory.getLogger(ApiErrors.class);

  @ExceptionHandler(IllegalArgumentException.class)
  ResponseEntity<?> invalid(IllegalArgumentException e) {
    return error(400, e.getMessage());
  }

  @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
  ResponseEntity<?> validation(Exception e) {
    return error(400, "ورودی معتبر نیست؛ مقدار و طول فیلدها را بررسی کنید.");
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  ResponseEntity<?> tooLarge(Exception e) {
    return error(413, "حجم فایل بیش از حد مجاز است.");
  }

  @ExceptionHandler(ResponseStatusException.class)
  ResponseEntity<?> status(ResponseStatusException e) {
    return error(
        e.getStatusCode().value(), e.getReason() == null ? "درخواست انجام نشد." : e.getReason());
  }

  @ExceptionHandler(OptimisticLockingFailureException.class)
  ResponseEntity<?> conflict(Exception e) {
    return error(409, "تیکت تغییر کرده است؛ صفحه را تازه‌سازی کنید.");
  }

  @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
  ResponseEntity<?> missingResource(Exception e) {
    return error(404, "منبع پیدا نشد.");
  }

  @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
  ResponseEntity<?> unsupportedMethod(Exception e) {
    return error(405, "روش درخواست پشتیبانی نمی‌شود.");
  }

  @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
  ResponseEntity<?> unsupportedMedia(Exception e) {
    return error(415, "قالب درخواست پشتیبانی نمی‌شود.");
  }

  @ExceptionHandler({
    org.springframework.web.bind.ServletRequestBindingException.class,
    org.springframework.web.multipart.support.MissingServletRequestPartException.class
  })
  ResponseEntity<?> missingInput(Exception e) {
    return error(400, "اطلاعات درخواست کامل نیست.");
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> internal(Exception e) {
    log.error("Request failed", e);
    return error(500, "عملیات انجام نشد؛ داده ذخیره‌نشده را دوباره بررسی کنید.");
  }

  private ResponseEntity<?> error(int code, String message) {
    return ResponseEntity.status(code).body(Map.of("message", message));
  }
}
