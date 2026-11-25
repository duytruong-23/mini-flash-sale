package com.example.flashsale.api;

import com.example.flashsale.service.FlashSaleException;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Errors as RFC 7807 ProblemDetail. Business errors carry a {@code code} property
 * (SOLD_OUT, ALREADY_PURCHASED, ...); Spring MVC errors such as validation failures
 * are rendered by the base class.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(FlashSaleException.class)
    ProblemDetail handleFlashSale(FlashSaleException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.code().status(), ex.getMessage());
        problem.setTitle(ex.code().title());
        problem.setProperty("code", ex.code().name());
        return problem;
    }
}
