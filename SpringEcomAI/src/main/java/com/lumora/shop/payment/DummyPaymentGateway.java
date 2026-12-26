package com.lumora.shop.payment;

import com.lumora.shop.model.PaymentMethod;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A fake payment provider for development, demos and tests. It moves no money and behaves like a real
 * gateway's test mode: certain well known test inputs produce certain outcomes.
 *
 * Cards:  any valid (Luhn) number with a future expiry succeeds, except
 *         4000 0000 0000 0002  -> declined
 *         4000 0000 0000 9995  -> insufficient funds
 * UPI:    any ID like name@bank succeeds; an ID whose name part starts with "fail" is declined.
 *
 * It keeps no state and never stores card details. The card number is only used to decide the outcome.
 */
public class DummyPaymentGateway implements PaymentGateway {

    public static final String DECLINED_CARD = "4000000000000002";
    public static final String INSUFFICIENT_FUNDS_CARD = "4000000000009995";

    private static final Pattern UPI = Pattern.compile("^[a-z0-9._-]{2,}@[a-z]{2,}$");

    private final Clock clock;

    public DummyPaymentGateway() {
        this(Clock.systemDefaultZone());
    }

    public DummyPaymentGateway(Clock clock) {
        this.clock = clock;
    }

    @Override
    public ChargeResult charge(ChargeRequest request) {
        if (request.amount() == null || request.amount().signum() <= 0) {
            return ChargeResult.declined("invalid_amount", "The amount must be greater than zero.", null, null);
        }
        if (request.method() == PaymentMethod.UPI) {
            return chargeUpi(request);
        }
        return chargeCard(request);
    }

    @Override
    public RefundResult refund(String transactionId, BigDecimal amount) {
        if (transactionId == null || transactionId.isBlank()) {
            return new RefundResult(false, null, "There is no payment to refund.");
        }
        return new RefundResult(true, "rfnd_" + shortId(), "Refund issued");
    }

    private ChargeResult chargeCard(ChargeRequest request) {
        String number = digitsOnly(request.cardNumber());
        String last4 = number.length() >= 4 ? number.substring(number.length() - 4) : number;
        String brand = brandOf(number);

        if (!luhnValid(number)) {
            return ChargeResult.declined("incorrect_number", "The card number is not valid.", brand, last4);
        }
        if (isExpired(request.cardExpiry())) {
            return ChargeResult.declined("expired_card", "The card has expired.", brand, last4);
        }
        if (number.equals(DECLINED_CARD)) {
            return ChargeResult.declined("card_declined", "Your card was declined.", brand, last4);
        }
        if (number.equals(INSUFFICIENT_FUNDS_CARD)) {
            return ChargeResult.declined("insufficient_funds", "Your card has insufficient funds.", brand, last4);
        }
        return ChargeResult.ok("txn_" + shortId(), brand, last4);
    }

    private ChargeResult chargeUpi(ChargeRequest request) {
        String id = request.upiId() == null ? "" : request.upiId().trim().toLowerCase(Locale.ROOT);
        if (!UPI.matcher(id).matches()) {
            return ChargeResult.declined("invalid_vpa", "Enter a valid UPI ID, for example name@bank.", null, null);
        }
        String name = id.substring(0, id.indexOf('@'));
        if (name.startsWith("fail")) {
            return ChargeResult.declined("upi_declined", "The UPI request was declined.", null, null);
        }
        return ChargeResult.ok("txn_" + shortId(), null, null);
    }

    private boolean isExpired(String expiry) {
        try {
            String[] parts = expiry.trim().split("/");
            int month = Integer.parseInt(parts[0]);
            int year = 2000 + Integer.parseInt(parts[1]);
            return YearMonth.of(year, month).isBefore(YearMonth.now(clock));
        } catch (RuntimeException e) {
            return true;   // unreadable expiry is treated as expired
        }
    }

    static boolean luhnValid(String number) {
        if (number.length() < 12) return false;
        int sum = 0;
        boolean doubleIt = false;
        for (int i = number.length() - 1; i >= 0; i--) {
            int digit = number.charAt(i) - '0';
            if (doubleIt) {
                digit *= 2;
                if (digit > 9) digit -= 9;
            }
            sum += digit;
            doubleIt = !doubleIt;
        }
        return sum % 10 == 0;
    }

    static String brandOf(String number) {
        if (number.startsWith("4")) return "Visa";
        if (number.matches("^(5[1-5]).*") || number.matches("^(2[2-7]).*")) return "Mastercard";
        if (number.matches("^3[47].*")) return "American Express";
        if (number.matches("^(60|65|81|82|508).*")) return "RuPay";
        return "Card";
    }

    private static String digitsOnly(String value) {
        return value == null ? "" : value.replaceAll("[^0-9]", "");
    }

    private static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
