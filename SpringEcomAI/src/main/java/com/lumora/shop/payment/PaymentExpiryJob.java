package com.lumora.shop.payment;

import com.lumora.shop.service.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/** Cancels unpaid orders past their payment deadline so reserved stock returns to the catalog. */
@Component
public class PaymentExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentExpiryJob.class);

    private final OrderService orderService;

    public PaymentExpiryJob(OrderService orderService) {
        this.orderService = orderService;
    }

    @Scheduled(fixedDelayString = "${app.payment.expiry-check-ms:60000}")
    public void cancelExpiredOrders() {
        Instant now = Instant.now();
        List<String> expiredIds = orderService.findExpiredOrderIds(now);
        for (String orderId : expiredIds) {
            try {
                orderService.expireOne(orderId, now);
            } catch (Exception e) {
                log.warn("Could not expire unpaid order {}: {}", orderId, e.getMessage());
            }
        }
    }
}
