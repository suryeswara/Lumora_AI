package com.lumora.shop.config;

import com.lumora.shop.payment.DummyPaymentGateway;
import com.lumora.shop.payment.PaymentGateway;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Swap the PaymentGateway bean here when integrating a real provider. */
@Configuration
public class PaymentConfig {

    @Bean
    public PaymentGateway paymentGateway() {
        return new DummyPaymentGateway();
    }
}
