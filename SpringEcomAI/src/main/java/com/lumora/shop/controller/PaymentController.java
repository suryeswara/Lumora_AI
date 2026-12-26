package com.lumora.shop.controller;

import com.lumora.shop.model.dto.PayRequest;
import com.lumora.shop.model.dto.PaymentResponse;
import com.lumora.shop.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping("/pay")
    public ResponseEntity<PaymentResponse> pay(
            @Valid @RequestBody PayRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        PaymentResponse response = paymentService.pay(
                request.orderId(), authentication.getName(), request, idempotencyKey);
        HttpStatus status = "FAILED".equals(response.status()) ? HttpStatus.PAYMENT_REQUIRED : HttpStatus.OK;
        return ResponseEntity.status(status).body(response);
    }
}
